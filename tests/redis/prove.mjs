// Provas do Redis com a pilha do Compose no ar.
// Uso: ./dev.ps1 redis            todas as etapas
//      ./dev.ps1 redis kill,hang  só as escolhidas
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';

const env = Object.fromEntries(readFileSync('.env', 'utf8').split(/\r?\n/)
  .map(line => line.match(/^(\w+)=(.*)$/)).filter(Boolean).map(m => [m[1], m[2]]));
const base = `http://localhost:${env.GATEWAY_PORT ?? 8080}`;
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const compose = (...args) => execFileSync('docker', ['compose', ...args], { stdio: 'pipe', encoding: 'utf8' });

async function call(method, path, { token, body } = {}) {
  const began = performance.now();
  const response = await fetch(base + path, {
    method,
    headers: {
      ...(token && { authorization: `Bearer ${token}` }),
      ...(body && { 'content-type': 'application/json' }),
      ...(method === 'POST' && { 'idempotency-key': randomUUID() }),
    },
    body: body && JSON.stringify(body),
  });
  return { status: response.status, body: await response.json().catch(() => null), headers: response.headers,
    ms: Math.round(performance.now() - began) };
}

async function login(email, password) {
  const { status, body } = await call('POST', '/api/v1/auth/login', { body: { email, password } });
  assert.equal(status, 200, JSON.stringify(body));
  return body.accessToken;
}

const customer = await login(env.DEMO_USER_EMAIL, env.DEMO_USER_PASSWORD);
let admin = await login(env.ADMIN_EMAIL, env.ADMIN_PASSWORD);
const [category] = (await call('GET', '/api/v1/categories')).body.items;
const created = await call('POST', '/api/v1/admin/products', { token: admin, body: {
  name: `Prova do Redis ${randomUUID().slice(0, 8)}`, description: 'Produto criado pela prova', price: '10.00',
  categoryIds: [category.id] } });
assert.equal(created.status, 201, JSON.stringify(created.body));
let product = created.body;
const page = `/api/v1/products/${product.id}`;

async function setPrice(price) {
  const { name, description, version, categories } = product;
  const { status, body } = await call('PUT', `/api/v1/admin/products/${product.id}`, { token: admin,
    body: { name, description, version, price, categoryIds: categories.map(c => c.id) } });
  assert.equal(status, 200, JSON.stringify(body));
  product = body;
}

/** Quantas vezes a consulta de produto rodou no banco. O PostgreSQL publica a contagem com até 10 s de atraso. */
async function productQueries() {
  await sleep(11_000);
  return Number(compose('exec', '-T', 'postgres', 'psql', '-U', 'postgres', '-d', 'catalog', '-qAt', '-c',
    `SELECT coalesce(seq_scan, 0) + coalesce(idx_scan, 0) FROM pg_stat_user_tables WHERE relname = 'product_image'`));
}

async function untilPrice(price, limit = 15_000) {
  const began = performance.now();
  while ((await call('GET', page)).body.price !== price) {
    assert.ok(performance.now() - began < limit, `a vitrine não mostrou ${price} a tempo`);
    await sleep(20);
  }
  return Math.round(performance.now() - began);
}

async function snapshot(title) {
  const checks = {
    login: [200, () => call('POST', '/api/v1/auth/login',
      { body: { email: env.DEMO_USER_EMAIL, password: env.DEMO_USER_PASSWORD } })],
    produto: [200, () => call('GET', page)],
    lista: [200, () => call('GET', '/api/v1/products')],
    'meus pedidos': [200, () => call('GET', '/api/v1/orders', { token: customer })],
    // Preço errado de propósito: passa pela trava e pelo banco sem criar pedido.
    compra: [409, () => call('POST', '/api/v1/orders', { token: customer,
      body: { items: [{ productId: product.id, quantity: 1, expectedUnitPrice: '0.01' }] } })],
  };
  const row = {};
  for (const [name, [expected, check]] of Object.entries(checks)) {
    const { status, body, ms } = await check();
    assert.equal(status, expected, `${name}: ${status} ${JSON.stringify(body)}`);
    row[name] = `ok (${ms} ms)`;
  }
  console.log(title, row);
}

/** O preço muda enquanto o Redis está fora. Depois da volta, o antigo não pode aparecer nenhuma vez. */
async function outage(stop, start, price) {
  await untilPrice(product.price);
  await call('GET', page);
  compose(stop, 'redis');
  try {
    await snapshot(`Redis fora (${stop}), logo em seguida:`);
    await setPrice(price);
    console.log(`preço novo na vitrine em ${await untilPrice(price)} ms`);
    await sleep(3000);
    await snapshot('3 s depois:');
  } finally {
    compose(start, 'redis');
  }
  for (const end = performance.now() + 8000; performance.now() < end; await sleep(50)) {
    assert.equal((await call('GET', page)).body.price, price, 'o preço antigo voltou');
  }
  const before = await productQueries();
  for (let i = 0; i < 50; i++) await call('GET', page);
  const queries = await productQueries() - before;
  assert.ok(queries <= 2, `o cache não voltou: ${queries} consultas em 50 leituras`);
  console.log(`Redis de volta: preço antigo nunca apareceu, 50 leituras com ${queries} consultas ao banco`);
}

const steps = {
  async cache() {
    const times = [];
    for (let i = 0; i < 30; i++) {
      await call('GET', page);
      const price = `${20 + i}.00`;
      await setPrice(price);
      times.push(await untilPrice(price));
    }
    times.sort((a, b) => a - b);
    console.log(`30 mudanças de preço: na vitrine em p50 ${times[14]} ms, máximo ${times.at(-1)} ms`);

    const before = await productQueries();
    await setPrice('60.00');
    await untilPrice('60.00');
    const answers = [];
    for (let round = 0; round < 5; round++) {
      await sleep(1000);
      answers.push(...await Promise.all(Array.from({ length: 100 }, () => call('GET', page))));
    }
    assert.ok(answers.every(answer => answer.status === 200 && answer.body.price === '60.00'));
    console.log(`500 leituras depois de uma mudança: ${await productQueries() - before} consultas de produto no banco,`,
      'contando as da própria mudança');
  },

  kill: () => outage('kill', 'start', '70.00'),
  hang: () => outage('pause', 'unpause', '80.00'),

  async limits() {
    const tally = async (amount, request) => {
      const answers = await Promise.all(Array.from({ length: amount }, request));
      const refused = answers.filter(answer => answer.status === 429);
      for (const { body, headers } of refused) {
        assert.equal(body.code, 'RATE_LIMITED');
        assert.ok(Number(headers.get('retry-after')) >= 1);
      }
      return `${amount - refused.length} de ${amount} passaram, Retry-After ${refused.at(-1)?.headers.get('retry-after')} s`;
    };
    // Corpo vazio: conta no limite sem contar como senha errada.
    const refusedLogin = () => call('POST', '/api/v1/auth/login', { body: {} });
    console.log('por conta:', await tally(100, () => call('GET', '/api/v1/orders', { token: customer })));
    await sleep(3000);
    console.log('login:', await tally(40, refusedLogin));
    await sleep(3000);
    console.log('cadastro:', await tally(20, () => call('POST', '/api/v1/auth/register', { body: {} })));
    await sleep(3000);
    console.log('por endereço:', await tally(600, () => call('GET', '/api/v1/categories')));
    await sleep(3000);
    assert.equal((await call('GET', '/api/v1/categories')).status, 200);
    console.log('3 s depois, o mesmo endereço volta a passar');
  },
};

try {
  for (const name of process.argv[2]?.split(',') ?? Object.keys(steps)) {
    console.log(`\n== ${name}`);
    await steps[name]();
  }
} finally {
  await call('POST', `/api/v1/admin/products/${product.id}/archive`, { token: admin });
}
console.log('\nTudo certo.');
