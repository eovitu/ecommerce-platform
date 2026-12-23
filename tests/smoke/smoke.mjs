// Percorre a compra inteira pelo gateway, com a pilha do Compose no ar.
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';

const env = Object.fromEntries((existsSync('.env') ? readFileSync('.env', 'utf8') : '').split(/\r?\n/)
  .map(line => line.match(/^(\w+)=(.*)$/)).filter(Boolean).map(m => [m[1], m[2].replace(/^'|'$/g, '')]));
const base = process.env.BASE_URL ?? `http://localhost:${env.GATEWAY_PORT ?? 8080}`;
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

async function call(method, path, { token, body, headers = {} } = {}) {
  const response = await fetch(`${base}${path}`, {
    method,
    headers: {
      ...(token && { authorization: `Bearer ${token}` }),
      ...(body && { 'content-type': 'application/json' }),
      ...headers,
    },
    body: body && JSON.stringify(body),
  });
  const text = await response.text();
  let json;
  try { json = text ? JSON.parse(text) : null; } catch { json = text; }
  return { status: response.status, body: json, headers: response.headers };
}

function expect(response, status, what) {
  assert.equal(response.status, status, `${what}: veio ${response.status} ${JSON.stringify(response.body)}`);
  console.log(`ok  ${what}`);
  return response.body;
}

async function login(email, password) {
  const response = await call('POST', '/api/v1/auth/login', { body: { email, password } });
  return { ...expect(response, 200, `login de ${email.split('@')[0]}`), cookie: response.headers.get('set-cookie') };
}

async function buy(token, product, quantity, key = randomUUID()) {
  return call('POST', '/api/v1/orders', {
    token, headers: { 'idempotency-key': key },
    body: { items: [{ productId: product.id, quantity, expectedUnitPrice: product.price }] },
  });
}

async function pay(token, order, scenario) {
  const response = await call('POST', `/api/v1/orders/${order.id}/payments`, {
    token, headers: { 'idempotency-key': randomUUID() }, body: { method: 'PIX_SIMULADO', scenario },
  });
  expect(response, 202, `pagamento ${scenario} aceito`);
}

async function until(token, id, done, what) {
  for (let attempt = 0; attempt < 40; attempt++) {
    const { body } = await call('GET', `/api/v1/orders/${id}`, { token });
    if (done(body)) { console.log(`ok  ${what}`); return body; }
    await sleep(500);
  }
  throw new Error(`Não aconteceu a tempo: ${what}`);
}

const products = expect(await call('GET', '/api/v1/products?limit=100'), 200, 'lista de produtos').items;
const mouse = products.find(product => product.name === 'Mouse Marfim');
assert.ok(mouse, 'os produtos de exemplo deveriam existir');

const email = `smoke-${randomUUID()}@example.com`;
const password = 'Senha123!';
expect(await call('POST', '/api/v1/auth/register',
  { body: { name: 'Pessoa de Teste', email, password, phone: '11999999999' } }), 201, 'cadastro');
const user = await login(email, password);
const token = user.accessToken;

expect(await call('GET', '/api/v1/orders'), 401, 'pedidos sem login são recusados');
expect(await call('GET', '/api/v1/admin/orders', { token }), 403, 'cliente não entra no admin');
expect(await call('GET', `/internal/products?ids=${mouse.id}`), 404, 'rota interna não sai pelo gateway');
expect(await call('GET', '/actuator/health'), 404, 'actuator não sai pelo gateway');

const key = randomUUID();
const order = expect(await buy(token, mouse, 1, key), 201, 'pedido criado');
assert.equal(order.status, 'AGUARDANDO_PAGAMENTO');
const replay = await buy(token, mouse, 1, key);
assert.equal(replay.body.id, order.id);
assert.equal(replay.headers.get('idempotency-replayed'), 'true');
console.log('ok  repetir a mesma chave devolve o mesmo pedido');
expect(await buy(token, mouse, 2, key), 409, 'mesma chave com outro conteúdo é recusada');
expect(await buy(token, { ...mouse, price: '1.00' }, 1), 409, 'preço diferente do atual é avisado');

await pay(token, order, 'RECUSAR');
await until(token, order.id, o => o.payment?.lastAttempt?.status === 'RECUSADA' && o.status === 'AGUARDANDO_PAGAMENTO',
  'recusa mantém o pedido aberto');
await pay(token, order, 'APROVAR');
await until(token, order.id, o => o.status === 'PAGO', 'pedido pago');

const admin = await login(env.ADMIN_EMAIL, env.ADMIN_PASSWORD);
expect(await call('POST', `/api/v1/admin/orders/${order.id}/ship`, { token: admin.accessToken }), 200, 'pedido enviado');
expect(await call('POST', `/api/v1/admin/orders/${order.id}/deliver`, { token: admin.accessToken }), 200, 'pedido entregue');

const cookie = user.cookie.split(';')[0];
expect(await call('POST', '/api/v1/auth/refresh', { headers: { cookie } }), 200, 'sessão renovada');
expect(await call('POST', '/api/v1/auth/logout', { token }), 204, 'logout');
expect(await call('POST', '/api/v1/auth/refresh', { headers: { cookie } }), 401, 'sessão encerrada não renova');

const status = expect(await call('GET', '/api/v1/status'), 200, 'página de saúde');
console.log(status.services.map(service => `${service.name}=${service.status}`).join(' '));
console.log('\nTudo certo.');
