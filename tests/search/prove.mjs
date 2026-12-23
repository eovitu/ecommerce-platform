// Provas da busca com a pilha do Compose no ar (perfis essencial e busca).
// Uso: node tests/search/prove.mjs                    todas as etapas
//      node tests/search/prove.mjs relevance,outage   só as escolhidas
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { randomBytes, randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';

const env = Object.fromEntries(readFileSync('.env', 'utf8').split(/\r?\n/)
  .map(line => line.match(/^(\w+)=(.*)$/)).filter(Boolean).map(m => [m[1], m[2].replace(/^'|'$/g, '')]));
const base = `http://localhost:${env.GATEWAY_PORT ?? 8080}`;
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
const seconds = began => Number(((performance.now() - began) / 1000).toFixed(1));
const compose = (...args) => execFileSync('docker', ['compose', ...args], { stdio: 'pipe', encoding: 'utf8' });

/** Em 429 espera o Retry-After e repete, com a mesma chave de idempotência. */
async function call(method, path, { token, body } = {}) {
  const key = randomUUID();
  for (let attempt = 1; ; attempt++) {
    const began = performance.now();
    const response = await fetch(base + path, {
      method,
      headers: {
        ...(token && { authorization: `Bearer ${token}` }),
        ...(body && { 'content-type': 'application/json' }),
        ...(method === 'POST' && { 'idempotency-key': key }),
      },
      body: body && JSON.stringify(body),
    });
    const json = await response.json().catch(() => null);
    if (response.status === 429 && attempt < 5) {
      await sleep(1000 * Number(response.headers.get('retry-after') ?? 1));
      continue;
    }
    return { status: response.status, body: json, ms: Math.round(performance.now() - began) };
  }
}

async function must(status, method, path, options) {
  const response = await call(method, path, options);
  assert.equal(response.status, status, `${method} ${path}: ${response.status} ${JSON.stringify(response.body)}`);
  return response.body;
}

async function until(what, done, limit = 60_000, pause = 200) {
  const began = performance.now();
  for (;;) {
    if (await done()) return seconds(began);
    if (performance.now() - began > limit) throw new Error(`Não aconteceu em ${limit / 1000} s: ${what}`);
    await sleep(pause);
  }
}

/** O token vale 5 minutos; renova com folga. */
function session(email, password) {
  let token;
  let at = 0;
  return async () => {
    if (!token || performance.now() - at > 4 * 60_000) {
      token = (await must(200, 'POST', '/api/v1/auth/login', { body: { email, password } })).accessToken;
      at = performance.now();
    }
    return token;
  };
}

const admin = session(env.ADMIN_EMAIL, env.ADMIN_PASSWORD);
let buyer;

// Só letras, para virar um termo único no índice.
const suffix = 'zq' + Array.from(randomBytes(8), byte => 'bcdfghjklmnpqrstvwxz'[byte % 20]).join('');
const hostile = '<script>alert("x")</script> Adaptador';
const ergo = `Érgo${suffix} apoio lombar`;

// [nome, preço, descrição, segunda categoria?]
const CATALOG = [
  ['Teclado mecânico', '349.90', 'Padrão ABNT2 com switches táteis.'],
  ['Mouse sem fio', '189.90', 'Sensor óptico e receptor USB.'],
  ['Fone de ouvido', '159.90', 'Leve, com almofadas macias.'],
  ['Cadeira de escritório', '899.00', 'Encosto reclinável e altura regulável.'],
  ['Cabo HDMI', '39.90', 'Dois metros, imagem em alta resolução.'],
  ['Kit de botões', '29.90', 'Peças coloridas para montar controles.'],
  ['Cafeteira elétrica', '229.90', 'Jarra de vidro e filtro permanente.'],
  ['Garrafa térmica', '89.90', 'Mantém quente o café que sai da cafeteira.'],
  ['Notebook', '3499.00', 'Tela de 14 polegadas e SSD.'],
  ['Mochila', '199.90', 'Compartimento acolchoado para notebook.'],
  ['Apoio de punho', '59.90', 'Almofada com gel refrigerante.'],
  [hostile, '49.90', 'Conversor de tomada para viagem.'],
  [ergo, '129.90', 'Almofada para as costas.'],
  ['Monitor curvo', '1299.00', 'Painel de 27 polegadas.'],
  ['Webcam', '249.90', 'Imagem nítida para reuniões.'],
  ['Microfone condensador', '399.90', 'Captação cardioide com tripé.', true],
  ['Caixa de som', '229.00', 'Portátil, com conexão sem cabos.', true],
  ['Carregador portátil', '139.90', 'Bateria de alta capacidade.', true],
  ['Luminária de mesa', '119.90', 'LED com ajuste de intensidade.', true],
  ['Roteador', '279.90', 'Sinal em duas frequências.', true],
  ['Impressora', '749.00', 'Tanque de tinta e digitalização.', true],
  ['Pendrive', '44.90', 'Armazenamento de 128 GB.', true],
  ['Smartwatch', '599.00', 'Mede passos e batimentos.', true],
  ['Ventilador de mesa', '109.90', 'Três velocidades e pouco ruído.', true],
  ['Estabilizador', '319.00', 'Protege contra variação de energia.', true],
];

// primeiro: nome que deve vir no topo; fora: nomes que não podem aparecer.
const QUERIES = [
  { what: 'sem acento', q: 'teclado mecanico', first: 'Teclado mecânico', out: ['Cadeira de escritório', 'Cabo HDMI'] },
  { what: 'sem acento', q: 'cadeira de escritorio', first: 'Cadeira de escritório', out: ['Cabo HDMI', 'Mouse sem fio'] },
  { what: 'plural', q: 'cadeiras', first: 'Cadeira de escritório', out: ['Teclado mecânico'] },
  { what: 'plural', q: 'mochilas', first: 'Mochila', out: ['Cafeteira elétrica'] },
  { what: 'singular', q: 'botão', first: 'Kit de botões', out: ['Fone de ouvido'] },
  { what: 'plural sem acento', q: 'botoes', first: 'Kit de botões', out: ['Fone de ouvido'] },
  { what: 'erro de digitação', q: 'tecldo', first: 'Teclado mecânico', out: ['Cadeira de escritório'] },
  { what: 'erro de digitação', q: 'cafeteura', first: 'Cafeteira elétrica', out: ['Notebook'] },
  { what: 'erro de digitação', q: 'notebok', first: 'Notebook', out: ['Webcam'] },
  { what: 'maiúsculas', q: 'MOUSE SEM FIO', first: 'Mouse sem fio', out: ['Cabo HDMI'] },
  { what: 'maiúsculas', q: 'hdmi', first: 'Cabo HDMI', out: ['Mouse sem fio'] },
  { what: 'só na descrição', q: 'refrigerante', first: 'Apoio de punho', out: ['Teclado mecânico'] },
  { what: 'nome antes da descrição', q: 'cafeteira', first: 'Cafeteira elétrica', out: ['Mochila'] },
  { what: 'nome antes da descrição', q: 'notebook', first: 'Notebook', out: ['Cafeteira elétrica'] },
  { what: 'várias palavras', q: 'fone de ouvido', first: 'Fone de ouvido', out: ['Teclado mecânico'] },
];

const normalize = text => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();

/** Confere os limites das posições e devolve os trechos destacados, sem acento e em minúsculas. */
function marked(text, ranges) {
  return ranges.map(([start, end]) => {
    assert.ok(Number.isInteger(start) && Number.isInteger(end) && start >= 0 && start < end && end <= text.length,
      `posição inválida [${start}, ${end}) em "${text}"`);
    return normalize(text.slice(start, end));
  });
}

const state = { categories: [], products: [] };
const active = () => state.products.filter(product => !product.archived);
const named = name => state.products.find(product => product.name === name);
const path = params => `/api/v1/search?${new URLSearchParams(params)}`;
const search = params => must(200, 'GET', path(params));
/** Todos os produtos ativos desta execução, pelo termo único da descrição. */
const mine = (params = {}) => search({ q: suffix, size: 100, ...params });

async function setup() {
  for (const label of ['A', 'B']) {
    state.categories.push(await must(201, 'POST', '/api/v1/admin/categories',
      { token: await admin(), body: { name: `Prova ${suffix} ${label}` } }));
  }
  for (const [name, price, description, second] of CATALOG) {
    const product = await must(201, 'POST', '/api/v1/admin/products', { token: await admin(), body: {
      name, price, description: `${description} Lote ${suffix}.`, categoryIds: [state.categories[second ? 1 : 0].id] } });
    state.products.push(product);
  }
  for (const name of ['Teclado mecânico', 'Mouse sem fio', 'Cabo HDMI', 'Webcam', 'Pendrive']) await stock(named(name));

  const account = { email: `search-${randomUUID()}@example.com`, password: 'Senha123!' };
  await must(201, 'POST', '/api/v1/auth/register', { body: { ...account, name: 'Pessoa de Teste', phone: '11999999999' } });
  buyer = session(account.email, account.password);

  const took = await until('os produtos aparecerem na busca', async () => {
    const { status, body } = await call('GET', path({ q: suffix, size: 100 }));
    return status === 200 && body.total === CATALOG.length && body.items.filter(item => item.available).length === 5;
  }, 90_000, 500);
  console.log(`${CATALOG.length} produtos criados (lote ${suffix}), na busca ${took} s depois`);
}

/** O order só aceita reposição depois que o produto chega à réplica dele. */
async function stock(product, quantity = 20) {
  const token = await admin();
  await until(`repor estoque de ${product.name}`, async () => {
    const { status, body } = await call('POST', `/api/v1/admin/stock/${product.id}/replenishments`,
      { token, body: { quantity, reason: 'Prova da busca' } });
    assert.ok(status < 300 || body?.code === 'PRODUCT_NOT_FOUND', JSON.stringify(body));
    return status < 300;
  });
  product.stocked = true;
}

async function reprice(product, price) {
  const { name, description, version, categories } = product;
  Object.assign(product, await must(200, 'PUT', `/api/v1/admin/products/${product.id}`, { token: await admin(),
    body: { name, description, version, price, categoryIds: categories.map(c => c.id) } }));
}

/** Compra e paga. A réplica do order pode estar um instante atrás do preço do catálogo. */
async function buyAndPay(product, quantity) {
  const token = await buyer();
  let order;
  await until(`comprar ${product.name}`, async () => {
    const response = await call('POST', '/api/v1/orders', { token,
      body: { items: [{ productId: product.id, quantity, expectedUnitPrice: product.price }] } });
    if (response.status === 201) order = response.body;
    else assert.equal(response.body?.code, 'PRICE_CHANGED', JSON.stringify(response.body));
    return order;
  }, 20_000, 500);
  await must(202, 'POST', `/api/v1/orders/${order.id}/payments`,
    { token, body: { method: 'PIX_SIMULADO', scenario: 'APROVAR' } });
}

/** Milissegundos até a busca devolver o preço atual do produto. */
async function untilPrice(product, limit = 30_000) {
  const began = performance.now();
  await until(`a busca mostrar ${product.price} em ${product.name}`, async () => {
    const { status, body } = await call('GET', path({ q: suffix, size: 100 }));
    return status === 200 && body.items.find(item => item.id === product.id)?.price === product.price;
  }, limit, 50);
  return Math.round(performance.now() - began);
}

/** Chama o Elasticsearch de dentro do contêiner; a senha vai pela entrada do curl, fora da lista de processos. */
const elastic = (method, resource) => compose('exec', '-T', 'elasticsearch', 'sh', '-c',
  `printf 'user = "elastic:%s"' "$ELASTIC_PASSWORD" | curl -fsS -K - -X ${method} "http://localhost:9200/${resource}"`);

/** Índice por trás do alias `products`, ou null se não houver alias. */
function aliased() {
  try {
    const names = Object.keys(JSON.parse(elastic('GET', '_alias/products')));
    assert.equal(names.length, 1, `o alias products aponta para ${names.join(', ')}`);
    return names[0];
  } catch (error) {
    if (error.code === 'ERR_ASSERTION') throw error;
    return null;
  }
}

const DLT = ['catalog.product.v1', 'order.stock.v1', 'order.order.v1'].map(topic => `${topic}.search.dlt`);

/** Posição final de cada partição dos dead letter topics da busca. */
function deadLetters() {
  return DLT.flatMap(topic => compose('exec', '-T', 'kafka', '/opt/kafka/bin/kafka-get-offsets.sh',
    '--bootstrap-server', 'kafka:9092', '--topic', topic).trim().split(/\r?\n/)).sort();
}

const steps = {
  async relevance() {
    const category = state.categories[0].id;
    const failures = [];
    let firsts = 0;
    for (const { what, q, first, out } of QUERIES) {
      const { items, total } = await search({ q, category, size: 100 });
      const names = items.map(item => item.name);
      const present = out.filter(name => names.includes(name));
      if (names[0] === first) firsts++;
      else failures.push(`${what} "${q}": veio "${names[0] ?? 'nada'}" (total ${total}), esperado "${first}"`);
      if (present.length) failures.push(`${what} "${q}": não podia trazer ${present.join(', ')}`);
    }
    console.log(`primeiro lugar certo em ${firsts} de ${QUERIES.length} buscas`);
    const nothing = await search({ q: 'xwkqjhvzpt' });
    if (nothing.total !== 0 || nothing.items.length) failures.push(`termo inexistente: total ${nothing.total}`);
    assert.deepEqual(failures, [], failures.join('\n'));

    const all = active();
    const [a, b] = state.categories.map(c => c.id);
    const inB = all.filter(p => p.categories[0].id === b).length;
    const stocked = all.filter(p => p.stocked).length;
    const sameIds = (body, expected, what) => {
      assert.equal(body.total, expected.length, `${what}: total ${body.total}, esperado ${expected.length}`);
      assert.deepEqual(body.items.map(i => i.id).sort(), expected.map(p => p.id).sort(), what);
    };

    sameIds(await mine({ category: b }), all.filter(p => p.categories[0].id === b), 'filtro de categoria');
    sameIds(await mine({ minPrice: '100.00', maxPrice: '300.00' }),
      all.filter(p => Number(p.price) >= 100 && Number(p.price) <= 300), 'filtro de preço');
    sameIds(await mine({ inStock: true }), all.filter(p => p.stocked), 'filtro inStock');
    console.log('ok  filtros de categoria, preço e inStock');

    for (const [sort, direction] of [['price_asc', 1], ['price_desc', -1]]) {
      const prices = (await mine({ sort })).items.map(item => Number(item.price));
      assert.equal(prices.length, all.length, sort);
      assert.deepEqual(prices, [...prices].sort((x, y) => direction * (x - y)), `ordenação ${sort}`);
    }
    assert.deepEqual((await mine({ sort: 'newest' })).items.map(i => i.id), all.map(p => p.id).reverse(),
      'ordenação newest');
    console.log('ok  ordenações por preço e novidade');

    // Preços repetidos não existem no lote, mas relevance empata bastante: é onde a paginação costuma repetir.
    for (const sort of ['relevance', 'price_asc']) {
      const seen = [];
      for (let page = 1; page <= Math.ceil(all.length / 7); page++) {
        const body = await mine({ sort, page, size: 7 });
        assert.equal(body.total, all.length);
        seen.push(...body.items.map(item => item.id));
      }
      assert.equal(seen.length, all.length, `paginação ${sort}: quantidade`);
      assert.equal(new Set(seen).size, all.length, `paginação ${sort}: item repetido`);
    }
    console.log('ok  paginação sem repetir item');

    const counts = facets => Object.fromEntries(facets.categories.map(c => [c.id, c.count]));
    const { facets } = await mine();
    assert.deepEqual(counts(facets), { [a]: all.length - inB, [b]: inB }, 'facetas de categoria');
    assert.equal(facets.inStock, stocked, 'faceta inStock');
    const prices = all.map(p => Number(p.price));
    assert.equal(Number(facets.price.min), Math.min(...prices), 'faceta de preço mínimo');
    assert.equal(Number(facets.price.max), Math.max(...prices), 'faceta de preço máximo');
    assert.deepEqual(counts((await mine({ category: b })).facets), { [a]: all.length - inB, [b]: inB },
      'a contagem por categoria deveria ignorar o filtro de categoria');
    console.log('ok  facetas');

    const highlighted = async (q, name, field) => {
      const item = (await search({ q, category: a })).items.find(i => i.name === name);
      assert.ok(item, `"${q}" não trouxe ${name}`);
      return marked(item[field], item.highlights[field]);
    };
    for (const [q, name, field, term] of [
      ['mecanico', 'Teclado mecânico', 'name', 'mecanico'],
      ['refrigerante', 'Apoio de punho', 'description', 'refrigerante'],
      ['adaptador', hostile, 'name', 'adaptador'],
    ]) {
      const parts = await highlighted(q, name, field);
      assert.ok(parts.length > 0 && parts.every(part => part === term),
        `highlight de "${q}" em ${field}: ${JSON.stringify(parts)}`);
    }
    console.log('ok  highlights apontam para o termo');

    const suggest = async q => (await must(200, 'GET',
      `/api/v1/search/suggest?${new URLSearchParams({ q })}`)).items;
    for (const q of [`ergo${suffix.slice(0, 5)}`, `ÉRGO${suffix.slice(0, 5).toUpperCase()}`]) {
      assert.ok((await suggest(q)).some(item => item.id === named(ergo).id), `sugestão para "${q}"`);
    }
    const some = await suggest('tecl');
    assert.ok(some.length >= 1 && some.length <= 8, `sugestões para "tecl": ${some.length}`);
    assert.ok(some.every(item => normalize(item.name).includes('tecl')), JSON.stringify(some));
    console.log('ok  sugestões com prefixo e sem acento');

    const script = (await search({ q: 'adaptador', category: a })).items[0];
    assert.equal(script.name, hostile, 'o nome com <script> deveria voltar como foi gravado');
    console.log('ok  texto hostil volta como texto puro');
  },

  async freshness() {
    const product = named('Teclado mecânico');
    const times = [];
    for (let i = 0; i < 30; i++) {
      await reprice(product, `${400 + i}.00`);
      times.push(await untilPrice(product));
    }
    times.sort((x, y) => x - y);
    console.log(`30 mudanças de preço: na busca em p50 ${times[14]} ms, máximo ${times.at(-1)} ms`);

    const empty = active().find(p => !p.stocked);
    const inStock = async id => (await mine()).items.find(item => item.id === id)?.available;
    assert.equal(await inStock(empty.id), false, `${empty.name} deveria estar esgotado`);
    await stock(empty);
    console.log(`reposição: disponível na busca em ${await until('inStock=true', async () =>
      (await mine({ inStock: true })).items.some(item => item.id === empty.id))} s`);

    const gone = named('Ventilador de mesa');
    Object.assign(gone, await must(200, 'POST', `/api/v1/admin/products/${gone.id}/archive`, { token: await admin() }));
    gone.archived = true;
    console.log(`arquivado: sumiu da busca em ${await until('sumir', async () => {
      const body = await mine();
      return body.total === active().length && body.items.every(item => item.id !== gone.id);
    })} s`);

    const bestSelling = async () => (await mine({ sort: 'best_selling' })).items;
    const before = await bestSelling();
    const target = state.products.find(p => p.id === before.at(-1).id);
    await stock(target);
    await buyAndPay(target, 3);
    console.log(`"${target.name}" era o último em best_selling e passou a primeiro em ${await until(
      'o mais vendido subir', async () => (await bestSelling())[0].id === target.id)} s`);
  },

  async reindex() {
    const total = active().length;
    await until('busca em dia', async () => (await mine()).total === total);
    const previous = aliased();
    assert.ok(previous, 'deveria haver um índice antes de reindexar');
    const route = '/api/v1/admin/search/reindex';
    const token = await admin();
    let searches = 0;
    let stop = false;
    const failures = [];
    const reading = (async () => {
      while (!stop) {
        const { status, body } = await call('GET', path({ q: suffix, size: 100 }));
        searches++;
        if (status !== 200 || body.total < total) failures.push(`${status} total=${body?.total} ${body?.code ?? ''}`);
        await sleep(50);
      }
    })();
    const changed = new Set();
    let status;
    try {
      await sleep(500);
      await must(202, 'POST', route, { token });
      const second = await call('POST', route, { token });
      if (second.status === 409) {
        assert.equal(second.body.code, 'REINDEX_RUNNING');
        console.log('segundo POST durante a cópia: 409 REINDEX_RUNNING');
      } else {
        assert.equal(second.status, 202, JSON.stringify(second.body));
        console.log('segundo POST devolveu 202: a primeira reindexação já tinha terminado, o 409 não foi provado');
      }
      const targets = active().slice(0, 5);
      let i = 0;
      await until('reindexação terminar', async () => {
        const product = targets[i % targets.length];
        await reprice(product, `${500 + i++}.00`);
        changed.add(product);
        status = await must(200, 'GET', route, { token });
        assert.notEqual(status.status, 'FAILED', JSON.stringify(status));
        return status.status === 'DONE' && i >= 3;
      }, 90_000, 300);
      await sleep(1000);
    } finally {
      stop = true;
      await reading;
    }
    assert.deepEqual(failures, [], `buscas que falharam ou vieram incompletas: ${failures.slice(0, 5).join('; ')}`);
    const current = aliased();
    assert.notEqual(current, previous, 'o índice não mudou');
    assert.equal(status.index, current, 'o andamento deveria informar o índice novo');
    for (const product of changed) await untilPrice(product);
    console.log(`DONE: ${previous} > ${current}, ${status.copied} copiados, ${searches} buscas sem falha,`,
      `${changed.size} produtos alterados durante a cópia aparecem com o preço novo`);
  },

  async outage() {
    const product = named('Mouse sem fio');
    const targets = active().slice(0, 5);
    const before = deadLetters();
    assert.equal(before.length, DLT.length * 3, `dead letter topics da busca: ${before.join(', ')}`);
    await buyer();
    let began;
    compose('kill', 'elasticsearch');
    try {
      const unavailable = async route => {
        const { status, body, ms } = await call('GET', route);
        assert.equal(status, 503, `${route}: ${status} ${JSON.stringify(body)}`);
        assert.ok(['SEARCH_UNAVAILABLE', 'SERVICE_UNAVAILABLE'].includes(body?.code), JSON.stringify(body));
        assert.ok(ms < 6000, `o 503 demorou ${ms} ms`);
        return `${body.code} em ${ms} ms`;
      };
      console.log('busca:', await unavailable(path({ q: suffix })));
      console.log('sugestão:', await unavailable('/api/v1/search/suggest?q=tecl'));
      await must(200, 'GET', `/api/v1/products/${product.id}`);
      await must(200, 'GET', '/api/v1/products');
      await must(200, 'POST', '/api/v1/auth/login', { body: { email: env.ADMIN_EMAIL, password: env.ADMIN_PASSWORD } });
      await buyAndPay(product, 1);
      for (const [i, target] of targets.entries()) await reprice(target, `${600 + i}.00`);
      console.log('catálogo, login e compra seguiram; 5 preços mudados sem Elasticsearch');
      // Tempo para os consumidores receberem os eventos e, se fossem falhar, esgotarem as tentativas.
      await sleep(15_000);
      console.log('15 s depois:', await unavailable(path({ q: suffix })));
    } finally {
      began = performance.now();
      compose('start', 'elasticsearch');
    }
    for (const target of targets) await untilPrice(target, 180_000);
    console.log(`religado: a busca mostrou as mudanças ${seconds(began)} s depois`);
    await sleep(5000);
    assert.deepEqual(deadLetters(), before, 'a queda mandou mensagens para os dead letter topics');
    console.log('nenhuma mensagem nova em *.search.dlt');
  },

  async wiped() {
    const total = active().length;
    await until('busca em dia', async () => (await mine()).total === total);
    const names = elastic('GET', '_cat/indices/products-*?h=index').split(/\s+/).filter(Boolean);
    assert.ok(names.length && names.every(name => /^products-\d+$/.test(name)), `índices: ${names.join(', ')}`);
    const began = performance.now();
    // O Elasticsearch recusa curinga ao apagar, então vai pelo nome.
    elastic('DELETE', names.join(','));
    await until('o serviço recriar o índice', async () => {
      const { status, body } = await call('GET', path({ q: suffix, size: 100 }));
      return status === 200 && body.total === total
        && active().every(p => body.items.some(item => item.id === p.id && item.price === p.price));
    }, 180_000, 500);
    const took = seconds(began);
    const current = aliased();
    assert.match(current ?? '', /^products-\d+$/, 'o alias products não foi recriado');
    console.log(`apagados ${names.join(', ')}; recriado como ${current}, completo em ${took} s`);
  },
};

async function cleanup() {
  const fallback = (await must(200, 'GET', '/api/v1/categories')).items.find(c => !c.name.startsWith('Prova '));
  for (const { id } of state.products) {
    const token = await admin();
    if (fallback) {
      const { name, description, version, price } = await must(200, 'GET', `/api/v1/admin/products/${id}`, { token });
      await call('PUT', `/api/v1/admin/products/${id}`, { token,
        body: { name, description, version, price, categoryIds: [fallback.id] } });
    }
    await call('POST', `/api/v1/admin/products/${id}/archive`, { token });
  }
  // Sem os produtos, as categorias da prova podem ser apagadas.
  for (const { id } of state.categories) {
    await call('DELETE', `/api/v1/admin/categories/${id}`, { token: await admin() });
  }
}

const chosen = process.argv[2]?.split(',') ?? Object.keys(steps);
for (const name of chosen) assert.ok(Object.hasOwn(steps, name), `etapa desconhecida: ${name}`);
const started = performance.now();
try {
  await setup();
  for (const name of chosen) {
    console.log(`\n== ${name}`);
    const began = performance.now();
    await steps[name]();
    console.log(`ok  ${name} (${seconds(began)} s)`);
  }
} finally {
  await cleanup();
}
console.log(`\nTudo certo (${seconds(started)} s).`);
