import data from 'virtual:demo-data';
import type { Order, PaymentScenario, Product, Rating, Review, SearchItem, SearchResult, Session, StockLevel } from '@/lib/types';
import { score } from './search';

const NAMES: Record<string, string> = { perifericos: 'Periféricos', audio: 'Áudio', mesa: 'Mesa', cabos: 'Cabos e energia' };
const STOCK: Record<string, number> = { 'teclado-edicao-limitada': 1, 'luminaria-de-mesa': 0 };
const RESERVATION = 15 * 60_000;
const DAY = 86_400_000;
const opened = Date.now();

const categories = data.categories.map(({ id, slug }) => ({ id, slug, name: NAMES[slug] ?? slug }));
const slugOf = new Map(data.products.map(product => [product.id, product.slug]));
const reviews = data.reviews.map((review, index) => ({
  slug: review.product, featured: !!review.featured, id: `avaliacao-${index}`, rating: review.rating, author: review.author,
  title: review.title, body: review.body, createdAt: new Date(opened - review.daysAgo * DAY).toISOString(),
}));
const visible = ({ id, rating, author, title, body, createdAt }: Review): Review => ({ id, rating, author, title, body, createdAt });

function ratingOf(slug: string): Rating | null {
  const own = reviews.filter(review => review.slug === slug);
  return own.length ? { average: Math.round((own.reduce((sum, review) => sum + review.rating, 0) / own.length) * 10) / 10, count: own.length } : null;
}

interface Attempt { id: string; scenario: PaymentScenario; at: number }
interface Purchase { id: string; at: number; total: string; items: Order['items']; attempt?: Attempt }
const KEY = 'tatil.demo.pedidos';

/** Só pedidos de exemplo, e só até fechar a aba. */
function load(): Purchase[] {
  try {
    const saved: unknown = JSON.parse(sessionStorage.getItem(KEY) ?? '[]');
    return Array.isArray(saved) ? (saved as Purchase[]) : [];
  } catch {
    return [];
  }
}
let purchases = load();
function save(next: Purchase[]) {
  purchases = next;
  try {
    sessionStorage.setItem(KEY, JSON.stringify(next));
  } catch {
    // Armazenamento bloqueado: os pedidos valem até recarregar.
  }
}

/** O estado sai do relógio, então um F5 no meio do pagamento continua de onde estava. */
function orderOf(purchase: Purchase): Order {
  const now = Date.now();
  const expiresAt = purchase.at + RESERVATION;
  const { attempt } = purchase;
  const answered = attempt && attempt.scenario !== 'ATRASAR' && now - attempt.at > 900;
  const late = attempt?.scenario === 'ATRASAR' && now > expiresAt + 5000;
  const paid = answered && attempt.scenario === 'APROVAR';
  return {
    id: purchase.id, total: purchase.total, items: purchase.items,
    status: paid ? 'PAGO' : late ? 'RECONCILIACAO_PENDENTE' : now > expiresAt ? 'CANCELADO' : 'AGUARDANDO_PAGAMENTO',
    createdAt: new Date(purchase.at).toISOString(), expiresAt: new Date(expiresAt).toISOString(), serverTime: new Date(now).toISOString(),
    payment: attempt ? {
      status: paid ? 'APROVADO' : 'PENDENTE',
      lastAttempt: {
        id: attempt.id, scenario: attempt.scenario, createdAt: new Date(attempt.at).toISOString(),
        status: answered ? (paid ? 'APROVADA' : 'RECUSADA') : late ? 'APROVADA' : 'PENDENTE',
      },
    } : null,
  };
}

function left(id: string) {
  const held = purchases.map(orderOf).filter(order => order.status === 'AGUARDANDO_PAGAMENTO' || order.status === 'PAGO')
    .flatMap(order => order.items).filter(item => item.productId === id).reduce((sum, item) => sum + item.quantity, 0);
  return Math.max(0, (STOCK[slugOf.get(id) ?? ''] ?? 100) - held);
}

const products = (): Product[] => data.products.map((product, index) => {
  const at = new Date(opened - index * DAY).toISOString();
  return {
    id: product.id, name: product.name, description: product.description, price: product.price, status: 'ACTIVE', version: 0,
    available: left(product.id) > 0,
    categories: categories.filter(category => product.categories.includes(category.slug)).map(({ id, name }) => ({ id, name })),
    images: product.images.map(image => ({ ...image, url: image.url.replace('/api/v1/media/', '/media/') })),
    rating: ratingOf(product.slug), createdAt: at, updatedAt: at,
  };
});

function ranked(text: string) {
  return products()
    .map(product => ({ product, points: score(text, product.name, `${product.description} ${product.categories.map(category => category.name).join(' ')}`) }))
    .filter(({ points }) => points > 0)
    .sort((a, b) => b.points - a.points)
    .map(({ product }) => product);
}

function search(params: URLSearchParams): SearchResult {
  const q = params.get('q')?.trim();
  const min = Number(params.get('minPrice') ?? 0);
  const max = Number(params.get('maxPrice') ?? Infinity);
  const category = params.get('category');
  const base = (q ? ranked(q) : products())
    .filter(product => Number(product.price) >= min && Number(product.price) <= max && (!params.has('inStock') || product.available));
  const found = category ? base.filter(product => product.categories.some(own => own.id === category)) : base;
  const prices = found.map(product => Number(product.price));
  const sort = params.get('sort');
  if (sort === 'price_asc') found.sort((a, b) => Number(a.price) - Number(b.price));
  if (sort === 'price_desc') found.sort((a, b) => Number(b.price) - Number(a.price));
  if (sort === 'newest') found.sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  const page = Number(params.get('page') ?? 1);
  const size = Number(params.get('size') ?? 24);
  const item = ({ id, name, description, price, categories: own, images, available, rating }: Product): SearchItem =>
    ({ id, name, description, price, categories: own, image: images[0], available, rating });
  return {
    items: found.slice((page - 1) * size, page * size).map(item), page, size, total: found.length,
    facets: {
      categories: categories.map(({ id, name }) => ({ id, name, count: base.filter(product => product.categories.some(own => own.id === id)).length })).filter(facet => facet.count > 0),
      inStock: found.filter(product => product.available).length,
      price: prices.length ? { min: Math.min(...prices).toFixed(2), max: Math.max(...prices).toFixed(2) } : undefined,
    },
  };
}

const USER = { id: 'cliente-de-exemplo', name: 'Marina Exemplo', email: 'marina@exemplo.test', roles: ['USER' as const] };
const session = (): Session => ({ accessToken: 'demonstracao', expiresIn: 86_400, user: USER });
let profile = { id: USER.id, name: USER.name, email: USER.email, phone: null as string | null };

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const refuse = (status: number, code: string, detail: string) => json({ code, detail }, status);

interface Wanted { productId: string; quantity: number }

function reserve(items: Wanted[]) {
  const all = products();
  const chosen = items.map(({ productId, quantity }) => ({ product: all.find(product => product.id === productId), quantity }));
  if (chosen.some(({ product, quantity }) => !product || left(product.id) < quantity)) {
    return refuse(409, 'OUT_OF_STOCK', 'Não há unidades suficientes de um dos itens.');
  }
  const lines = chosen.map(({ product, quantity }) => ({ productId: product!.id, name: product!.name, unitPrice: product!.price, quantity, imageUrl: product!.images[0]?.url }));
  const cents = lines.reduce((sum, line) => sum + Math.round(Number(line.unitPrice) * 100) * line.quantity, 0);
  const purchase: Purchase = { id: crypto.randomUUID(), at: Date.now(), total: (cents / 100).toFixed(2), items: lines };
  save([purchase, ...purchases]);
  return json(orderOf(purchase), 201);
}

function answer(method: string, path: string, params: URLSearchParams, body: Record<string, unknown>): Response {
  const [first = '', second = '', third = ''] = path.slice(1).split('/');
  switch (first) {
    case 'categories': return json({ items: categories.map(({ id, name }) => ({ id, name })) });
    case 'products': {
      if (!second) {
        const ids = params.get('ids')?.split(',');
        const category = params.get('category');
        return json({ items: products().filter(product => (!ids || ids.includes(product.id)) && (!category || product.categories.some(own => own.id === category))), nextCursor: null });
      }
      const product = products().find(item => item.id === second);
      if (!product) return refuse(404, 'PRODUCT_NOT_FOUND', 'Produto não encontrado.');
      if (third !== 'reviews') return json(product);
      const own = reviews.filter(review => review.slug === slugOf.get(second)).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
      return json({
        ...(product.rating ?? { average: null, count: 0 }),
        distribution: [5, 4, 3, 2, 1].map(rating => ({ rating, count: own.filter(review => review.rating === rating).length })),
        items: own.map(visible), nextCursor: null,
      });
    }
    case 'reviews': {
      const all = products();
      return json({
        items: reviews.filter(review => review.featured).slice(0, Number(params.get('limit') ?? 6)).map(review => {
          const product = all.find(item => slugOf.get(item.id) === review.slug)!;
          return { ...visible(review), product: { id: product.id, name: product.name, image: product.images[0] } };
        }),
      });
    }
    case 'stock': return json({
      items: (params.get('productIds') ?? '').split(',').map(productId => {
        const units = left(productId);
        const status: StockLevel = units === 0 ? 'OUT_OF_STOCK' : units <= 5 ? 'LOW_STOCK' : 'IN_STOCK';
        return { productId, status };
      }),
    });
    case 'search': return json(second === 'suggest' ? { items: ranked(params.get('q') ?? '').slice(0, 8).map(({ id, name }) => ({ id, name })) } : search(params));
    case 'auth': return second === 'logout' ? new Response(null, { status: 204 }) : json(session());
    case 'users':
      // O que for digitado fica só na memória desta aba.
      if (method === 'PUT') profile = { ...profile, name: String(body.name ?? profile.name), phone: (body.phone as string | null) ?? null };
      return json(profile);
    case 'orders': {
      if (!second) return method === 'POST' ? reserve(body.items as Wanted[]) : json({ items: purchases.map(orderOf), nextCursor: null });
      const purchase = purchases.find(item => item.id === second);
      if (!purchase) return refuse(404, 'ORDER_NOT_FOUND', 'Pedido não encontrado.');
      if (third !== 'payments') return json(orderOf(purchase));
      if (orderOf(purchase).status !== 'AGUARDANDO_PAGAMENTO') return refuse(409, 'ORDER_NOT_PAYABLE', 'Este pedido não aceita mais pagamento.');
      const paying = { ...purchase, attempt: { id: crypto.randomUUID(), scenario: body.scenario as PaymentScenario, at: Date.now() } };
      save(purchases.map(item => (item.id === second ? paying : item)));
      return json(orderOf(paying), 202);
    }
    default: return refuse(404, 'NOT_FOUND', 'Isto não existe na demonstração.');
  }
}

/** Responde no lugar da API. Nada sai do navegador. */
export const transport: typeof fetch = async (input, init) => {
  const url = new URL(String(input), location.origin);
  const body = typeof init?.body === 'string' ? (JSON.parse(init.body) as Record<string, unknown>) : {};
  return answer(init?.method ?? 'GET', url.pathname.replace('/api/v1', ''), url.searchParams, body);
};
