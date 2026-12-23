import { useQuery } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { useSearchParams } from 'react-router';
import { ApiError } from '@/lib/api';
import { formatMoney, plural } from '@/lib/format';
import { PAGE_SIZE, productsQuery, searchQuery, useCategories, type Filters } from '@/lib/queries';
import type { SearchResult, SearchSort } from '@/lib/types';
import { Panel } from '@/ui/panel';
import { Empty, Failure, Loading } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { CardSkeleton, GRID, ProductCard } from './product-card';
import { toCard } from './to-card';
import { Rise } from '@/ui/smooth';

const SORTS: { value: SearchSort; label: string }[] = [
  { value: 'relevance', label: 'Relevância' },
  { value: 'best_selling', label: 'Mais vendidos' },
  { value: 'newest', label: 'Novidades' },
  { value: 'price_asc', label: 'Menor preço' },
  { value: 'price_desc', label: 'Maior preço' },
];
const isPrice = (value: string | null) => (value && /^\d{1,7}(\.\d{1,2})?$/.test(value) ? value : undefined);

export function Products() {
  const [params, setParams] = useSearchParams();
  const [filtering, setFiltering] = useState(false);
  const categories = useCategories();
  const sort = params.get('ordem');
  const filters: Filters = {
    q: params.get('q')?.slice(0, 100) || undefined,
    category: params.get('categoria') || undefined,
    minPrice: isPrice(params.get('min')),
    maxPrice: isPrice(params.get('max')),
    inStock: params.get('estoque') === 'sim',
    sort: SORTS.find(option => option.value === sort)?.value,
    page: Math.max(1, Math.min(400, Number(params.get('pagina')) || 1)),
  };
  const results = useQuery(searchQuery(filters));
  const searchDown = results.isError && results.error instanceof ApiError && results.error.isOutage;
  const fallback = useQuery({ ...productsQuery(filters.category), enabled: searchDown });
  const category = categories.data?.find(item => item.id === filters.category);
  const heading = filters.q ? `“${filters.q}”` : (category?.name ?? 'Tudo');
  useTitle(filters.q ? `Busca por ${filters.q}` : (category?.name ?? 'Produtos'));

  const change = (changes: Record<string, string | undefined>) => {
    setParams(current => {
      const next = new URLSearchParams(current);
      next.delete('pagina');
      for (const [key, value] of Object.entries(changes)) {
        if (value) next.set(key, value);
        else next.delete(key);
      }
      return next;
    }, { preventScrollReset: true });
  };
  const applied = [filters.category, filters.minPrice, filters.maxPrice, filters.inStock].filter(Boolean).length;
  const clear = () => change({ categoria: undefined, min: undefined, max: undefined, estoque: undefined });
  const controls = <FilterControls filters={filters} facets={results.data?.facets} change={change} />;

  return (
    <div className="pb-24">
      <div className="margem flex flex-wrap items-end justify-between gap-x-8 gap-y-5 pt-32 pb-8 lg:pt-44 lg:pb-12">
        <h1 className="titulo max-w-full text-[clamp(3.5rem,10vw,10rem)] break-words">{heading}</h1>
        {!searchDown && (
          <div className="flex w-full items-center justify-between gap-4 lg:w-auto lg:pb-3">
            <p className="text-grafite" role="status">{results.data ? plural(results.data.total, 'produto', 'produtos') : ' '}</p>
            <button type="button" className="tecla tecla-clara tecla-pequena lg:hidden" onClick={() => setFiltering(true)}>
              Filtrar{applied > 0 && ` (${applied})`}
            </button>
            <label className="hidden items-center gap-3 lg:flex">
              <span className="text-grafite">Ordenar por</span>
              <SortSelect value={filters.sort} change={change} />
            </label>
          </div>
        )}
      </div>

      {searchDown ? (
        <>
          <div className="margem pb-6" role="status">
            <p className="max-w-xl text-lg">A busca e os filtros estão fora do ar agora. Enquanto isso, dá para comprar pelas categorias.</p>
            <div className="mt-5 flex flex-wrap gap-3">
              {categories.data?.map(item => (
                <button key={item.id} type="button" className={`tecla tecla-pequena ${item.id === filters.category ? '' : 'tecla-clara'}`} aria-pressed={item.id === filters.category}
                  onClick={() => setParams({ categoria: item.id })}>{item.name}</button>
              ))}
              <button type="button" className="elo px-2" onClick={() => void results.refetch()}>Tentar a busca de novo</button>
            </div>
          </div>
          {fallback.isError ? <div className="margem"><Failure error={fallback.error} retry={() => void fallback.refetch()} /></div> : (
            <div className={`${GRID} margem lg:grid-cols-4`}>
              {fallback.isPending ? <CardSkeleton count={8} /> : fallback.data.items.map(product => <ProductCard key={product.id} product={toCard(product)} sizes="(min-width: 1024px) 25vw, 50vw" />)}
            </div>
          )}
        </>
      ) : (
        <div className="margem lg:grid lg:grid-cols-[14rem_1fr] lg:gap-12">
          <aside aria-label="Filtros" className="hidden lg:block">
            <div className="sticky top-24 max-h-[calc(100dvh-6rem)] overflow-y-auto px-2 py-2">
              {controls}
              {applied > 0 && <button type="button" className="elo mt-6 py-2" onClick={clear}>Limpar filtros</button>}
            </div>
          </aside>
          <section aria-label="Resultados" aria-busy={results.isFetching} className={`${results.isPlaceholderData ? 'opacity-60 transition-opacity delay-150' : ''}`}>
            {results.isError ? (
              <div><Failure error={results.error} retry={() => void results.refetch()} /></div>
            ) : results.isPending ? (
              <div className={`${GRID} xl:grid-cols-3`}><Loading /><CardSkeleton count={9} /></div>
            ) : results.data.items.length === 0 ? (
              <div>
                <Empty title={applied ? 'Nada com esses filtros' : 'Nada com esse nome'} action={
                  applied ? <button type="button" className="tecla" onClick={clear}>Limpar filtros</button>
                    : <button type="button" className="tecla" onClick={() => setParams({})}>Ver todos os produtos</button>
                }>
                  {applied ? 'Tire um filtro ou aumente a faixa de preço.' : 'Confira a escrita ou tente uma palavra mais curta, como teclado ou fone.'}
                </Empty>
              </div>
            ) : (
              <>
                <div className={`${GRID} xl:grid-cols-3`}>
                  {results.data.items.map((item, index) => (
                    <Rise key={item.id} index={index % 3}>
                      <ProductCard priority={index < 2} sizes="(min-width: 1280px) 25vw, (min-width: 1024px) 36vw, 50vw" product={{ ...item, marks: item.highlights?.name }} />
                    </Rise>
                  ))}
                </div>
                <Pages result={results.data} go={page => {
                  setParams(current => {
                    const next = new URLSearchParams(current);
                    next.set('pagina', String(page));
                    return next;
                  });
                }} />
              </>
            )}
          </section>
        </div>
      )}

      <Panel open={filtering} onClose={() => setFiltering(false)} kind="folha" label="Filtros">
        <div className="sticky top-0 flex items-center justify-between bg-papel px-5 pt-5 pb-3">
          <h2 className="titulo text-3xl">Filtrar</h2>
          {applied > 0 && <button type="button" className="elo py-2" onClick={clear}>Limpar</button>}
        </div>
        <div className="grid gap-7 px-5 pb-4">
          <Group label="Ordenar por"><SortSelect value={filters.sort} change={change} /></Group>
          {controls}
        </div>
        <div className="sticky bottom-0 bg-papel px-5 pt-3 pb-6">
          <button type="button" className="tecla w-full" onClick={() => setFiltering(false)}>
            {results.data ? `Ver ${plural(results.data.total, 'produto', 'produtos')}` : 'Ver produtos'}
          </button>
        </div>
      </Panel>
    </div>
  );
}

function SortSelect({ value, change }: { value?: SearchSort; change(changes: Record<string, string | undefined>): void }) {
  return (
    <select aria-label="Ordenar por" className="campo w-auto min-w-44 py-2" value={value ?? 'relevance'}
      onChange={event => change({ ordem: event.target.value === 'relevance' ? undefined : event.target.value })}>
      {SORTS.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
    </select>
  );
}

function Group({ label, children }: { label: string; children: ReactNode }) {
  return (
    <fieldset>
      <legend className="mb-2.5 font-semibold">{label}</legend>
      {children}
    </fieldset>
  );
}

function FilterControls({ filters, facets, change }: {
  filters: Filters; facets?: SearchResult['facets']; change(changes: Record<string, string | undefined>): void;
}) {
  const categories = useCategories();
  const counts = new Map(facets?.categories.map(item => [item.id, item.count]));
  return (
    <div className="grid gap-7">
      <Group label="Categoria">
        <ul className="-mx-2 grid">
          {[{ id: '', name: 'Tudo' }, ...(categories.data ?? [])].map(item => {
            const selected = (filters.category ?? '') === item.id;
            const empty = !!facets && !!item.id && !counts.get(item.id);
            return (
              <li key={item.id}>
                <button type="button" aria-pressed={selected} onClick={() => change({ categoria: item.id || undefined })}
                  className={`flex min-h-10 w-full items-center justify-between gap-3 rounded-full px-3 text-left ${selected ? 'bg-tinta text-papel' : 'hover:bg-placa'} ${empty && !selected ? 'text-grafite' : ''}`}>
                  {item.name}
                  {item.id && facets && <span className="numero text-sm">{counts.get(item.id) ?? 0}</span>}
                </button>
              </li>
            );
          })}
        </ul>
      </Group>
      <PriceFilter key={`${filters.minPrice}-${filters.maxPrice}`} filters={filters} facets={facets} change={change} />
      <label className="flex min-h-11 items-center gap-3">
        <input type="checkbox" className="size-5 accent-tinta" checked={!!filters.inStock} onChange={event => change({ estoque: event.target.checked ? 'sim' : undefined })} />
        Só o que tem em estoque
      </label>
    </div>
  );
}

function PriceFilter({ filters, facets, change }: { filters: Filters; facets?: SearchResult['facets']; change(changes: Record<string, string | undefined>): void }) {
  const [min, setMin] = useState(filters.minPrice?.replace('.', ',') ?? '');
  const [max, setMax] = useState(filters.maxPrice?.replace('.', ',') ?? '');
  const [invalid, setInvalid] = useState(false);
  const apply = () => {
    const from = min.trim().replace(',', '.');
    const to = max.trim().replace(',', '.');
    if ((from && !isPrice(from)) || (to && !isPrice(to)) || (from && to && Number(from) > Number(to))) return setInvalid(true);
    if (from !== (filters.minPrice ?? '') || to !== (filters.maxPrice ?? '')) change({ min: from || undefined, max: to || undefined });
  };
  const input = 'campo numero px-3';
  return (
    <Group label="Preço">
      <form className="grid grid-cols-2 gap-2" onSubmit={event => { event.preventDefault(); apply(); }}>
        <input aria-label="Preço mínimo" inputMode="decimal" placeholder="de" className={input} value={min} onChange={event => { setMin(event.target.value); setInvalid(false); }} onBlur={apply} aria-invalid={invalid} />
        <input aria-label="Preço máximo" inputMode="decimal" placeholder="até" className={input} value={max} onChange={event => { setMax(event.target.value); setInvalid(false); }} onBlur={apply} aria-invalid={invalid} />
        <button type="submit" className="sr-only">Aplicar preço</button>
      </form>
      <p className={`mt-2 text-sm ${invalid ? 'text-esc' : 'text-grafite'}`} role={invalid ? 'alert' : undefined}>
        {invalid ? 'Use números, com o menor valor primeiro.' : facets?.price ? `Aqui vai de ${formatMoney(facets.price.min)} a ${formatMoney(facets.price.max)}.` : ''}
      </p>
    </Group>
  );
}

function Pages({ result, go }: { result: SearchResult; go(page: number): void }) {
  const last = Math.min(Math.ceil(result.total / PAGE_SIZE), 400);
  if (last < 2) return null;
  return (
    <nav aria-label="Páginas" className="margem flex items-center justify-center gap-6 pt-12">
      <button type="button" className="tecla tecla-clara tecla-pequena" disabled={result.page <= 1} onClick={() => go(result.page - 1)}>Anterior</button>
      <span className="numero">{result.page} de {last}</span>
      <button type="button" className="tecla tecla-clara tecla-pequena" disabled={result.page >= last} onClick={() => go(result.page + 1)}>Próxima</button>
    </nav>
  );
}
