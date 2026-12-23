/** Dinheiro chega como texto decimal ("349.90"). Datas chegam em ISO 8601, UTC. */
export interface Page<T> { items: T[]; nextCursor?: string | null }
export interface Category { id: string; name: string }
export interface ProductImage { url: string; alt: string }
export interface Rating { average: number; count: number }
export interface Product {
  id: string;
  name: string;
  description: string;
  price: string;
  status: 'ACTIVE' | 'ARCHIVED';
  version: number;
  available: boolean;
  categories: Category[];
  images: ProductImage[];
  rating?: Rating | null;
  createdAt: string;
  updatedAt: string;
}
export interface Review { id: string; rating: number; author: string; title: string; body: string; createdAt: string }
export interface ProductReviews {
  average: number | null;
  count: number;
  distribution: { rating: number; count: number }[];
  items: Review[];
  nextCursor?: string | null;
}
export interface FeaturedReview extends Review { product: { id: string; name: string; image?: ProductImage } }
export type StockLevel = 'IN_STOCK' | 'LOW_STOCK' | 'OUT_OF_STOCK';

export type SearchSort = 'relevance' | 'price_asc' | 'price_desc' | 'newest' | 'best_selling';
export interface SearchItem {
  id: string;
  name: string;
  description: string;
  price: string;
  categories: Category[];
  image?: ProductImage;
  available: boolean;
  rating?: Rating | null;
  highlights?: { name: [number, number][]; description: [number, number][] };
}
export interface SearchResult {
  items: SearchItem[];
  page: number;
  size: number;
  total: number;
  facets: { categories: (Category & { count: number })[]; inStock: number; price?: { min: string; max: string } };
}

export type Role = 'USER' | 'ADMIN';
export interface SignedInUser { id: string; name: string; email: string; roles: Role[] }
export interface Session { accessToken: string; expiresIn: number; user: SignedInUser }
export interface Profile { id: string; name: string; email: string; phone?: string | null }

export type OrderStatus =
  | 'AGUARDANDO_PAGAMENTO' | 'PAGO' | 'ENVIADO' | 'ENTREGUE' | 'CANCELADO' | 'RECONCILIACAO_PENDENTE' | 'REEMBOLSADO';
export type PaymentScenario = 'APROVAR' | 'RECUSAR' | 'ATRASAR';
export interface OrderItem { productId: string; name: string; unitPrice: string; quantity: number; imageUrl?: string | null }
export interface Order {
  id: string;
  status: OrderStatus;
  total: string;
  createdAt: string;
  expiresAt: string;
  serverTime: string;
  items: OrderItem[];
  payment?: {
    status: string;
    lastAttempt?: {
      id: string;
      scenario: PaymentScenario;
      status: 'PENDENTE' | 'APROVADA' | 'RECUSADA';
      createdAt: string;
      processedAt?: string | null;
    } | null;
  } | null;
}
