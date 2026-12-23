import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import { ApiError, get, post, query } from '@/lib/api';
import { formatMoment, plural } from '@/lib/format';
import type { Page, StockLevel } from '@/lib/types';
import { toneOf } from '@/lib/tone';
import { Field } from '@/ui/field';
import { Panel } from '@/ui/panel';
import { Photo } from '@/ui/photo';
import { Empty, Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { stockListQuery, type StockRow } from './data';
import { Choice, Heading, More, Plate, RowsSkeleton, SearchBox } from './parts';

const LEVELS: { value: StockLevel | ''; label: string }[] = [
  { value: '', label: 'Todos' }, { value: 'LOW_STOCK', label: 'Acabando' }, { value: 'OUT_OF_STOCK', label: 'Esgotados' },
];
const COLUMNS = 'lg:grid-cols-[3.5rem_1.6fr_6rem_6rem_6rem_7rem]';

export function Stock() {
  useTitle('Estoque');
  const [params, setParams] = useSearchParams();
  const level = LEVELS.find(option => option.value === params.get('nivel'))?.value ?? '';
  const [q, setQ] = useState('');
  const [chosen, setChosen] = useState<StockRow | null>(null);
  const stock = useInfiniteQuery({ ...stockListQuery({ q, level }), queryKey: ['admin', 'stock', 'pages', { q, level }], initialPageParam: '', getNextPageParam: page => page.nextCursor ?? undefined });
  const items = stock.data?.pages.flatMap(page => page.items) ?? [];
  return (
    <>
      <Heading title="Estoque">
        <SearchBox label="Buscar pelo nome" value={q} onChange={setQ} />
        <Choice label="Nível" value={level} options={LEVELS} onChange={value => setParams(value ? { nivel: value } : {}, { replace: true })} />
      </Heading>
      {stock.isPending ? <RowsSkeleton /> : stock.isError && !items.length ? <Failure error={stock.error} retry={() => void stock.refetch()} title="O estoque não abriu" />
        : items.length === 0 ? <Empty title={level ? 'Nenhum produto nesse nível' : 'Nada encontrado'} /> : (
          <>
            <Plate><div role="table" aria-label="Estoque">
              <div role="row" className={`hidden border-b border-risca pb-3 text-sm text-grafite lg:grid ${COLUMNS} lg:gap-4`}>
                <span role="columnheader"><span className="sr-only">Foto</span></span><span role="columnheader">Produto</span>
                <span role="columnheader" className="text-right">Livre</span><span role="columnheader" className="text-right">Reservado</span><span role="columnheader" className="text-right">Total</span><span role="columnheader"><span className="sr-only">Ação</span></span>
              </div>
              {items.map(row => (
                <div key={row.productId} role="row" className={`grid grid-cols-[3.5rem_1fr_auto] items-center gap-x-4 border-b border-risca py-3 ${COLUMNS}`}>
                  <span role="cell" className={`size-14 rounded-tecla p-1 ${toneOf(row.name ?? '')}`}><Photo image={row.imageUrl ? { url: row.imageUrl, alt: '' } : null} sizes="56px" decorative className="size-full" /></span>
                  <span role="cell" className="min-w-0">
                    <span className="block truncate font-medium">{row.name ?? 'Produto sem cadastro'}</span>
                    <span className="numero block text-sm text-grafite lg:hidden">{row.availableQuantity === 0 ? <span className="text-esc">Esgotado</span> : plural(row.availableQuantity, 'livre', 'livres')}{row.reservedQuantity > 0 && `, ${plural(row.reservedQuantity, 'reservado', 'reservados')}`}</span>
                  </span>
                  <span role="cell" className={`numero text-right text-lg font-medium max-lg:hidden ${row.availableQuantity === 0 ? 'text-esc' : ''}`}>{row.availableQuantity}</span>
                  <span role="cell" className="numero text-right text-grafite max-lg:hidden">{row.reservedQuantity}</span>
                  <span role="cell" className="numero text-right text-grafite max-lg:hidden">{row.totalQuantity}</span>
                  <span role="cell" className="text-right"><button type="button" className="tecla tecla-pequena bg-papel text-tinta" onClick={() => setChosen(row)} aria-label={`Repor ${row.name ?? 'produto'}`}>Repor</button></span>
                </div>
              ))}
            </div></Plate>
            <More query={stock} />
          </>
        )}
      <Panel open={!!chosen} onClose={() => setChosen(null)} kind="gaveta" label="Repor estoque">
        {chosen && <Replenish key={chosen.productId} row={chosen} close={() => setChosen(null)} />}
      </Panel>
    </>
  );
}

interface Replenishment { id: string | number; quantity: number; reason: string; createdAt: string }

function Replenish({ row, close }: { row: StockRow; close(): void }) {
  const client = useQueryClient();
  const history = useQuery({ queryKey: ['admin', 'stock', 'history', row.productId], queryFn: ({ signal }) => get<Page<Replenishment>>(`/admin/stock/${row.productId}/replenishments${query({ limit: 20 })}`, { auth: true, signal }) });
  // A chave vale para o mesmo pedido de reposição: repetir depois de uma falha não soma duas vezes.
  const attempt = useRef({ content: '', key: '' });
  const add = useMutation({
    mutationFn: ({ quantity, reason }: { quantity: number; reason: string }) => {
      const content = `${quantity}/${reason}`;
      if (attempt.current.content !== content) attempt.current = { content, key: crypto.randomUUID() };
      return post(`/admin/stock/${row.productId}/replenishments`, { quantity, reason }, { auth: true, idempotencyKey: attempt.current.key });
    },
    onSuccess: () => {
      attempt.current = { content: '', key: '' };
      void client.invalidateQueries({ queryKey: ['admin', 'stock'] });
      void client.invalidateQueries({ queryKey: ['stock', row.productId] });
    },
  });
  const errors = Object.fromEntries(add.error instanceof ApiError ? add.error.errors.map(item => [item.field, item.message]) : []);
  return (
    <div className="flex flex-1 flex-col px-5 pb-8">
      <div className="flex h-16 items-center justify-between">
        <h2 className="titulo text-[1.75rem]">Repor</h2>
        <button type="button" className="rotulo -mr-2 min-h-11 px-2" onClick={close}>Fechar</button>
      </div>
      <p className="border-t border-risca py-5"><span className="block text-lg font-medium">{row.name}</span><span className="numero text-grafite">{plural(row.availableQuantity, 'unidade livre', 'unidades livres')} ao abrir</span></p>
      <form className="grid gap-4" onSubmit={event => {
        event.preventDefault();
        const form = event.currentTarget;
        const data = new FormData(form);
        add.mutate({ quantity: Number(data.get('quantity')), reason: String(data.get('reason')).trim() }, { onSuccess: () => form.reset() });
      }}>
        <Field label="Quantas unidades chegaram" name="quantity" type="number" inputMode="numeric" min={1} max={100000} step={1} required error={errors.quantity} />
        <Field label="Motivo" name="reason" required minLength={3} maxLength={200} placeholder="Compra do fornecedor" error={errors.reason} />
        <button type="submit" className="tecla" disabled={add.isPending}>{add.isPending ? 'Somando' : 'Somar ao estoque'}</button>
        <p role="status" className="min-h-6">{add.isSuccess ? `${plural(add.variables.quantity, 'unidade somada', 'unidades somadas')}.` : add.error && !Object.keys(errors).length ? <span className="text-esc">{add.error.message}</span> : ''}</p>
      </form>
      <h3 className="mt-4 border-t border-risca pt-5 pb-2 font-semibold">Reposições anteriores</h3>
      {history.isPending ? <RowsSkeleton rows={2} /> : history.isError ? <p className="text-grafite">O histórico não abriu agora.</p> : history.data.items.length === 0 ? <p className="text-grafite">Nenhuma ainda.</p> : (
        <ul>{history.data.items.map(item => <li key={item.id} className="grid grid-cols-[4rem_1fr] border-t border-risca py-2.5"><span className="numero font-medium">+{item.quantity}</span><span>{item.reason}<span className="numero block text-sm text-grafite">{formatMoment(item.createdAt)}</span></span></li>)}</ul>
      )}
    </div>
  );
}
