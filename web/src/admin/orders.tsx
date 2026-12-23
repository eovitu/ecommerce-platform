import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { ApiError, get, post, query } from '@/lib/api';
import { formatMoment, formatMoney, ORDER_STATUS, plural, shortId } from '@/lib/format';
import type { OrderStatus, Page } from '@/lib/types';
import { OrderItems, StatusText } from '@/store/order-parts';
import { Panel } from '@/ui/panel';
import { Empty, Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import type { AdminOrder } from './data';
import { Heading, More, Plate, RowsSkeleton, SearchBox } from './parts';

interface Filters { status?: string; q?: string; limit?: number }
export const ordersQuery = (filters: Filters) => ({
  queryKey: ['admin', 'orders', 'list', filters],
  queryFn: ({ signal }: { signal: AbortSignal }) => get<Page<AdminOrder>>(`/admin/orders${query({ ...filters })}`, { auth: true, signal }),
});

type Action = 'ship' | 'deliver' | 'refund';
const NEXT: Partial<Record<OrderStatus, { action: Action; label: string; done: string }>> = {
  PAGO: { action: 'ship', label: 'Marcar como enviado', done: 'Pedido marcado como enviado.' },
  ENVIADO: { action: 'deliver', label: 'Marcar como entregue', done: 'Pedido marcado como entregue.' },
  RECONCILIACAO_PENDENTE: { action: 'refund', label: 'Devolver o valor', done: 'Valor devolvido.' },
};

export function AdminOrders() {
  useTitle('Pedidos');
  const [params, setParams] = useSearchParams();
  const status = params.get('situacao') ?? '';
  const q = params.get('q') ?? '';
  const chosen = params.get('pedido');
  const set = (key: string, value: string) => setParams(current => {
    const next = new URLSearchParams(current);
    if (value) next.set(key, value);
    else next.delete(key);
    return next;
  }, { replace: true, preventScrollReset: true });
  const orders = useInfiniteQuery({
    queryKey: ['admin', 'orders', 'pages', { status, q }],
    queryFn: ({ pageParam, signal }) => get<Page<AdminOrder>>(`/admin/orders${query({ status, q, limit: 20, cursor: pageParam })}`, { auth: true, signal }),
    initialPageParam: '',
    getNextPageParam: page => page.nextCursor ?? undefined,
  });
  const items = orders.data?.pages.flatMap(page => page.items) ?? [];
  return (
    <>
      <Heading title="Pedidos">
        <SearchBox label="Cliente ou número do pedido" value={q} onChange={value => set('q', value)} />
        <select aria-label="Situação" className="campo campo-solto w-auto" value={status} onChange={event => set('situacao', event.target.value)}>
          <option value="">Todas as situações</option>
          {Object.entries(ORDER_STATUS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </Heading>
      {orders.isPending ? <RowsSkeleton /> : orders.isError && !items.length ? <Failure error={orders.error} retry={() => void orders.refetch()} title="Os pedidos não abriram" />
        : items.length === 0 ? <Empty title="Nenhum pedido aqui">{status || q ? 'Troque a situação ou a busca.' : 'Os pedidos aparecem assim que alguém comprar.'}</Empty> : (
          <>
            <Plate><div role="table" aria-label="Pedidos">
              <div role="row" className="hidden border-b border-risca pb-3 text-sm text-grafite lg:grid lg:grid-cols-[1.3fr_1.6fr_10rem_12rem_7rem] lg:gap-4">
                <span role="columnheader">Cliente</span><span role="columnheader">Itens</span><span role="columnheader">Feito em</span><span role="columnheader">Situação</span><span role="columnheader" className="text-right">Total</span>
              </div>
              {items.map(order => (
                <div key={order.id} role="row" className="relative grid grid-cols-[1fr_auto] gap-x-4 items-center gap-y-1 border-b border-risca py-3.5 transition-[translate] duration-300 ease-saida hover:translate-x-1.5 lg:grid-cols-[1.3fr_1.6fr_10rem_12rem_7rem]">
                  <span role="cell" className="min-w-0">
                    <button type="button" className="block max-w-full truncate text-left font-medium after:absolute after:inset-0" onClick={() => set('pedido', order.id)}>{order.customer.name ?? 'Cliente sem nome'}</button>
                  </span>
                  <span role="cell" className="truncate text-grafite max-lg:col-start-1">{order.items[0]?.name}{order.items.length > 1 && ` e mais ${order.items.length - 1}`}</span>
                  <span role="cell" className="numero text-grafite max-lg:col-start-1 max-lg:text-sm">{formatMoment(order.createdAt)}</span>
                  <span role="cell" className="max-lg:col-start-1"><StatusText status={order.status} /></span>
                  <span role="cell" className="numero text-right max-lg:col-start-2 max-lg:row-start-1">{formatMoney(order.total)}</span>
                </div>
              ))}
            </div></Plate>
            <More query={orders} />
          </>
        )}
      <Panel open={!!chosen} onClose={() => set('pedido', '')} kind="gaveta" label="Detalhes do pedido">
        {chosen && <Details key={chosen} id={chosen} close={() => set('pedido', '')} />}
      </Panel>
    </>
  );
}

function Details({ id, close }: { id: string; close(): void }) {
  const client = useQueryClient();
  const [confirming, setConfirming] = useState(false);
  const order = useQuery({ queryKey: ['admin', 'orders', 'one', id], queryFn: ({ signal }) => get<AdminOrder>(`/admin/orders/${id}`, { auth: true, signal }) });
  const next = order.data && NEXT[order.data.status];
  const act = useMutation({
    mutationFn: (action: Action) => post<AdminOrder>(`/admin/orders/${id}/${action}`, undefined, { auth: true }),
    onSettled: () => {
      setConfirming(false);
      return client.invalidateQueries({ queryKey: ['admin'] });
    },
  });
  return (
    <div className="flex flex-1 flex-col px-5">
      <div className="flex h-16 items-center justify-between">
        <h2 className="titulo text-[1.75rem]">Pedido</h2>
        <button type="button" className="rotulo -mr-2 min-h-11 px-2" onClick={close}>Fechar</button>
      </div>
      {order.isPending ? <RowsSkeleton rows={4} /> : !order.data ? <Failure error={order.error} retry={() => void order.refetch()} title="O pedido não abriu" /> : (
        <>
          <dl className="grid grid-cols-[7rem_1fr] gap-y-2 border-t border-risca py-5">
            <dt className="text-grafite">Situação</dt><dd><StatusText status={order.data.status} /></dd>
            <dt className="text-grafite">Cliente</dt><dd>{order.data.customer.name ?? 'Sem nome'}</dd>
            <dt className="text-grafite">Feito em</dt><dd className="numero">{formatMoment(order.data.createdAt)}</dd>
            <dt className="text-grafite">Número</dt><dd className="numero break-all select-all" title={order.data.id}>{shortId(order.data.id)}</dd>
          </dl>
          <div className="flex-1"><OrderItems order={order.data} /></div>
          <div className="sticky bottom-0 grid gap-3 border-t border-risca bg-papel py-5" aria-live="polite">
            {act.isSuccess && <p>{NEXT_DONE[act.variables]}</p>}
            {act.error && <p className="text-esc">{act.error instanceof ApiError ? act.error.message : 'Não deu certo. Tente de novo.'}</p>}
            {next && !confirming && <button type="button" className="tecla" disabled={act.isPending} onClick={() => (next.action === 'refund' ? setConfirming(true) : act.mutate(next.action))}>{next.label}</button>}
            {next && confirming && (
              <>
                <p>Devolver {formatMoney(order.data.total)} de {plural(order.data.items.length, 'item', 'itens')}? Isso não pode ser desfeito.</p>
                <div className="flex gap-3">
                  <button type="button" className="tecla flex-1" disabled={act.isPending} onClick={() => act.mutate(next.action)}>Devolver</button>
                  <button type="button" className="tecla tecla-clara" onClick={() => setConfirming(false)}>Cancelar</button>
                </div>
              </>
            )}
            {!next && !act.isSuccess && <p className="text-grafite">{order.data.status === 'AGUARDANDO_PAGAMENTO' ? 'Esperando o cliente pagar.' : 'Este pedido já terminou.'}</p>}
          </div>
        </>
      )}
    </div>
  );
}
const NEXT_DONE = Object.fromEntries(Object.values(NEXT).map(step => [step.action, step.done])) as Record<Action, string>;
