import type { OrderStatus } from './types';

const money = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });
const day = new Intl.DateTimeFormat('pt-BR', { day: 'numeric', month: 'long', year: 'numeric' });
const moment = new Intl.DateTimeFormat('pt-BR', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' });

export const formatMoney = (value: string | number) => money.format(Number(value));
export const formatDay = (iso: string) => day.format(new Date(iso));
export const formatMoment = (iso: string) => moment.format(new Date(iso));

/** Centavos inteiros: somar preços em ponto flutuante erra no terceiro item. */
export const toCents = (price: string) => {
  const [whole = '0', cents = ''] = price.split('.');
  return Number(whole) * 100 + Number(cents.padEnd(2, '0').slice(0, 2));
};
export const formatCents = (cents: number) => money.format(cents / 100);
export const plural = (count: number, one: string, many: string) => `${count.toLocaleString('pt-BR')} ${count === 1 ? one : many}`;

export const ORDER_STATUS: Record<OrderStatus, string> = {
  AGUARDANDO_PAGAMENTO: 'Aguardando pagamento',
  PAGO: 'Pago',
  ENVIADO: 'Enviado',
  ENTREGUE: 'Entregue',
  CANCELADO: 'Cancelado',
  RECONCILIACAO_PENDENTE: 'Em análise',
  REEMBOLSADO: 'Reembolsado',
};
export const shortId = (id: string) => id.slice(0, 8);
