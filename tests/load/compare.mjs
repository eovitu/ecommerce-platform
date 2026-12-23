// Mede cada opção mais de uma vez e alternando, para uma oscilação do PC não decidir o resultado.
// Uso: ./dev.ps1 lock   trava ligada e desligada, com 100 pessoas no mesmo produto
//      ./dev.ps1 cache  vitrine com e sem Redis
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

const env = Object.fromEntries(readFileSync('.env', 'utf8').split(/\r?\n/)
  .map(line => line.match(/^(\w+)=(.*)$/)).filter(Boolean).map(m => [m[1], m[2]]));
const base = `http://localhost:${env.GATEWAY_PORT ?? 8080}`;
const docker = (args, extra = {}) => execFileSync('docker', args,
  { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], env: { ...process.env, ...extra } });
const k6 = (script, vars, seconds = 15) => JSON.parse(docker(['run', '--rm', '--network', 'ecommerce-platform_apps',
  '-v', `${resolve('tests/load')}:/load:ro`, '-e', `SECONDS=${seconds}`, ...Object.entries(vars).flatMap(([k, v]) => ['-e', `${k}=${v}`]),
  'grafana/k6:2.4.0', 'run', '--quiet', '--log-output=none', `/load/${script}`]));
const sql = (database, text) => docker(['compose', 'exec', '-T', 'postgres', 'psql', '-U', 'postgres', '-d', database,
  '-v', 'ON_ERROR_STOP=1', '-qAt', '-c', text]).trim();

async function call(method, path, body, token) {
  const response = await fetch(base + path, { method, body: body && JSON.stringify(body), headers: {
    'content-type': 'application/json', 'idempotency-key': randomUUID(), ...(token && { authorization: `Bearer ${token}` }) } });
  if (!response.ok && response.status !== 404) throw new Error(`${method} ${path}: ${response.status} ${await response.text()}`);
  return { status: response.status, body: await response.json() };
}

async function lock() {
  const admin = (await call('POST', '/api/v1/auth/login', { email: env.ADMIN_EMAIL, password: env.ADMIN_PASSWORD })).body.accessToken;
  const [category] = (await call('GET', '/api/v1/categories')).body.items;
  const products = [];
  for (let i = 0; i < 11; i++) {
    const { body } = await call('POST', '/api/v1/admin/products', { name: `Prova de carga ${randomUUID().slice(0, 8)}`,
      description: 'Produto criado pela prova', price: '10.00', categoryIds: [category.id] }, admin);
    products.push({ id: body.id, price: body.price });
  }
  for (const { id } of products) {
    const refill = () => call('POST', `/api/v1/admin/stock/${id}/replenishments`, { quantity: 10000, reason: 'Prova de carga' }, admin);
    while ((await refill()).status === 404) await new Promise(done => setTimeout(done, 200));
    for (let i = 0; i < 4; i++) await refill();
  }
  const ids = products.map(product => `'${product.id}'`).join(',');
  try {
    for (const enabled of ['false', 'true', 'false', 'true']) {
      docker(['compose', 'up', '-d', '--wait', 'order'], { ORDERS_LOCK_ENABLED: enabled, ORDERS_MAX_ACTIVE_PER_USER: '100000' });
      // Aquece a JVM recém-criada; o resultado desta rodada não vale.
      k6('lock.js', { PRODUCTS: JSON.stringify(products) }, 8);
      console.log(`trava ${enabled === 'true' ? 'ligada   ' : 'desligada'}`, JSON.stringify(k6('lock.js', { PRODUCTS: JSON.stringify(products) })));
      const wrong = sql('orders', `SELECT count(*) FROM stock s WHERE product_id IN (${ids}) AND reserved_quantity <>
        (SELECT coalesce(sum(quantity), 0) FROM stock_reservation r WHERE r.product_id = s.product_id AND r.status = 'ATIVA')`);
      if (wrong !== '0') throw new Error('estoque reservado diferente da soma das reservas');
    }
  } finally {
    docker(['compose', 'up', '-d', '--wait', 'order']);
    // Vence as reservas da prova agora, para o worker devolver o estoque.
    sql('orders', `WITH o AS (UPDATE orders SET expires_at = now() WHERE status = 'AGUARDANDO_PAGAMENTO' AND id IN
      (SELECT order_id FROM order_item WHERE product_id IN (${ids})) RETURNING id, expires_at)
      UPDATE stock_reservation r SET expires_at = o.expires_at FROM o WHERE r.order_id = o.id`);
    for (const { id } of products) await call('POST', `/api/v1/admin/products/${id}/archive`, undefined, admin);
  }
}

async function cache() {
  const IDS = JSON.stringify((await call('GET', '/api/v1/products')).body.items.map(item => item.id));
  k6('catalog.js', { IDS }, 8);
  try {
    for (const redis of [false, true, false, true]) {
      docker(['compose', redis ? 'start' : 'stop', 'redis']);
      await new Promise(done => setTimeout(done, 4000));
      console.log(redis ? 'com Redis' : 'sem Redis', JSON.stringify(k6('catalog.js', { IDS })));
    }
  } finally {
    docker(['compose', 'start', 'redis']);
  }
}

await { lock, cache }[process.argv[2]]();
