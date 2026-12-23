// Provas do caminho outbox > Debezium > Kafka > worker, com a pilha do Compose no ar.
// Uso: ./dev.ps1 events            todas as etapas
//      ./dev.ps1 events kafka,bad  só as escolhidas
import assert from 'node:assert/strict';
import { execFile, execFileSync, spawn } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { promisify } from 'node:util';

const env = Object.fromEntries(readFileSync('.env', 'utf8').split(/\r?\n/)
  .map(line => line.match(/^(\w+)=(.*)$/)).filter(Boolean).map(m => [m[1], m[2]]));
const base = `http://localhost:${env.GATEWAY_PORT ?? 8080}`;
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const seconds = began => Number(((performance.now() - began) / 1000).toFixed(1));

const options = { maxBuffer: 512 * 1024 * 1024, encoding: 'utf8' };
const compose = (...args) => execFileSync('docker', ['compose', ...args], { ...options, stdio: 'pipe' });
const composeAsync = async (...args) => (await promisify(execFile)('docker', ['compose', ...args], options)).stdout;
const sql = (database, text) => compose('exec', '-T', 'postgres', 'psql', '-U', 'postgres', '-d', database,
  '-v', 'ON_ERROR_STOP=1', '-qAt', '-c', text).trim();
const sqlAsync = (database, text) => composeAsync('exec', '-T', 'postgres', 'psql', '-U', 'postgres', '-d', database,
  '-v', 'ON_ERROR_STOP=1', '-qAt', '-c', text);
const rows = text => text ? text.split(/\r?\n/).map(line => line.split('|')) : [];
const kafka = (script, ...args) => compose('exec', '-T', 'kafka', `/opt/kafka/bin/${script}.sh`,
  '--bootstrap-server', 'kafka:9092', ...args);

async function call(method, path, { token, body } = {}) {
  const response = await fetch(base + path, {
    method,
    headers: {
      ...(token && { authorization: `Bearer ${token}` }),
      ...(body && { 'content-type': 'application/json' }),
      ...(method === 'POST' && { 'idempotency-key': randomUUID() }),
    },
    body: body && JSON.stringify(body),
  });
  return { status: response.status, body: await response.json().catch(() => null) };
}

async function must(status, ...request) {
  const response = await call(...request);
  assert.equal(response.status, status, `${request[0]} ${request[1]}: ${JSON.stringify(response.body)}`);
  return response.body;
}

async function until(what, done, limit = 120_000) {
  const began = performance.now();
  for (;;) {
    if (await done()) return seconds(began);
    if (performance.now() - began > limit) throw new Error(`Não aconteceu em ${limit / 1000} s: ${what}`);
    await sleep(200);
  }
}

const login = async (email, password) =>
  (await must(200, 'POST', '/api/v1/auth/login', { body: { email, password } })).accessToken;
const adminToken = () => login(env.ADMIN_EMAIL, env.ADMIN_PASSWORD);

async function createProduct(name) {
  const token = await adminToken();
  const [category] = (await must(200, 'GET', '/api/v1/categories')).items;
  const product = await must(201, 'POST', '/api/v1/admin/products', { token,
    body: { name, description: 'Produto criado pela prova de eventos', price: '10.00', categoryIds: [category.id] } });
  await until('produto chegar à réplica', async () => {
    const { status, body } = await call('POST', `/api/v1/admin/stock/${product.id}/replenishments`,
      { token, body: { quantity: 1, reason: 'Prova de eventos' } });
    assert.ok(status < 300 || body?.code === 'PRODUCT_NOT_FOUND', JSON.stringify(body));
    return status < 300;
  });
  return product;
}

/** Compras, pagamentos, preços e estoque que esgota e volta, tudo pela API. */
async function traffic(duration, state) {
  const end = performance.now() + duration * 1000;
  const count = { compras: 0, pagamentos: 0, precos: 0, reposicoes: 0, falhas: {} };
  const failed = response => {
    const name = `${response.status} ${response.body?.code}`;
    if (name !== '409 ORDER_LIMIT_EXCEEDED') count.falhas[name] = (count.falhas[name] ?? 0) + 1;
  };
  const buyAndPay = async (token, product) => {
    const order = await call('POST', '/api/v1/orders', { token,
      body: { items: [{ productId: product.id, quantity: 1, expectedUnitPrice: product.price }] } });
    if (order.status !== 201) { failed(order); await sleep(200); return false; }
    count.compras++;
    const pay = await call('POST', `/api/v1/orders/${order.body.id}/payments`, { token,
      body: { method: 'PIX_SIMULADO', scenario: 'APROVAR' } });
    if (pay.status === 202) count.pagamentos++; else failed(pay);
    return true;
  };
  const loop = async step => { while (performance.now() < end) await step(); };
  await Promise.all([
    ...state.buyers.slice(1).map(token => loop(() => buyAndPay(token, state.plenty))),
    // Só uma unidade por vez: cada compra esgota o produto e cada reposição o traz de volta.
    loop(async () => {
      if (!await buyAndPay(state.buyers[0], state.scarce)) return;
      const refill = await call('POST', `/api/v1/admin/stock/${state.scarce.id}/replenishments`,
        { token: state.admin, body: { quantity: 1, reason: 'Prova de eventos' } });
      if (refill.status < 300) count.reposicoes++; else failed(refill);
    }),
    loop(async () => {
      const { categories, version, name, description } = state.priced;
      const response = await call('PUT', `/api/v1/admin/products/${state.priced.id}`, { token: state.admin, body: {
        name, description, version, categoryIds: categories.map(c => c.id),
        price: `${10 + (count.precos % 80)}.90` } });
      if (response.status === 200) { state.priced = response.body; count.precos++; } else failed(response);
      await sleep(100);
    }),
  ]);
  return count;
}

const LOAD = 'prova-carga';

/** Eventos de produtos fictícios e arquivados, gravados direto no outbox do catalog. */
const loadInsert = amount => `
  INSERT INTO outbox_event (id, aggregatetype, aggregateid, type, payload)
  SELECT id, 'catalog.product', product, 'product.archived', jsonb_build_object(
    'eventId', id, 'eventType', 'product.archived', 'occurredAt', '2026-12-22T00:00:00Z', 'aggregateId', product,
    'aggregateVersion', 1, 'data', jsonb_build_object('name', '${LOAD}', 'description', repeat('x', 200),
      'price', '10.00', 'status', 'ARCHIVED', 'createdAt', '2026-12-22T00:00:00Z', 'images', '[]'::jsonb,
      'categories', jsonb_build_array(jsonb_build_object('id', product, 'name', 'Prova'))))
  FROM (SELECT gen_random_uuid() AS id, gen_random_uuid()::text AS product FROM generate_series(1, ${amount})) AS generated`;

const now = () => sql('postgres', 'SELECT clock_timestamp()');
const FLOWS = [
  { name: 'catalog > order', from: 'catalog', to: 'orders', type: 'catalog.product' },
  { name: 'order > catalog', from: 'orders', to: 'catalog', type: 'order.stock' },
];
const written = (flow, since) => new Map(rows(sql(flow.from, `SELECT id, extract(epoch FROM created_at) * 1000
  FROM outbox_event WHERE aggregatetype = '${flow.type}' AND created_at >= '${since}'`)).map(([id, at]) => [id, +at]));
const applied = (flow, since) => new Map(rows(sql(flow.to, `SELECT event_id, extract(epoch FROM processed_at) * 1000
  FROM processed_event WHERE processed_at >= '${since}'`)).map(([id, at]) => [id, +at]));

/** Espera cada evento gravado aparecer como aplicado e devolve os tempos. */
async function drained(since, limit = 180_000) {
  const result = {};
  for (const flow of FLOWS) {
    const events = written(flow, since);
    let done;
    await until(`aplicar tudo de ${flow.name}`, () => {
      done = applied(flow, since);
      return [...events.keys()].every(id => done.has(id));
    }, limit);
    result[flow.name] = [...events].map(([id, at]) => ({ at, applied: done.get(id) }));
  }
  return result;
}

const percentile = (sorted, p) => Math.round(sorted[Math.min(sorted.length - 1, Math.ceil(sorted.length * p) - 1)]);
function latency(events) {
  const sorted = events.map(event => event.applied - event.at).sort((a, b) => a - b);
  return { eventos: sorted.length, p50: percentile(sorted, .5), p95: percentile(sorted, .95),
    p99: percentile(sorted, .99), max: Math.round(sorted.at(-1)) };
}

function summary(result) {
  return Object.fromEntries(Object.entries(result).map(([flow, events]) => [flow, `${events.length} gravados = aplicados`]));
}

function topic(name) {
  return compose('exec', '-T', 'kafka', 'sh', '-c', `/opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
    --topic ${name} --from-beginning --timeout-ms 5000 2>/dev/null || true`).split(/\r?\n/).filter(Boolean);
}

/** Eventos de pedido ainda não têm consumidor: a conferência é contra o próprio tópico. */
async function ordersReachedTheTopic(since) {
  const ids = rows(sql('orders', `SELECT id FROM outbox_event WHERE aggregatetype = 'order.order'
    AND created_at >= '${since}'`)).flat();
  let missing;
  await until('eventos de pedido no tópico', () => {
    const seen = new Set(topic('order.order.v1').map(line => JSON.parse(line).eventId));
    missing = ids.filter(id => !seen.has(id));
    return missing.length === 0;
  }, 60_000);
  return `${ids.length} gravados = no tópico`;
}

/** No fim, os dois lados têm de contar a mesma história. */
function sameState() {
  const prices = sql('catalog', `SELECT id, price, status, version FROM product ORDER BY id`);
  const replica = sql('orders', `SELECT product_id, price, status, version FROM product_replica
    WHERE name <> '${LOAD}' ORDER BY product_id`);
  assert.equal(replica, prices, 'réplica de produto diferente do catálogo');
  const stock = sql('orders', `SELECT product_id, total_quantity > reserved_quantity FROM stock ORDER BY product_id`);
  const availability = sql('catalog', 'SELECT product_id, available FROM product_availability ORDER BY product_id');
  assert.equal(availability, stock, 'disponibilidade no catálogo diferente do estoque');
}

const connectorsRunning = () => {
  try {
    return ['catalog', 'order'].every(name => (compose('exec', '-T', 'connect', 'curl', '-s',
      `localhost:8083/connectors/${name}/status`).match(/"state":"RUNNING"/g) ?? []).length === 2);
  } catch { return false; }
};
/** Mensagens publicadas que os dois grupos ainda não confirmaram. */
const lag = () => ['order', 'catalog'].flatMap(group => kafka('kafka-consumer-groups', '--describe', '--group', group)
  .split('\n').filter(line => line.startsWith(`${group} `)).map(line => Number(line.trim().split(/\s+/)[5])))
  .reduce((sum, value) => sum + value, 0);
const serviceUp = async name => (await call('GET', '/api/v1/status')).body?.services
  .find(service => service.name === name)?.status !== 'DOWN';
const logs = (service, since) => compose('logs', '--no-log-prefix', '--since', since, service);

const steps = {
  async normal(state) {
    const since = now();
    const load = sqlAsync('catalog', `DO $$ BEGIN FOR i IN 1..400 LOOP ${loadInsert(10)}; COMMIT;
      PERFORM pg_sleep(0.05); END LOOP; END $$`);
    const count = await traffic(20, state);
    await load;
    assert.ok(count.compras > 0);
    assert.deepEqual(count.falhas, {}, 'nada caiu, então nada podia falhar');
    const result = await drained(since);
    console.log('tráfego pela API:', count);
    for (const [flow, events] of Object.entries(result)) {
      const span = (Math.max(...events.map(e => e.at)) - Math.min(...events.map(e => e.at))) / 1000;
      console.log(`${flow}: ms`, latency(events), `a ${Math.round(events.length / span)} eventos/s`);
    }
    console.log('pedidos:', await ordersReachedTheTopic(since));
  },

  async burst() {
    const since = now();
    const amount = 20_000;
    await sqlAsync('catalog', loadInsert(amount));
    const events = (await drained(since))['catalog > order'];
    const first = Math.min(...events.map(e => e.applied));
    const last = Math.max(...events.map(e => e.applied));
    console.log(`${amount} eventos de uma vez: ${Math.round(amount / ((last - first) / 1000))} aplicados/s,`,
      `último aplicado ${((last - Math.max(...events.map(e => e.at))) / 1000).toFixed(1)} s depois de gravado`);
  },

  async kafka(state) {
    const since = now();
    const stop = Number(process.env.OUTAGE ?? 40);
    compose('kill', 'kafka');
    const count = await traffic(stop, state);
    console.log(`${stop} s sem Kafka, pela API:`, count);
    assert.ok(count.compras > 0 && count.precos > 0);
    assert.deepEqual(count.falhas, {}, 'a compra não pode depender do Kafka');
    const waiting = FLOWS.reduce((sum, flow) => sum + written(flow, since).size, 0);
    compose('start', 'kafka');
    const began = performance.now();
    const result = await drained(since);
    console.log(`atraso de ${waiting} eventos zerado ${seconds(began)} s depois de religar`, summary(result));
    console.log('pedidos:', await ordersReachedTheTopic(since));
    assert.ok(connectorsRunning(), 'conectores deveriam continuar RUNNING');
  },

  async start(state) {
    // Os serviços precisam subir e vender sem Kafka, e voltar a consumir sozinhos.
    compose('kill', 'kafka');
    compose('restart', 'catalog', 'order');
    const ready = await until('serviços no ar sem Kafka', async () =>
      (await call('GET', '/api/v1/products')).status === 200 && (await call('GET', '/api/v1/orders',
        { token: state.buyers[0] })).status === 200);
    const since = now();
    const count = await traffic(10, state);
    console.log(`subiram sem Kafka em ${ready} s; em 10 s pela API:`, count);
    assert.ok(count.compras > 0);
    compose('start', 'kafka');
    const began = performance.now();
    const result = await drained(since);
    console.log(`voltaram a consumir e zeraram em ${seconds(began)} s`, summary(result));
    console.log('pedidos:', await ordersReachedTheTopic(since));
  },

  async connect(state) {
    const since = now();
    compose('kill', 'connect');
    const [count] = await Promise.all([traffic(15, state), sqlAsync('catalog', loadInsert(10_000))]);
    console.log('15 s sem Connect, pela API:', count);
    assert.deepEqual(count.falhas, {});
    console.log('WAL retido por slot:', sql('postgres', `SELECT string_agg(slot_name || ' ' ||
      pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), restart_lsn)), ', ') FROM pg_replication_slots`));
    compose('start', 'connect');
    const began = performance.now();
    console.log(`zerou ${await drained(since).then(r => (console.log(summary(r)), seconds(began)))} s depois de religar`);
    console.log('pedidos:', await ordersReachedTheTopic(since));
  },

  async worker() {
    const since = now();
    const amount = 10_000;
    const done = () => Number(sql('orders', `SELECT count(*) FROM processed_event WHERE processed_at >= '${since}'`));
    await sqlAsync('catalog', loadInsert(amount));
    await until('uma parte aplicada', () => done() > amount * .2);
    compose('kill', 'order');
    const before = done();
    assert.ok(before < amount, 'o worker acabou antes de ser derrubado');
    const restarted = new Date().toISOString();
    compose('start', 'order');
    const began = performance.now();
    const events = (await drained(since))['catalog > order'];
    const repeated = (logs('order', restarted).match(/event_repeated/g) ?? []).length;
    console.log(`derrubado com ${before} de ${amount} aplicados; completou ${events.length} em ${seconds(began)} s.`,
      `Entregues de novo e ignorados: ${repeated}`);
    assert.equal(Number(sql('orders', `SELECT count(*) FROM product_replica WHERE name = '${LOAD}'
      AND updated_at >= '${since}'`)), amount);
    await until('order no ar', () => serviceUp('order'));
  },

  async repeated(state) {
    const event = JSON.parse(sql('catalog', `SELECT payload FROM outbox_event WHERE aggregateid = '${state.priced.id}'
      ORDER BY created_at DESC LIMIT 1`));
    const old = { ...event, eventId: randomUUID(), aggregateVersion: event.aggregateVersion - 1,
      data: { ...event.data, price: '1.00' } };
    const read = () => sql('orders', `SELECT price, version FROM product_replica WHERE product_id = '${state.priced.id}'`);
    const before = read();
    const began = new Date(Date.now() - 1000).toISOString();
    await produce('catalog.product.v1', state.priced.id, [event, old]);
    await until('evento antigo ser visto', () => sql('orders',
      `SELECT count(*) FROM processed_event WHERE event_id = '${old.eventId}'`) === '1');
    assert.ok(logs('order', began).includes(`event_repeated id=${event.eventId}`));
    assert.equal(read(), before);
    console.log('repetido e fora de ordem: réplica continua em', before.replace('|', ', versão '));
  },

  async bad(state) {
    const dlt = 'catalog.product.v1.order.dlt';
    const start = topic(dlt).length;
    const marker = randomUUID();
    const began = performance.now();
    // A regra temporária faz o papel de um defeito no consumidor, que depois é corrigido.
    sql('orders', `ALTER TABLE product_replica ADD CONSTRAINT prova CHECK (name <> '${marker}') NOT VALID`);
    try {
      const { categories, version, description, price } = state.priced;
      state.priced = await must(200, 'PUT', `/api/v1/admin/products/${state.priced.id}`, { token: await adminToken(),
        body: { name: marker, description, version, price, categoryIds: categories.map(c => c.id) } });
      await until('evento no dead letter topic', () => topic(dlt).length === start + 1);
      console.log(`evento com defeito foi para ${dlt} em cerca de ${seconds(began)} s`);
    } finally {
      sql('orders', 'ALTER TABLE product_replica DROP CONSTRAINT prova');
    }
    const name = () => sql('orders', `SELECT name FROM product_replica WHERE product_id = '${state.priced.id}'`);
    assert.notEqual(name(), marker);
    console.log(compose('run', '--rm', '-T', '--no-deps', '--entrypoint', 'java', 'order', '-cp', 'app.jar:lib/*',
      'com.ecommerce.platform.events.DltReplay', dlt).trim().split('\n').at(-1));
    await until('evento reenviado ser aplicado', () => name() === marker);
    console.log('defeito corrigido, evento reenviado e aplicado');
  },

  async instances() {
    compose('up', '-d', '--no-deps', '--no-recreate', '--scale', 'order=2', 'order');
    const members = () => new Set(kafka('kafka-consumer-groups', '--describe', '--group', 'order')
      .split('\n').filter(line => line.startsWith('order ')).map(line => line.trim().split(/\s+/)[6])).size;
    console.log(`duas instâncias dividindo as partições em ${await until('rebalanceamento', () => members() === 2)} s`);
    const since = now();
    await sqlAsync('catalog', loadInsert(10_000));
    await until('começar', () => Number(sql('orders', `SELECT count(*) FROM processed_event WHERE processed_at >= '${since}'`)) > 500);
    execFileSync('docker', ['kill', `${compose('ps', '-q', 'order').trim().split(/\s+/)[1]}`], { stdio: 'pipe' });
    const began = performance.now();
    const result = await drained(since);
    console.log(`uma derrubada no meio; a outra terminou em ${seconds(began)} s`, summary(result));
    compose('up', '-d', '--no-deps', '--no-recreate', '--wait', '--scale', 'order=1', 'order');
  },

  async postgres(state) {
    const since = now();
    const running = traffic(20, state);
    await sleep(5000);
    compose('kill', 'postgres');
    await sleep(5000);
    compose('start', 'postgres');
    const count = await running;
    assert.ok(count.compras > 0);
    console.log('PostgreSQL derrubado por 5 s durante o tráfego:', count);
    const began = performance.now();
    const result = await drained(since);
    console.log(`zerou em ${seconds(began)} s`, summary(result), 'pedidos:', await ordersReachedTheTopic(since));
  },

  async slot(state) {
    // O pior caso do limite de WAL: o slot se perde e o que estava nele não volta pelo WAL.
    await until('conectores no ar', connectorsRunning);
    const since = now();
    compose('kill', 'connect');
    await traffic(5, state);
    await until('slot liberado', () => sql('postgres',
      "SELECT count(*) FROM pg_replication_slots WHERE active") === '0');
    sql('postgres', "SELECT pg_drop_replication_slot(slot_name) FROM pg_replication_slots WHERE slot_name IN ('catalog_outbox', 'orders_outbox')");
    compose('start', 'connect');
    const began = performance.now();
    const result = await drained(since);
    console.log(`slots perdidos, recuperado pela tabela de outbox em ${seconds(began)} s`, summary(result));
    console.log('pedidos:', await ordersReachedTheTopic(since));
    console.log(`republicação da tabela inteira consumida em mais ${await until('fila zerar', () => lag() === 0)} s`);
  },
};

function produce(name, key, events) {
  return new Promise((resolve, reject) => {
    const process = spawn('docker', ['compose', 'exec', '-T', 'kafka', '/opt/kafka/bin/kafka-console-producer.sh',
      '--bootstrap-server', 'kafka:9092', '--topic', name, '--reader-property', 'parse.key=true',
      '--reader-property', 'key.separator=\t'], { stdio: ['pipe', 'ignore', 'inherit'] });
    process.on('exit', code => code === 0 ? resolve() : reject(new Error(`producer saiu com ${code}`)));
    process.stdin.end(events.map(event => `${key}\t${JSON.stringify(event)}\n`).join(''));
  });
}

const chosen = process.argv[2]?.split(',') ?? Object.keys(steps);
const label = randomUUID().slice(0, 8);
const state = {
  plenty: await createProduct(`Prova ${label} com estoque`),
  scarce: await createProduct(`Prova ${label} de uma unidade`),
  priced: await createProduct(`Prova ${label} de preço`),
  buyers: [],
};
await must(200, 'POST', `/api/v1/admin/stock/${state.plenty.id}/replenishments`,
  { token: await adminToken(), body: { quantity: 9000, reason: 'Prova de eventos' } });
const accounts = [];
for (let i = 0; i < 6; i++) {
  const account = { email: `events-${randomUUID()}@example.com`, password: 'Senha123!' };
  await must(201, 'POST', '/api/v1/auth/register', { body: { ...account, name: 'Pessoa de Teste', phone: '11999999999' } });
  accounts.push(account);
}
try {
  for (const name of chosen) {
    console.log(`\n== ${name}`);
    // O token vale 5 minutos, menos do que a prova inteira.
    state.admin = await adminToken();
    state.buyers = await Promise.all(accounts.map(({ email, password }) => login(email, password)));
    const began = performance.now();
    await steps[name](state);
    await until('os dois lados iguais', () => { try { sameState(); return true; } catch { return false; } }, 30_000)
      .catch(() => sameState());
    console.log(`ok  ${name} (${seconds(began)} s), estado igual nos dois bancos`);
  }
} finally {
  // Se uma etapa parou no meio, algo pode ter ficado desligado.
  compose('up', '-d', '--wait', '--no-recreate');
  const token = await adminToken();
  for (const product of [state.plenty, state.scarce, state.priced]) {
    await call('POST', `/api/v1/admin/products/${product.id}/archive`, { token });
  }
  sql('orders', `DELETE FROM product_replica WHERE name = '${LOAD}'`);
  sql('catalog', `DELETE FROM outbox_event WHERE payload->'data'->>'name' = '${LOAD}'`);
  sql('search', `DELETE FROM product WHERE data->>'name' = '${LOAD}'`);
}
console.log('\nTudo certo.');
