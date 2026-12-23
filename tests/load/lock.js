// k6: muita gente comprando o mesmo produto enquanto outras pessoas usam a loja. Rode por ./dev.ps1 lock.
import http from 'k6/http';
import { check } from 'k6';
import { Trend, Counter } from 'k6/metrics';
import { uuidv4 } from './uuid.js';

const SECONDS = Number(__ENV.SECONDS);
const HOT = 100;
const OTHERS = 20;
const scenario = (exec, vus) => ({ executor: 'constant-vus', exec, vus, duration: `${SECONDS}s` });
export const options = {
  scenarios: { hot: scenario('hot', HOT), other: scenario('other', OTHERS), read: scenario('read', OTHERS) },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  setupTimeout: '90s',
};
const time = { hot: new Trend('hot_ms'), other: new Trend('other_ms'), read: new Trend('read_ms') };
const sold = { hot: new Counter('hot_sold'), other: new Counter('other_sold') };
const failed = new Counter('failed');
const json = { headers: { 'content-type': 'application/json' } };

export function setup() {
  const products = JSON.parse(__ENV.PRODUCTS);
  const accounts = Array.from({ length: HOT + 2 * OTHERS }, () => ({ email: `load-${uuidv4()}@example.com`, password: 'Senha123!' }));
  const tokens = [];
  // De 4 em 4: o identity limita quantas senhas calcula ao mesmo tempo.
  for (let i = 0; i < accounts.length; i += 4) {
    const some = accounts.slice(i, i + 4);
    http.batch(some.map(a => ['POST', 'http://identity:8080/api/v1/auth/register',
      JSON.stringify({ ...a, name: 'Pessoa de Teste', phone: '11999999999' }), json]));
    http.batch(some.map(a => ['POST', 'http://identity:8080/api/v1/auth/login', JSON.stringify(a), json]))
      .forEach(r => tokens.push(r.json('accessToken')));
  }
  return { products, tokens };
}

function buy(kind, product, token) {
  const response = http.post('http://order:8080/api/v1/orders',
    JSON.stringify({ items: [{ productId: product.id, quantity: 1, expectedUnitPrice: product.price }] }),
    { headers: { ...json.headers, authorization: `Bearer ${token}`, 'idempotency-key': uuidv4() } });
  time[kind].add(response.timings.duration);
  if (check(response, { vendeu: r => r.status === 201 })) sold[kind].add(1); else failed.add(1);
}

const token = data => data.tokens[(__VU - 1) % data.tokens.length];
export const hot = data => buy('hot', data.products[0], token(data));
export const other = data => buy('other', data.products[1 + __ITER % (data.products.length - 1)], token(data));
export function read(data) {
  const response = http.get('http://order:8080/api/v1/orders', { headers: { authorization: `Bearer ${token(data)}` } });
  time.read.add(response.timings.duration);
  if (response.status !== 200) failed.add(1);
}

export function handleSummary({ metrics }) {
  const trend = name => Object.fromEntries(Object.entries(metrics[name].values).map(([k, v]) => [k, Math.round(v)]));
  const rate = name => Math.round((metrics[name]?.values.count ?? 0) / SECONDS);
  return { stdout: JSON.stringify({ hotPerSecond: rate('hot_sold'), otherPerSecond: rate('other_sold'),
    hot: trend('hot_ms'), other: trend('other_ms'), read: trend('read_ms'), failed: metrics.failed?.values.count ?? 0 }) };
}
