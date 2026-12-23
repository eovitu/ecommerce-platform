import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';
import { formatMoney, plural, ORDER_STATUS } from '@/lib/format';
import { toneOf } from '@/lib/tone';
import { Photo } from '@/ui/photo';
import { Empty, Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { DailyChart } from './daily-chart';
import { salesQuery, type SalesReport } from './data';
import { change, Choice, Heading, RowsSkeleton, Section, Stat } from './parts';

const PERIODS = [{ value: 7, label: '7 dias' }, { value: 30, label: '30 dias' }, { value: 90, label: '90 dias' }];

export function Totals({ report }: { report?: SalesReport }) {
  return (
    <dl className="grid gap-3 md:grid-cols-3">
      <Stat tone="bg-limao" label="Receita" loading={!report} value={formatMoney(report?.revenue ?? 0)} delta={report && change(report.revenue, report.previous.revenue)} />
      <Stat tone="bg-ceu" label="Pedidos pagos" loading={!report} value={(report?.orders ?? 0).toLocaleString('pt-BR')} delta={report && change(report.orders, report.previous.orders)} />
      <Stat tone="bg-lilas" label="Ticket médio" loading={!report} value={formatMoney(report?.averageTicket ?? 0)} delta={report && change(report.averageTicket, report.previous.averageTicket)} />
    </dl>
  );
}

export function TopProducts({ items }: { items: SalesReport['topProducts'] }) {
  const top = Math.max(...items.map(item => Number(item.revenue)), 1);
  if (!items.length) return <p className="py-4 text-grafite">Nenhuma venda no período.</p>;
  return (
    <ol className="grid gap-4">
      {items.map(item => (
        <li key={item.productId} className="grid grid-cols-[3.5rem_1fr] items-center gap-4">
          <span className={`size-14 rounded-tecla p-1 ${toneOf(item.name)}`}><Photo image={item.imageUrl ? { url: item.imageUrl, alt: '' } : null} sizes="56px" decorative className="size-full" /></span>
          <span className="min-w-0">
            <span className="flex justify-between gap-3"><Link to={`/admin/produtos/${item.productId}`} className="truncate hover:underline">{item.name}</Link><span className="numero whitespace-nowrap">{formatMoney(item.revenue)}</span></span>
            <span className="mt-1.5 flex items-center gap-3">
              <span className="h-2 flex-1 rounded-full bg-papel"><span className="cresce block h-full rounded-full bg-tinta" style={{ width: `${(Number(item.revenue) / top) * 100}%` }} /></span>
              <span className="numero text-sm text-grafite">{plural(item.quantity, 'unidade', 'unidades')}</span>
            </span>
          </span>
        </li>
      ))}
    </ol>
  );
}

export function Sales() {
  useTitle('Vendas');
  const [days, setDays] = useState<number>(30);
  const report = useQuery({ ...salesQuery(days), placeholderData: keepPreviousData });
  const total = report.data?.byStatus.reduce((sum, item) => sum + item.count, 0) ?? 0;
  return (
    <>
      <Heading title="Vendas"><Choice label="Período" value={days} options={PERIODS} onChange={value => setDays(value)} /></Heading>
      {report.isError && !report.data ? <Failure error={report.error} retry={() => void report.refetch()} title="As vendas não abriram" /> : (
        <div className={`grid gap-3 transition-opacity ${report.isPlaceholderData ? 'opacity-60' : ''}`} aria-busy={report.isFetching}>
          <Totals report={report.data} />
          <Section title="Receita por dia">{report.data ? <DailyChart daily={report.data.daily} tall /> : <div className="bloco h-72 rounded-tecla" />}</Section>
          <div className="grid gap-3 xl:grid-cols-2">
            <Section title="Produtos que mais venderam">{report.data ? <TopProducts items={report.data.topProducts} /> : <RowsSkeleton rows={4} />}</Section>
            <Section title="Pedidos por situação">
              {!report.data ? <RowsSkeleton rows={4} /> : total === 0 ? <Empty title="Nenhum pedido" /> : (
                <ul className="grid gap-3">
                  {report.data.byStatus.map(item => (
                    <li key={item.status} className="grid grid-cols-[minmax(9rem,12rem)_1fr_3rem] items-center gap-3">
                      <Link to={`/admin/pedidos?situacao=${item.status}`} className="hover:underline">{ORDER_STATUS[item.status]}</Link>
                      <span className="h-3 rounded-full bg-papel"><span className="cresce block h-full min-w-3 rounded-full bg-tinta" style={{ width: `${(item.count / total) * 100}%` }} /></span>
                      <span className="numero text-right">{item.count}</span>
                    </li>
                  ))}
                </ul>
              )}
            </Section>
          </div>
        </div>
      )}
    </>
  );
}
