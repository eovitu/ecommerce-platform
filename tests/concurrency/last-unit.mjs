// 200 pessoas disputam a última unidade, com os pedidos divididos entre as instâncias do order.
// Rode por ./dev.ps1 race: a reserva dura 20 s e o script espera ela vencer.
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { resolve4 } from 'node:dns/promises';

const gateway = 'http://gateway:8080';
// As contas entram direto pelo identity: no gateway, um endereço só cria 10 por minuto.
const identity = 'http://identity:8080';
const buyers = Number(process.env.BUYERS ?? 200);
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

async function call(base, method, path, { token, body, key } = {}) {
  const response = await fetch(base + path, {
    method,
    headers: {
      ...(token && { authorization: `Bearer ${token}` }),
      ...(body && { 'content-type': 'application/json' }),
      ...(key && { 'idempotency-key': key }),
    },
    body: body && JSON.stringify(body),
  });
  const text = await response.text();
  return { status: response.status, body: text ? JSON.parse(text) : null };
}

async function login(email, password, base = gateway) {
  const { status, body } = await call(base, 'POST', '/api/v1/auth/login', { body: { email, password } });
  assert.equal(status, 200, JSON.stringify(body));
  return body.accessToken;
}

const admin = await login(process.env.ADMIN_EMAIL, process.env.ADMIN_PASSWORD);
const stockOf = async id => (await call(gateway, 'GET', '/api/v1/admin/stock?limit=100', { token: admin }))
  .body.items.find(item => item.productId === id);

const products = (await call(gateway, 'GET', '/api/v1/products?limit=100')).body.items;
const limited = products.find(product => product.name === 'Teclado Menta');
const start = await stockOf(limited.id);
assert.equal(start.availableQuantity, 1, `a prova precisa começar com 1 unidade livre: ${JSON.stringify(start)}`);

console.log(`Criando ${buyers} contas...`);
const tokens = [];
const pending = Array.from({ length: buyers }, () => `race-${randomUUID()}@example.com`);
await Promise.all(Array.from({ length: 4 }, async () => {
  for (let email = pending.pop(); email; email = pending.pop()) {
    const password = 'Senha123!';
    const { status, body } = await call(identity, 'POST', '/api/v1/auth/register',
      { body: { name: 'Pessoa de Teste', email, password, phone: '11999999999' } });
    assert.equal(status, 201, JSON.stringify(body));
    tokens.push(await login(email, password, identity));
  }
}));

const instances = (await resolve4('order')).map(ip => `http://${ip}:8080`);
console.log(`Instâncias do order: ${instances.length}`);
const order = product => ({ items: [{ productId: product.id, quantity: 1, expectedUnitPrice: product.price }] });
const began = performance.now();
const results = await Promise.all(tokens.map(async (token, index) => ({
  token,
  instance: index % instances.length,
  ...await call(instances[index % instances.length], 'POST', '/api/v1/orders',
    { token, key: randomUUID(), body: order(limited) }),
})));
const elapsed = Math.round(performance.now() - began);

const tally = {};
for (const { status, body } of results) {
  const name = status === 201 ? '201 pedido criado' : `${status} ${body?.code}`;
  tally[name] = (tally[name] ?? 0) + 1;
}
console.log(`${buyers} compras simultâneas em ${elapsed} ms:`, tally);
const winners = results.filter(result => result.status === 201);
assert.equal(winners.length, 1);
assert.equal(tally['409 OUT_OF_STOCK'], buyers - 1);
assert.deepEqual(await stockOf(limited.id), { ...start, reservedQuantity: start.reservedQuantity + 1, availableQuantity: 0 });
console.log('ok  uma venda, estoque reservado = 1');

// Pagamento que chega depois do vencimento.
const [winner] = winners;
const pay = await call(gateway, 'POST', `/api/v1/orders/${winner.body.id}/payments`,
  { token: winner.token, key: randomUUID(), body: { method: 'PIX_SIMULADO', scenario: 'ATRASAR' } });
assert.equal(pay.status, 202, JSON.stringify(pay.body));
let last;
const seen = new Set();
for (let attempt = 0; attempt < 90 && last !== 'RECONCILIACAO_PENDENTE'; attempt++) {
  last = (await call(gateway, 'GET', `/api/v1/orders/${winner.body.id}`, { token: winner.token })).body.status;
  seen.add(last);
  await sleep(500);
}
console.log(`Pedido passou por: ${[...seen].join(' > ')}`);
assert.equal(last, 'RECONCILIACAO_PENDENTE');
await sleep(6000);
assert.deepEqual(await stockOf(limited.id), start);
console.log('ok  pagamento atrasado foi para reconciliação e o estoque voltou uma vez só');
