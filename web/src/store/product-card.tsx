import { Link, useViewTransitionState } from 'react-router';
import { formatMoney } from '@/lib/format';
import { toneOf } from '@/lib/tone';
import type { ProductImage, Rating } from '@/lib/types';
import { Photo } from '@/ui/photo';

export interface CardProduct {
  id: string; name: string; price: string; available: boolean; image?: ProductImage; second?: ProductImage; rating?: Rating | null;
  marks?: [number, number][];
}

/** O destaque vem como posições no texto, então nada vindo da busca vira HTML. */
function Marked({ text, marks }: { text: string; marks?: [number, number][] }) {
  if (!marks?.length) return text;
  const parts = [];
  let at = 0;
  for (const [start, end] of marks) {
    parts.push(text.slice(at, start), <mark key={start} className="bg-transparent font-bold text-inherit">{text.slice(start, end)}</mark>);
    at = end;
  }
  return [...parts, text.slice(at)];
}

export function ProductCard({ product, sizes, priority }: { product: CardProduct; sizes: string; priority?: boolean }) {
  const to = `/produtos/${product.id}`;
  const moving = useViewTransitionState(to);
  return (
    <Link to={to} state={{ preview: product }} viewTransition className="group flex h-full flex-col rounded-placa">
      <span className={`relative block aspect-[4/5] overflow-clip rounded-placa ${toneOf(product.name)}`}>
        <span
          className={`absolute inset-x-[7%] top-1/2 block aspect-square -translate-y-1/2 transition-transform duration-500 ease-saida group-hover:scale-110 group-hover:-rotate-6 ${product.available ? '' : 'opacity-55'}`}
          style={moving ? { viewTransitionName: 'foto' } : undefined}
        >
          <Photo image={product.image} sizes={sizes} priority={priority} decorative className="size-full" />
        </span>
        {!product.available && <span className="absolute top-4 left-4 rounded-full bg-white px-3 py-1.5 text-sm font-medium">Esgotado</span>}
      </span>
      <span className="flex justify-between gap-x-3 px-1 pt-4 pb-2 max-sm:flex-col sm:items-start sm:text-lg">
        <span className="leading-tight font-medium"><Marked text={product.name} marks={product.marks} /></span>
        <span className="numero whitespace-nowrap text-grafite">{formatMoney(product.price)}</span>
      </span>
    </Link>
  );
}

export function CardSkeleton({ count }: { count: number }) {
  return Array.from({ length: count }, (_, index) => (
    <div key={index} aria-hidden="true">
      <div className="bloco aspect-[4/5] rounded-placa" />
      <div className="h-14" />
    </div>
  ));
}

export const GRID = 'grid grid-cols-2 gap-x-3 gap-y-6 md:gap-x-5 md:gap-y-9';
