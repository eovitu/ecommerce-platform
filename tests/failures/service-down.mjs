// Derruba um serviço por vez, mostra o que continua respondendo e mede a volta.
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';

const env = Object.fromEntries(readFileSync('.env', 'utf8').split(/\r?\n/)
  .map(line => line.match(/^(\w+)=(.*)$/)).filter(Boolean).map(m => [m[1], m[2].replace(/^'|'$/g, '')]));
const base = `http://localhost:${env.GATEWAY_PORT ?? 8080}`;
const compose = (...args) => execFileSync('docker', ['compose', ...args], { stdio: 'pipe' });
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

async function call(method, path, { token, body, key } = {}) {
  const began = performance.now();
  const response = await fetch(base + path, {
    method,
    headers: {
      ...(token && { authorization: `Bearer ${token}` }),
      ...(body && { 'content-type': 'application/json' }),
      ...(key && { 'idempotency-key': key }),
    },
    body: body && JSON.stringify(body),
  });
  const json = await response.json().catch(() => null);
  return { status: response.status, body: json, ms: Math.round(performance.now() - began) };
}

const signIn = () => call('POST', '/api/v1/auth/login',
  { body: { email: env.DEMO_USER_EMAIL, password: env.DEMO_USER_PASSWORD } });
const token = (await signIn()).body.accessToken;
const mouse = (await call('GET', '/api/v1/products?limit=100')).body.items.find(p => p.name === 'Cabo Trançado');
const checks = {
  saude: () => call('GET', '/api/v1/status'),
  login: signIn,
  produtos: () => call('GET', '/api/v1/products'),
  busca: () => call('GET', '/api/v1/search?q=teclado'),
  'meus pedidos': () => call('GET', '/api/v1/orders', { token }),
  // Preço errado de propósito: passa por catalog e order sem criar pedido.
  compra: () => call('POST', '/api/v1/orders', { token, key: randomUUID(),
    body: { items: [{ productId: mouse.id, quantity: 1, expectedUnitPrice: '0.01' }] } }),
};
const expected = { saude: 200, login: 200, produtos: 200, busca: 200, 'meus pedidos': 200, compra: 409 };

async function snapshot(title) {
  const row = {};
  for (const [name, check] of Object.entries(checks)) {
    const { status, body, ms } = await check();
    row[name] = `${status === expected[name] ? 'ok' : `${status} ${body?.code}`} (${ms} ms)`;
  }
  console.log(title, row);
}

const services = async () => Object.fromEntries((await call('GET', '/api/v1/status')).body.services
  .map(service => [service.name, service.status]));

async function until(done, limit = 90_000) {
  const began = performance.now();
  while (performance.now() - began < limit) {
    if (await done()) return ((performance.now() - began) / 1000).toFixed(1);
    await sleep(250);
  }
  throw new Error('Não voltou a tempo');
}

/** O login fica por último: repetido a cada espera, ele bateria no limite de 30 por minuto. */
async function allBack() {
  if (Object.values(await services()).includes('DOWN')) return false;
  const { login, ...others } = checks;
  const ok = await Promise.all(Object.entries(others).map(async ([name, check]) => (await check()).status === expected[name]));
  return ok.every(Boolean) && (await login()).status === expected.login;
}

await snapshot('tudo no ar');
for (const target of (process.argv[2] ?? 'identity,catalog,order,search,elasticsearch,redis,postgres').split(',').filter(Boolean)) {
  compose('kill', target);
  try {
    await snapshot(`\nsem ${target}, logo após a queda`);
    const down = { postgres: ['identity', 'catalog', 'order', 'search'], elasticsearch: ['search'], redis: [] }[target] ?? [target];
    const noticed = await until(async () => { const s = await services(); return down.every(n => s[n] === 'DOWN'); });
    if (down.length) console.log(`a página de saúde mostrou DOWN em ${noticed} s`);
  } finally {
    compose('start', target);
  }
  const healthy = await until(allBack);
  console.log(`voltou sozinho em ${healthy} s depois de religar`);
}
// Religados na ordem inversa, os dois contêineres trocam de IP. O gateway não pode seguir o endereço antigo.
const address = name => compose('exec', '-T', 'gateway', 'getent', 'hosts', name).toString().split(' ')[0];
const before = ['catalog', 'order'].map(address);
compose('stop', 'catalog', 'order');
for (const name of before[0] < before[1] ? ['order', 'catalog'] : ['catalog', 'order']) compose('start', name);
const back = await until(allBack);
console.log(`\nIPs de catalog e order: ${before} > ${['catalog', 'order'].map(address)}; tudo certo em ${back} s`);
await snapshot('\nno fim');
