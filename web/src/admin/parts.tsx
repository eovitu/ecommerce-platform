import { useEffect, useState, type ReactNode } from 'react';
import { formatMoney } from '@/lib/format';

export function Heading({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-x-8 gap-y-4 px-1 pb-7">
      <h1 className="titulo text-[clamp(2.75rem,6vw,5.25rem)]">{title}</h1>
      {children && <div className="flex flex-wrap items-center gap-3">{children}</div>}
    </div>
  );
}

export function Section({ title, aside, children }: { title: string; aside?: ReactNode; children: ReactNode }) {
  return (
    <section className="min-w-0 rounded-placa bg-white p-5 sm:p-7">
      <div className="flex min-h-9 flex-wrap items-baseline justify-between gap-3 pb-4">
        <h2 className="titulo text-2xl">{title}</h2>
        {aside}
      </div>
      {children}
    </section>
  );
}

/** Lista do painel sobre uma placa branca. */
export function Plate({ children }: { children: ReactNode }) {
  return <div className="surgir rounded-placa bg-white px-4 py-3 sm:px-7 sm:py-5 [&_[role=row]:last-child]:border-0 [&_li:last-child]:border-0">{children}</div>;
}

/** Variação contra o período anterior de mesmo tamanho. */
export function change(now: string | number, before: string | number) {
  const from = Number(before);
  if (!from) return null;
  return Math.round(((Number(now) - from) / from) * 100);
}

export function Stat({ label, value, delta, loading, tone }: { tone: string; label: string; value: string; delta?: number | null; loading?: boolean }) {
  return (
    <div className={`flex min-h-44 flex-col rounded-placa p-5 sm:p-6 ${tone}`}>
      <dt className="mb-auto pb-6 font-medium">{label}</dt>
      <dd className="titulo numero text-[clamp(2.25rem,3.3vw,3.4rem)] leading-none!">
        {loading ? <span className="bloco inline-block h-8 w-28 rounded-md" /> : <span className="surgir">{value}</span>}
      </dd>
      {delta !== undefined && !loading && (
        <dd className="mt-2.5 text-sm">
          {delta === null ? 'sem período anterior' : delta === 0 ? 'igual ao período anterior' : <><span className="numero font-semibold">{delta > 0 ? '+' : '−'}{Math.abs(delta)}%</span> sobre o período anterior</>}
        </dd>
      )}
    </div>
  );
}

export function Choice<T extends string | number>({ label, value, options, onChange }: {
  label: string; value: T; options: { value: T; label: string }[]; onChange(value: T): void;
}) {
  return (
    <div role="group" aria-label={label} className="flex flex-wrap rounded-full bg-white p-1">
      {options.map(option => (
        <button key={option.value} type="button" aria-pressed={option.value === value} onClick={() => onChange(option.value)}
          className={`min-h-10 rounded-full px-4 text-[0.9375rem] transition-colors ${option.value === value ? 'bg-tinta text-white' : 'hover:bg-papel'}`}>
          {option.label}
        </button>
      ))}
    </div>
  );
}

/** Busca que espera a pessoa parar de digitar. */
export function SearchBox({ label, value, onChange }: { label: string; value: string; onChange(value: string): void }) {
  const [text, setText] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => text.trim() !== value && onChange(text.trim()), 300);
    return () => clearTimeout(timer);
  }, [text, value, onChange]);
  return <input type="search" aria-label={label} placeholder={label} maxLength={100} className="campo campo-solto max-w-xs min-w-68 flex-1" value={text} onChange={event => setText(event.target.value)} />;
}

export const money = (value?: string | null) => (value == null ? 'sem preço' : formatMoney(value));

export function RowsSkeleton({ rows = 6 }: { rows?: number }) {
  return <div className="grid gap-2" aria-hidden="true">{Array.from({ length: rows }, (_, index) => <div key={index} className="bloco h-16 rounded-tecla" />)}</div>;
}
export function More({ query }: { query: { hasNextPage: boolean; isFetchingNextPage: boolean; fetchNextPage(): unknown } }) {
  if (!query.hasNextPage) return null;
  return <button type="button" className="tecla tecla-clara tecla-pequena mt-6" disabled={query.isFetchingNextPage} onClick={() => query.fetchNextPage()}>{query.isFetchingNextPage ? 'Carregando' : 'Ver mais'}</button>;
}
