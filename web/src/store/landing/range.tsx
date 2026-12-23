import { useTransform } from 'motion/react';
import * as m from 'motion/react-m';
import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { formatMoney } from '@/lib/format';
import type { Product } from '@/lib/types';
import { Arrow } from '@/ui/arrow';
import { useMedia } from '@/ui/media';
import { Photo } from '@/ui/photo';
import { Float } from './hero';
import { Rise, useGlide } from '@/ui/smooth';

/** Todos os produtos soltos no papel. Na tela larga a rolagem da página anda para o lado; nas outras, o dedo ou as setas. */
export function Range({ products, calm }: { products: Product[]; calm: boolean }) {
  const section = useRef<HTMLElement>(null);
  const row = useRef<HTMLUListElement>(null);
  const pinned = useMedia('(min-width: 1024px)') && !calm;
  const [distance, setDistance] = useState(0);
  const [edge, setEdge] = useState({ start: true, end: false });
  const scrollYProgress = useGlide({ target: section, offset: ['start start', 'end end'] });
  const x = useTransform(scrollYProgress, value => -distance * value);
  useEffect(() => {
    const list = row.current;
    if (!list) return;
    const measure = () => {
      if (pinned) return setDistance(Math.max(0, list.scrollWidth - window.innerWidth));
      const start = list.scrollLeft <= 2;
      const end = list.scrollLeft + list.clientWidth >= list.scrollWidth - 2;
      setEdge(current => (current.start === start && current.end === end ? current : { start, end }));
    };
    const observer = new ResizeObserver(measure);
    observer.observe(list);
    list.addEventListener('scroll', measure, { passive: true });
    return () => {
      observer.disconnect();
      list.removeEventListener('scroll', measure);
    };
  }, [pinned, products.length]);
  // Avança quantos produtos couberem inteiros na tela.
  const slide = (way: number) => {
    const list = row.current;
    const [first, second] = list?.children ?? [];
    if (!list || !first || !second) return;
    const step = second.getBoundingClientRect().left - first.getBoundingClientRect().left;
    list.scrollBy({ left: way * step * Math.max(1, Math.floor(list.clientWidth / step)), behavior: calm ? 'auto' : 'smooth' });
  };
  // Quem navega pelo teclado leva a página até o produto em foco.
  const follow = (index: number) => {
    const element = section.current;
    if (!pinned || !element || !row.current?.querySelector(':focus-visible')) return;
    const top = element.getBoundingClientRect().top + window.scrollY;
    window.scrollTo({ top: top + (index / Math.max(1, products.length - 1)) * (element.offsetHeight - window.innerHeight) });
  };
  return (
    <section ref={section} aria-labelledby="colecao" className="relative bg-white" style={pinned ? { height: `calc(100vh + ${distance * 0.8}px)` } : undefined}>
      <div className={pinned ? 'sticky top-0 flex h-svh flex-col justify-center overflow-clip' : 'overflow-clip py-24'}>
        <div className="margem flex flex-wrap items-end justify-between gap-6">
          <Rise><h2 id="colecao" className="titulo text-[clamp(2.5rem,6vw,6.25rem)] lg:pt-16">A coleção inteira cabe numa mesa</h2></Rise>
          {!pinned && (
            <div className="flex gap-2">
              <button type="button" aria-label="Produtos anteriores" aria-disabled={edge.start} onClick={() => slide(-1)} className="tecla w-18 -rotate-12 px-0 aria-disabled:opacity-30"><Arrow back /></button>
              <button type="button" aria-label="Próximos produtos" aria-disabled={edge.end} onClick={() => slide(1)} className="tecla w-18 rotate-12 px-0 aria-disabled:opacity-30"><Arrow /></button>
            </div>
          )}
        </div>
        <m.ul ref={row} style={pinned ? { x } : undefined} className={`margem flex items-end gap-9 pt-8 lg:gap-[4vw] ${pinned ? 'w-max' : 'snap-x snap-mandatory overflow-x-auto pb-6 [scrollbar-width:none]'}`}>
          {products.map((product, index) => (
            <li key={product.id} className={`w-[62vw] shrink-0 snap-center sm:w-[38vw] lg:w-[min(24vw,46vh)] ${pinned && index % 2 ? 'mb-[9vh]' : ''}`}>
              <Link to={`/produtos/${product.id}`} onFocus={() => follow(index)} className="group block">
                <span className="block aspect-square transition-transform duration-500 ease-saida group-hover:scale-[1.07] group-hover:-rotate-4">
                  <Float index={index}><Photo image={product.images[0]} sizes="(min-width: 1024px) 24vw, 62vw" decorative className="size-full" /></Float>
                </span>
                <span className="mt-5 flex justify-between gap-4 text-lg">
                  <span className="font-medium">{product.name}</span>
                  <span className="numero text-grafite">{product.available ? formatMoney(product.price) : 'Esgotado'}</span>
                </span>
              </Link>
            </li>
          ))}
        </m.ul>
      </div>
    </section>
  );
}
