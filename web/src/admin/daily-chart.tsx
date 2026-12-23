import { useState, type CSSProperties, type KeyboardEvent, type PointerEvent } from 'react';
import { formatMoney, plural } from '@/lib/format';
import type { SalesReport } from './data';

const short = new Intl.DateTimeFormat('pt-BR', { day: 'numeric', month: 'short', timeZone: 'UTC' });
const long = new Intl.DateTimeFormat('pt-BR', { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' });
const compact = new Intl.NumberFormat('pt-BR', { notation: 'compact', maximumFractionDigits: 1 });
const utc = (day: string) => new Date(`${day}T00:00:00Z`);

/** Teto redondo para a escala: 1, 2, 2,5 ou 5 vezes uma potência de dez. */
export function niceTop(max: number) {
  if (max <= 0) return 1;
  const power = 10 ** Math.floor(Math.log10(max));
  return ([1, 2, 2.5, 5].find(step => step * power >= max) ?? 10) * power;
}

/** Receita por dia. Uma série só, na cor do texto; o valor do dia aparece no topo ao passar, tocar ou usar as setas. */
export function DailyChart({ daily, tall }: { daily: SalesReport['daily']; tall?: boolean }) {
  const [chosen, setChosen] = useState<number | null>(null);
  const top = niceTop(Math.max(...daily.map(day => Number(day.revenue)), 0));
  const best = daily.reduce((winner, day, index) => (Number(day.revenue) > Number(daily[winner]?.revenue ?? 0) ? index : winner), 0);
  const active = daily[chosen ?? best];
  const every = Math.max(1, Math.ceil(daily.length / 6));
  const move = (event: PointerEvent<HTMLDivElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    setChosen(Math.max(0, Math.min(daily.length - 1, Math.floor(((event.clientX - box.left) / box.width) * daily.length))));
  };
  const onKey = (event: KeyboardEvent) => {
    const step = { ArrowLeft: -1, ArrowRight: 1 }[event.key];
    if (!step) return;
    event.preventDefault();
    setChosen(current => Math.max(0, Math.min(daily.length - 1, (current ?? best) + step)));
  };
  return (
    <figure>
      <figcaption className="flex min-h-12 flex-wrap items-baseline gap-x-3" aria-live="polite">
        {active && (
          <>
            <strong className="titulo numero text-3xl">{formatMoney(active.revenue)}</strong>
            <span className="text-grafite">{long.format(utc(active.date))}, {plural(active.orders, 'pedido', 'pedidos')}{chosen === null && ' (melhor dia)'}</span>
          </>
        )}
      </figcaption>
      <div className="grid grid-cols-[1fr_auto] gap-x-3">
        <div
          className={`relative touch-pan-y outline-offset-4 ${tall ? 'h-72' : 'h-52'}`}
          tabIndex={0}
          role="group"
          aria-label="Receita por dia. Use as setas para percorrer os dias."
          onPointerMove={move}
          onPointerDown={move}
          onPointerLeave={() => setChosen(null)}
          onBlur={() => setChosen(null)}
          onKeyDown={onKey}
        >
          {[0, 0.5, 1].map(line => <div key={line} className={`absolute inset-x-0 border-t ${line === 0 ? 'border-nevoa' : 'border-risca'}`} style={{ bottom: `${line * 100}%` }} />)}
          <div className="surgir absolute inset-0 flex items-end" aria-hidden="true">
            {daily.map((day, index) => (
              <div key={day.date} className="flex h-full flex-1 items-end justify-center px-px">
                <div
                  className={`sobe w-full max-w-8 rounded-t-lg transition-colors ${(chosen ?? best) === index ? 'bg-tinta' : 'bg-[#c3c5bf]'}`}
                  style={{ height: `${(Number(day.revenue) / top) * 100}%`, minHeight: Number(day.revenue) > 0 ? 2 : 0, '--i': index } as CSSProperties}
                />
              </div>
            ))}
          </div>
        </div>
        <div className="numero flex flex-col justify-between text-sm text-grafite [&>*]:leading-none" aria-hidden="true">
          <span>{compact.format(top)}</span><span>{compact.format(top / 2)}</span><span>0</span>
        </div>
        <div className="flex pt-2 text-sm text-grafite" aria-hidden="true">
          {daily.map((day, index) => <span key={day.date} className="w-0 flex-1 overflow-visible whitespace-nowrap">{index % every === 0 && index < daily.length - every / 2 ? short.format(utc(day.date)).replace('.', '') : ''}</span>)}
        </div>
      </div>
      <details className="mt-3 text-sm">
        <summary className="elo w-fit py-1 text-grafite">Ver em tabela</summary>
        <div className="mt-2 max-h-72 max-w-md overflow-y-auto">
          <table className="numero w-full text-left">
            <thead className="sticky top-0 bg-white"><tr><th className="py-2">Dia</th><th className="text-right">Pedidos</th><th className="text-right">Receita</th></tr></thead>
            <tbody>{daily.map(day => <tr key={day.date} className="border-t border-risca"><td className="py-1.5">{short.format(utc(day.date))}</td><td className="text-right">{day.orders}</td><td className="text-right">{formatMoney(day.revenue)}</td></tr>)}</tbody>
          </table>
        </div>
      </details>
    </figure>
  );
}
