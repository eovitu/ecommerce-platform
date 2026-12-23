import { keepPreviousData, queryOptions, useQuery } from '@tanstack/react-query';
import { ApiError, get, query } from './api';
import type { Category, FeaturedReview, Order, Page, Product, ProductReviews, SearchResult, SearchSort, StockLevel } from './types';

export interface Filters {
  q?: string; category?: string; minPrice?: string; maxPrice?: string; inStock?: boolean; sort?: SearchSort; page?: number;
}
export const PAGE_SIZE = 24;

export const categoriesQuery = queryOptions({
  queryKey: ['categories'],
  queryFn: ({ signal }) => get<Page<Category>>('/categories', { signal }).then(page => page.items),
  staleTime: 5 * 60_000,
});
export const productsQuery = (category?: string) => queryOptions({
  queryKey: ['products', { category }],
  queryFn: ({ signal }) => get<Page<Product>>(`/products${query({ category, limit: PAGE_SIZE })}`, { signal }),
});
export const productQuery = (id: string) => queryOptions({
  queryKey: ['product', id],
  queryFn: ({ signal }) => get<Product>(`/products/${id}`, { signal }),
});
export const productsByIdQuery = (ids: string[]) => queryOptions({
  queryKey: ['products', 'ids', [...ids].sort()],
  queryFn: ({ signal }) => get<Page<Product>>(`/products${query({ ids: ids.join(',') })}`, { signal }).then(page => page.items),
  enabled: ids.length > 0,
  staleTime: 0,
});
export const stockQuery = (id: string) => queryOptions({
  queryKey: ['stock', id],
  queryFn: ({ signal }) => get<{ items: { productId: string; status: StockLevel }[] }>(`/stock${query({ productIds: id })}`, { signal })
    .then(list => list.items[0]?.status ?? 'OUT_OF_STOCK'),
  staleTime: 10_000,
});
export const reviewsQuery = (id: string) => queryOptions({
  queryKey: ['reviews', id],
  queryFn: ({ signal }) => get<ProductReviews>(`/products/${id}/reviews`, { signal }),
});
export const featuredReviewsQuery = queryOptions({
  queryKey: ['reviews', 'featured'],
  queryFn: ({ signal }) => get<Page<FeaturedReview>>('/reviews/featured?limit=6', { signal }).then(page => page.items),
  staleTime: 5 * 60_000,
});
export const searchQuery = (filters: Filters) => queryOptions({
  queryKey: ['search', filters],
  queryFn: ({ signal }) => get<SearchResult>(`/search${query({ ...filters, size: PAGE_SIZE })}`, { signal }),
  placeholderData: keepPreviousData,
  // Com a busca fora do ar, a tela troca logo para as categorias em vez de insistir.
  retry: (count, error) => count < 1 && !(error instanceof ApiError && error.isOutage),
});
export const orderQuery = (id: string) => queryOptions({
  queryKey: ['me', 'order', id],
  queryFn: ({ signal }) => get<Order>(`/orders/${id}`, { signal, auth: true }),
});

export const useCategories = () => useQuery(categoriesQuery);
