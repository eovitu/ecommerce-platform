import { get, query } from '@/lib/api';
import type { Order, OrderStatus, Page, StockLevel } from '@/lib/types';
import type { ServiceState } from '@/store/public-health';

export interface Totals { revenue: string; orders: number; averageTicket: string }
export interface SalesReport extends Totals {
  from: string;
  to: string;
  previous: Totals;
  daily: { date: string; revenue: string; orders: number }[];
  topProducts: { productId: string; name: string; imageUrl?: string | null; quantity: number; revenue: string }[];
  byStatus: { status: OrderStatus; count: number }[];
}
export interface AdminOrder extends Order { customer: { id: string; name: string | null } }
export interface StockRow {
  productId: string;
  name?: string | null;
  imageUrl?: string | null;
  price?: string | null;
  totalQuantity: number;
  reservedQuantity: number;
  availableQuantity: number;
}
export interface ServiceReport {
  name: string;
  state: ServiceState;
  latencyMs: { p50: number | null; p95: number | null };
  errorRate: number;
  requestsPerMinute: number;
  lastCheckedAt: string | null;
  lastChangeAt: string | null;
  dependencies: { name: string; state: ServiceState }[];
}
export interface PlatformReport {
  checkedAt: string | null;
  services: ServiceReport[];
  consumers: { group: string; topic: string; lag: number | null }[];
  history: { at: string; states: Record<string, ServiceState> }[];
}

const pad = (value: number) => String(value).padStart(2, '0');
/** Dia no fuso de quem usa o painel; toISOString trocaria o dia depois das 21h. */
export const localDay = (daysAgo = 0) => {
  const date = new Date();
  date.setDate(date.getDate() - daysAgo);
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
};

export const salesQuery = (days: number) => ({
  queryKey: ['admin', 'sales', days, localDay()],
  queryFn: ({ signal }: { signal: AbortSignal }) =>
    get<SalesReport>(`/admin/sales${query({ from: localDay(days - 1), to: localDay() })}`, { auth: true, signal }),
});
export const platformQuery = {
  queryKey: ['admin', 'status'],
  queryFn: ({ signal }: { signal: AbortSignal }) => get<PlatformReport>('/admin/status', { auth: true, signal, timeoutMs: 6000 }),
  refetchInterval: 5000,
  staleTime: 0,
  retry: false,
};
export const stockListQuery = (filters: { q?: string; level?: StockLevel | ''; limit?: number }) => ({
  queryKey: ['admin', 'stock', filters],
  queryFn: ({ pageParam, signal }: { pageParam?: string; signal: AbortSignal }) =>
    get<Page<StockRow>>(`/admin/stock${query({ limit: 50, ...filters, cursor: pageParam })}`, { auth: true, signal }),
});
