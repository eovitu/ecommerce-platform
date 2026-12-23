import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router';
import { toneOf } from '@/lib/tone';
import { ApiError, get, query } from '@/lib/api';
import { formatDay, formatMoment, formatMoney, plural, shortId } from '@/lib/format';
import { orderQuery } from '@/lib/queries';
import type { Order, OrderStatus, Page } from '@/lib/types';
import { Photo } from '@/ui/photo';
import { Empty, Failure, Loading } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { OrderItems, StatusText, useBuyAgain } from './order-parts';

export function Orders() {
  useTitle('Meus pedidos');
  const orders = useInfiniteQuery({
    queryKey: ['me', 'orders'],
    queryFn: ({ pageParam, signal }) => get<Page<Order>>(`/orders${query({ limit: 10, cursor: pageParam })}`, { auth: true, signal }),
    initialPageParam: '',
    getNextPageParam: page => page.nextCursor ?? undefined,
  });
  const items = orders.data?.pages.flatMap(page => page.items) ?? [];
  return (
    <div className="margem py-10 lg:py-14">
      <div className="flex flex-wrap items-end justify-between gap-4 pb-8">
        <h1 className="titulo text-[clamp(3.5rem,10vw,10rem)]">Pedidos</h1>
        <Link to="/conta" className="elo py-2">Minha conta</Link>
      </div>
      {orders.isPending ? <div className="grid gap-3"><Loading />{[0, 1, 2].map(row => <div key={row} className="bloco h-32 rounded-placa" />)}</div>
        : orders.isError && !items.length ? <Failure error={orders.error} retry={() => void orders.refetch()} title="Os pedidos não abriram" />
        : items.length === 0 ? <Empty title="Nenhum pedido ainda" action={<Link to="/produtos" className="tecla">Ver produtos</Link>}>Quando você comprar, o andamento aparece aqui.</Empty>
        : (
          <>
            <ul className="grid gap-3">
              {items.map(order => {
                const first = order.items[0];
                const waiting = order.status === 'AGUARDANDO_PAGAMENTO';
                return (
                  <li key={order.id}>
                    <Link to={waiting ? `/pedidos/${order.id}/pagamento` : `/pedidos/${order.id}`} className="group grid grid-cols-[6rem_1fr] items-center gap-x-5 gap-y-1.5 rounded-placa bg-white p-3 pr-5 sm:grid-cols-[7.5rem_1fr_14rem_9rem] sm:pr-8">
                      <span className={`row-span-3 aspect-square rounded-[20px] p-2 sm:row-span-1 ${toneOf(first?.name ?? '')}`}><Photo image={first?.imageUrl ? { url: first.imageUrl, alt: '' } : null} sizes="120px" decorative className="size-full transition-transform duration-500 ease-saida group-hover:scale-110 group-hover:-rotate-6" /></span>
                      <span>
                        <span className="titulo block pb-1 text-xl sm:text-2xl">{first?.name}{order.items.length > 1 && ` e mais ${order.items.length - 1}`}</span>
                        <span className="block text-sm text-grafite">{formatDay(order.createdAt)}, {plural(order.items.reduce((sum, item) => sum + item.quantity, 0), 'item', 'itens')}</span>
                      </span>
                      <span>{waiting ? <span className="tecla tecla-pequena">Pagar agora</span> : <StatusText status={order.status} />}</span>
                      <span className="numero text-lg font-medium sm:text-right">{formatMoney(order.total)}</span>
                    </Link>
                  </li>
                );
              })}
            </ul>
            {orders.hasNextPage && <button type="button" className="tecla tecla-clara mt-8" disabled={orders.isFetchingNextPage} onClick={() => void orders.fetchNextPage()}>{orders.isFetchingNextPage ? 'Carregando' : 'Ver mais'}</button>}
          </>
        )}
    </div>
  );
}

const PATH: { status: OrderStatus; label: string }[] = [
  { status: 'PAGO', label: 'Pagamento aprovado' },
  { status: 'ENVIADO', label: 'Enviado' },
  { status: 'ENTREGUE', label: 'Entregue' },
];

const STEP_TONE = ['bg-aprovado', 'bg-ceu', 'bg-salvia'];

export function OrderPage() {
  const { id = '' } = useParams();
  useTitle('Pedido');
  const order = useQuery(orderQuery(id));
  const buyAgain = useBuyAgain();
  if (order.isPending) return <div className="margem py-16"><Loading /><div className="bloco h-72 max-w-3xl rounded-tecla" /></div>;
  if (!order.data) {
    const missing = order.error instanceof ApiError && order.error.status === 404;
    return (
      <div className="margem py-10">
        {missing ? <Empty title="Pedido não encontrado" action={<Link to="/pedidos" className="tecla">Ver meus pedidos</Link>} />
          : <Failure error={order.error} retry={() => void order.refetch()} title="O pedido não abriu" />}
      </div>
    );
  }
  const data = order.data;
  const reached = PATH.findIndex(step => step.status === data.status);
  return (
    <div className="margem py-10 lg:py-14">
      <Link to="/pedidos" className="elo">Todos os pedidos</Link>
      <h1 className="titulo mt-5 max-w-[12ch] text-[clamp(3.25rem,9vw,9rem)]">{ENDINGS[data.status]?.[0] ?? (reached >= 0 ? PATH[reached]?.label : 'Falta pagar')}</h1>
      <p className="mt-4 text-grafite">Pedido <span className="numero">{shortId(data.id)}</span>, feito em {formatMoment(data.createdAt)}.</p>
      {ENDINGS[data.status] && <p className="mt-4 max-w-xl text-lg">{ENDINGS[data.status]?.[1]}</p>}
      {reached >= 0 && (
        <ol className="mt-10 grid gap-3 md:grid-cols-3">
          {PATH.map((step, index) => (
            <li key={step.status} aria-current={index === reached ? 'step' : undefined} className={`flex min-h-28 items-end justify-between gap-3 rounded-placa p-5 text-lg ${index <= reached ? `font-medium ${STEP_TONE[index]}` : 'border-2 border-dashed border-risca text-grafite'}`}>
              <span>{step.label}<span className="sr-only">{index <= reached ? ', concluído' : ', ainda não'}</span></span>
              {index <= reached && <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="size-7"><path d="M5 12.5l4.5 4.5L19 7.5" /></svg>}
            </li>
          ))}
        </ol>
      )}
      <div className="mt-3 rounded-placa bg-white p-5 sm:p-8"><OrderItems order={data} /></div>
      <div className="mt-6 flex flex-wrap gap-4">
        {data.status === 'AGUARDANDO_PAGAMENTO' && <Link to={`/pedidos/${data.id}/pagamento`} className="tecla">Ir para o pagamento</Link>}
        {data.status !== 'AGUARDANDO_PAGAMENTO' && <button type="button" className="tecla tecla-clara" onClick={() => buyAgain(data)}>Comprar de novo</button>}
      </div>
    </div>
  );
}
const ENDINGS: Partial<Record<OrderStatus, [string, string]>> = {
  CANCELADO: ['Cancelado', 'O pagamento não chegou dentro dos 15 minutos da reserva. Nada foi cobrado.'],
  RECONCILIACAO_PENDENTE: ['Em análise', 'O pagamento chegou depois que a reserva acabou. A loja vai conferir e devolver o valor.'],
  REEMBOLSADO: ['Reembolsado', 'O valor pago foi devolvido.'],
};
