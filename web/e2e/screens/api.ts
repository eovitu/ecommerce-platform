import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import type { Page } from '@playwright/test';

/** Responde no lugar da API com os mesmos dados de exemplo do catálogo, para olhar as telas sem subir a plataforma. */
const demo = new URL('../../../services/catalog/src/main/resources/', import.meta.url);
const read = <T>(name: string) => JSON.parse(readFileSync(new URL(`demo/${name}.json`, demo), 'utf8')) as T;
const id = (key: string) => createHash('md5').update(key).digest('hex').replace(/^(.{8})(.{4}).(.{3}).(.{3})(.{12})$/, '$1-$2-4$3-8$4-$5');
const NOW = '2026-12-23T15:00:00Z';
const daysAgo = (days: number) => new Date(Date.parse(NOW) - days * 86_400_000).toISOString();

interface Source { slug: string; name: string; price: string; description: string; categories: string[]; images: { url: string; alt: string }[] }
interface Said { product: string; rating: number; author: string; title: string; body: string; daysAgo: number; featured: boolean }

const reviews = read<Said[]>('reviews').map((said, index) => ({ ...said, id: id(`review:${index}`), createdAt: daysAgo(said.daysAgo) }));
const about = (slug: string) => {
  const said = reviews.filter(review => review.product === slug);
  return { said, rating: said.length ? { average: Math.round((said.reduce((sum, review) => sum + review.rating, 0) / said.length) * 10) / 10, count: said.length } : null };
};
export const products = read<Source[]>('products').map(({ slug, categories, ...product }) => ({
  ...product, slug, id: id(slug), status: 'ACTIVE', version: 1, available: slug !== 'luminaria-de-mesa',
  categories: categories.map(name => ({ id: id(name), name })), rating: about(slug).rating, createdAt: NOW, updatedAt: NOW,
}));
const items = products.map(({ images, ...product }) => ({ ...product, image: images[0] }));
const user = { id: id('user'), name: 'Ana Ribeiro', email: 'ana@exemplo.local', roles: ['USER', 'ADMIN'] };
export const order = {
  id: id('order'), status: 'AGUARDANDO_PAGAMENTO', total: products[0]!.price, createdAt: NOW, serverTime: NOW, expiresAt: '2026-12-23T15:15:00Z',
  items: [{ productId: products[0]!.id, name: products[0]!.name, unitPrice: products[0]!.price, quantity: 1, imageUrl: products[0]!.images[0]!.url }],
  payment: { status: 'x', lastAttempt: null }, customer: { id: user.id, name: user.name },
};
const orders = ['PAGO', 'CANCELADO', 'ENTREGUE', 'RECONCILIACAO_PENDENTE'].map((status, index) => ({ ...order, id: id(`order:${index}`), status }));
const stock = products.map((product, index) => ({ productId: product.id, name: product.name, imageUrl: product.images[0]!.url, price: product.price, totalQuantity: index * 3, reservedQuantity: index % 2, availableQuantity: index * 3 - (index % 2) }));
const daily = Array.from({ length: 30 }, (_, index) => ({ date: daysAgo(29 - index).slice(0, 10), revenue: `${(index % 7) * 420}.00`, orders: index % 7 }));
const services = ['identity', 'catalog', 'order', 'search'];

const ANSWERS: [RegExp, (match: RegExpMatchArray) => unknown][] = [
  [/^\/categories$/, () => ({ items: products.flatMap(product => product.categories).filter((one, index, all) => all.findIndex(other => other.id === one.id) === index) })],
  [/^\/reviews\/featured$/, () => ({ items: reviews.filter(review => review.featured).slice(0, 6).map(review => {
    const product = products.find(one => one.slug === review.product)!;
    return { ...review, product: { id: product.id, name: product.name, image: product.images[0] } };
  }) })],
  [/^\/products\/([^/]+)\/reviews$/, match => {
    const { said, rating } = about(products.find(product => product.id === match[1])!.slug);
    return { average: null, count: 0, ...rating, items: said, nextCursor: null, distribution: [5, 4, 3, 2, 1].map(stars => ({ rating: stars, count: said.filter(review => review.rating === stars).length })) };
  }],
  [/^\/(?:admin\/)?products\/([^/]+)$/, match => products.find(product => product.id === match[1])],
  [/^\/(?:admin\/)?products$/, () => ({ items: products, nextCursor: null })],
  [/^\/stock$/, () => ({ items: products.map(product => ({ productId: product.id, status: product.available ? 'IN_STOCK' : 'OUT_OF_STOCK' })) })],
  [/^\/search$/, () => ({ items, page: 1, size: 24, total: items.length, facets: { categories: products[0]!.categories.map(category => ({ ...category, count: 5 })), inStock: 14, price: { min: '89.90', max: '2190.00' } } })],
  [/^\/search\/suggest$/, () => ({ items: products.slice(0, 5).map(({ id: product, name }) => ({ id: product, name })) })],
  [/^\/auth\/refresh$/, () => ({ accessToken: 'x', expiresIn: 900, user })],
  [/^\/users\/me$/, () => ({ ...user, phone: '11999990000' })],
  [/^\/(?:admin\/)?orders$/, () => ({ items: orders, nextCursor: null })],
  [/^\/(?:admin\/)?orders\/([^/]+)$/, match => orders.find(one => one.id === match[1]) ?? order],
  [/^\/admin\/stock$/, () => ({ items: stock, nextCursor: null })],
  [/replenishments$/, () => ({ items: [], nextCursor: null })],
  [/^\/admin\/users$/, () => ({ items: [{ ...user, createdAt: NOW }], nextCursor: null })],
  [/^\/admin\/sales$/, () => ({
    from: daily[0]!.date, to: daily[29]!.date, revenue: '35280.00', orders: 84, averageTicket: '420.00', previous: { revenue: '30000.00', orders: 80, averageTicket: '375.00' }, daily,
    topProducts: stock.slice(0, 5).map(one => ({ productId: one.productId, name: one.name, imageUrl: one.imageUrl, quantity: 4, revenue: '1200.00' })), byStatus: [{ status: 'PAGO', orders: 80 }, { status: 'CANCELADO', orders: 4 }],
  })],
  [/^\/status$/, () => ({ services: services.map(name => ({ name, status: name === 'search' ? 'DOWN' : 'UP', checkedAt: NOW })) })],
  [/^\/admin\/status$/, () => ({
    checkedAt: NOW, services: services.map(name => ({ name, state: name === 'search' ? 'DOWN' : name === 'order' ? 'SLOW' : 'UP', latencyMs: { p50: 9, p95: 40 }, errorRate: 0, requestsPerMinute: 12, lastCheckedAt: NOW, lastChangeAt: NOW, dependencies: [{ name: 'db', state: 'UP' }] })),
    consumers: [{ group: 'search', topic: 'order.stock.v1', lag: 12 }], history: Array.from({ length: 60 }, (_, index) => ({ at: new Date(Date.parse(NOW) - (59 - index) * 60_000).toISOString(), states: Object.fromEntries(services.map(name => [name, 'UP'])) })),
  })],
];

export async function fakeApi(page: Page) {
  await page.route('http://localhost:8080/**', route => {
    const path = new URL(route.request().url()).pathname.replace('/api/v1', '');
    if (path.startsWith('/media/')) return route.fulfill({ path: new URL(`.${path}`, demo).pathname.replace(/^\/(?=[A-Z]:)/, ''), contentType: 'image/webp' });
    const headers = { 'Access-Control-Allow-Origin': 'http://localhost:3000', 'Access-Control-Allow-Credentials': 'true', 'Access-Control-Allow-Headers': 'authorization,content-type,idempotency-key', 'Access-Control-Allow-Methods': 'GET,POST,PUT,DELETE' };
    if (route.request().method() === 'OPTIONS') return route.fulfill({ status: 204, headers });
    for (const [pattern, answer] of ANSWERS) {
      const match = path.match(pattern);
      const json = match && answer(match);
      if (json) return route.fulfill({ json, headers });
    }
    return route.fulfill({ status: 404, json: { code: 'NOT_FOUND', detail: path }, headers });
  });
}
