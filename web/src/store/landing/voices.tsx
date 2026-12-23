import { useQuery } from '@tanstack/react-query';
import { AnimatePresence } from 'motion/react';
import * as m from 'motion/react-m';
import { useState } from 'react';
import { Link } from 'react-router';
import { featuredReviewsQuery } from '@/lib/queries';
import { toneOf } from '@/lib/tone';
import { Arrow } from '@/ui/arrow';
import { Photo } from '@/ui/photo';
import { Rise } from '@/ui/smooth';
import { Stars } from '@/ui/stars';

const EASE = [0.2, 0.8, 0.2, 1] as const;

export function Voices() {
  const { data } = useQuery(featuredReviewsQuery);
  const [{ at, way }, setAt] = useState({ at: 0, way: 1 });
  const review = data?.[at];
  // Avaliação é um extra: sem ela a página segue sem buraco nem aviso.
  if (!data || !review) return null;
  const go = (step: number) => setAt({ at: (at + step + data.length) % data.length, way: step });
  return (
    <section aria-labelledby="vozes" className="bg-white py-[14vh]">
      <div className="margem flex flex-wrap items-end justify-between gap-6 pb-10 md:pb-14">
        <Rise><h2 id="vozes" className="titulo text-[clamp(2.5rem,6vw,6.25rem)]">Quem usa conta</h2></Rise>
        <div className="flex items-center gap-2">
          <span className="numero mr-4 text-grafite" aria-live="polite">{at + 1} de {data.length}</span>
          <button type="button" aria-label="Avaliação anterior" onClick={() => go(-1)} className="tecla w-18 -rotate-12 px-0"><Arrow back /></button>
          <button type="button" aria-label="Próxima avaliação" onClick={() => go(1)} className="tecla w-18 rotate-12 px-0"><Arrow /></button>
        </div>
      </div>
      <div className="margem grid items-stretch gap-6 md:min-h-[27rem] md:grid-cols-[minmax(0,27rem)_1fr] md:gap-14">
        <Link to={`/produtos/${review.product.id}`} aria-label={`Ver ${review.product.name}`} className={`relative block aspect-square overflow-clip rounded-[44px] transition-colors duration-500 max-md:aspect-[4/3] ${toneOf(review.product.name)}`}>
          <AnimatePresence initial={false}>
            <m.span key={review.id} className="absolute inset-[7%] block" initial={{ x: `${way * 120}%`, rotate: way * 40 }} animate={{ x: 0, rotate: 0 }} exit={{ opacity: 0, scale: 0.6 }} transition={{ duration: 0.9, ease: EASE }}>
              <Photo image={review.product.image} sizes="(min-width: 768px) 27rem, 90vw" decorative className="size-full" />
            </m.span>
          </AnimatePresence>
        </Link>
        <AnimatePresence initial={false} mode="wait">
          <m.figure key={review.id} className="flex flex-col justify-between gap-8" initial={{ opacity: 0, y: 24 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -16 }} transition={{ duration: 0.55, ease: EASE }}>
            <blockquote className="grid gap-6">
              <Stars value={review.rating} className="size-5" />
              <p className="titulo max-w-[16ch] text-[clamp(2.1rem,5vw,5.25rem)] leading-[1.06]">{review.title}</p>
              <p className="max-w-[36rem] text-lg leading-relaxed">{review.body}</p>
            </blockquote>
            <figcaption><span className="font-medium">{review.author}</span><span className="block text-grafite">sobre {review.product.name}</span></figcaption>
          </m.figure>
        </AnimatePresence>
      </div>
    </section>
  );
}
