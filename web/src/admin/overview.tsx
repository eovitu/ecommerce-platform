import { useQuery } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { formatMoment, formatMoney, plural } from '@/lib/format';
import { STATE_LABEL } from '@/store/public-health';
import { StatusText } from '@/store/order-parts';
import { Arrow } from '@/ui/arrow';
import { Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { DailyChart } from './daily-chart';
import { platformQuery, salesQuery, stockListQuery } from './data';
import { SERVICE_NAME } from './health';
import { ordersQuery } from './orders';
import { Heading, RowsSkeleton, Section } from './parts';
import { TopProducts, Totals } from './sales';

function Task({ to, count, tone, children }: { to: string; count: string; tone: string; children: ReactNode }) {
  return (
    <li>
      <Link to={to} className={`group flex h-full items-center gap-4 rounded-placa py-3.5 pr-5 pl-6 ${tone}`}>
        <span className="titulo numero text-5xl">{count}</span>
        <span className="flex-1 leading-snug font-medium">{children}</span>
        <span aria-hidden="true" className="grid h-9 w-11 -rotate-24 place-items-center rounded-full bg-tinta text-white transition-transform duration-400 ease-saida group-hover:rotate-0"><Arrow className="size-4" /></span>
      </Link>
    </li>
  );
}

/** O que pede ação vem antes dos números. */
function Attention() {
  const review = useQuery(ordersQuery({ status: 'RECONCILIACAO_PENDENTE', limit: 50 }));
  const ship = useQuery(ordersQuery({ status: 'PAGO', limit: 50 }));
  const sold = useQuery({ ...stockListQuery({ level: 'OUT_OF_STOCK' }), queryFn: ({ signal }) => stockListQuery({ level: 'OUT_OF_STOCK' }).queryFn({ signal }) });
  const platform = useQuery(platformQuery);
  const count = (page?: { items: unknown[]; nextCursor?: string | null }) => (page ? `${page.items.length}${page.nextCursor ? '+' : ''}` : '0');
  const troubled = platform.data?.services.filter(service => service.state === 'DOWN' || service.state === 'SLOW') ?? [];
  const waiting = [review, ship, sold].some(query => query.isPending);
  if (waiting) return <div className="bloco h-20 rounded-placa" />;
  const tasks = [
    ...troubled.map(service => <Task key={service.name} tone="bg-recusado text-white" to="/admin/saude" count="!">{SERVICE_NAME[service.name] ?? service.name}: {STATE_LABEL[service.state].toLowerCase()}</Task>),
    !!review.data?.items.length && <Task tone="bg-coral" key="review" to="/admin/pedidos?situacao=RECONCILIACAO_PENDENTE" count={count(review.data)}>pagos depois da reserva, para devolver o valor</Task>,
    !!ship.data?.items.length && <Task tone="bg-sol" key="ship" to="/admin/pedidos?situacao=PAGO" count={count(ship.data)}>pagos, esperando envio</Task>,
    !!sold.data?.items.length && <Task tone="bg-salvia" key="sold" to="/admin/estoque?nivel=OUT_OF_STOCK" count={count(sold.data)}>{sold.data.items.length === 1 ? 'produto esgotado' : 'produtos esgotados'}</Task>,
  ].filter(Boolean);
  if (!tasks.length) return <p className="text-grafite">Nada esperando por você agora.</p>;
  return <ul className="surgir grid gap-3 sm:grid-cols-[repeat(auto-fit,minmax(15rem,1fr))]">{tasks}</ul>;
}

export function Overview() {
  useTitle('Visão geral');
  const report = useQuery(salesQuery(30));
  const orders = useQuery(ordersQuery({ limit: 6 }));
  return (
    <>
      <Heading title="Visão geral"><span className="text-grafite">Últimos 30 dias</span></Heading>
      <div className="grid gap-3">
        <section aria-label="Esperando por você"><Attention /></section>
        {report.isError && !report.data ? <Failure error={report.error} retry={() => void report.refetch()} title="As vendas não abriram" /> : (
          <>
            <Totals report={report.data} />
            <div className="grid gap-3 xl:grid-cols-[1.6fr_1fr]">
              <Section title="Receita por dia">{report.data ? <DailyChart daily={report.data.daily} /> : <div className="bloco h-60 rounded-tecla" />}</Section>
              <Section title="Mais vendidos" aside={<Link to="/admin/vendas" className="elo">Ver vendas</Link>}>{report.data ? <TopProducts items={report.data.topProducts.slice(0, 4)} /> : <RowsSkeleton rows={4} />}</Section>
            </div>
          </>
        )}
        <Section title="Últimos pedidos" aside={<Link to="/admin/pedidos" className="elo">Ver todos</Link>}>
          {orders.isPending ? <RowsSkeleton /> : orders.isError ? <Failure error={orders.error} retry={() => void orders.refetch()} /> : (
            <ul>
              {orders.data.items.map(order => (
                <li key={order.id} className="grid grid-cols-[1fr_auto] gap-x-4 items-center gap-y-1 border-t border-risca py-3.5 sm:grid-cols-[1.4fr_1fr_12rem_7rem]">
                  <Link to={`/admin/pedidos?pedido=${order.id}`} className="truncate font-medium hover:underline">{order.customer.name ?? 'Cliente sem nome'}</Link>
                  <span className="numero text-grafite max-sm:row-start-2">{formatMoment(order.createdAt)}</span>
                  <span className="max-sm:row-start-3"><StatusText status={order.status} /></span>
                  <span className="numero text-right max-sm:col-start-2 max-sm:row-start-1">{formatMoney(order.total)}</span>
                </li>
              ))}
              {orders.data.items.length === 0 && <li className="py-4 text-grafite">{plural(0, 'pedido', 'pedidos')} até agora.</li>}
            </ul>
          )}
        </Section>
      </div>
    </>
  );
}
