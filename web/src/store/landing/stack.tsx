import { transform, useTransform, type MotionValue } from 'motion/react';
import * as m from 'motion/react-m';
import { useRef } from 'react';
import { formatMoney } from '@/lib/format';
import { toneOf } from '@/lib/tone';
import type { Product } from '@/lib/types';
import { ArrowLink } from '@/ui/arrow';
import { Photo } from '@/ui/photo';
import { Stars } from '@/ui/stars';
import { Float } from './hero';
import { Rise, useGlide } from '@/ui/smooth';

/** Cartões que se empilham: o de baixo tomba para trás e escurece enquanto o próximo cobre. */
export function Stack({ products, calm }: { products: Product[]; calm: boolean }) {
  const ref = useRef<HTMLDivElement>(null);
  const scrollYProgress = useGlide({ target: ref, offset: ['start start', 'end end'] });
  return (
    <section aria-labelledby="destaques" className="grade pt-[16vh]">
      <Rise><h2 id="destaques" className="titulo margem max-w-[62rem] pb-[8vh] text-[clamp(2.5rem,6vw,6.25rem)]">Os que a gente mostraria primeiro</h2></Rise>
      <div ref={ref} className="px-3 pb-3 md:px-5">
        {products.map((product, index) => <Card key={product.id} product={product} index={index} last={products.length - 1} p={scrollYProgress} calm={calm} />)}
      </div>
    </section>
  );
}

function Card({ product, index, last, p, calm }: { product: Product; index: number; last: number; p: MotionValue<number>; calm: boolean }) {
  const steps = Math.max(1, last);
  // Estas faixas passam de 0 e 1 nas pontas, então a conta é feita aqui e não pela animação nativa.
  const covered = [index / steps, (index + 1) / steps];
  const entering = [(index - 0.75) / steps, (index + 0.1) / steps];
  const top = index === last;
  const scale = useTransform(() => transform(p.get(), covered, [1, top ? 1 : 0.88]));
  const rotateX = useTransform(() => transform(p.get(), covered, [0, top ? 0 : -14]));
  const shade = useTransform(() => transform(p.get(), covered, [0, top ? 0 : 0.45]));
  const turn = useTransform(() => transform(p.get(), entering, [index % 2 ? 40 : -40, 0]));
  const rise = useTransform(() => transform(p.get(), entering, ['45%', '0%']));
  return (
    <div className={`perspective-[1400px] ${calm ? 'mb-3' : 'sticky top-0 grid h-svh pt-20 pb-3 md:pt-24 md:pb-5'}`}>
      <m.article style={calm ? undefined : { scale, rotateX }} className={`relative grid h-full origin-top overflow-clip rounded-placa md:grid-cols-2 md:rounded-[44px] ${calm ? 'min-h-[36rem]' : ''} ${toneOf(product.name)}`}>
        <div className="z-10 flex flex-col justify-between gap-6 p-6 md:p-12">
          <div>
            <h3 className="titulo text-[clamp(2.75rem,7vw,7.5rem)]">{product.name}</h3>
            {product.rating && (
              <p className="mt-4 flex items-center gap-2 md:mt-6"><Stars value={product.rating.average} /><span className="numero">{product.rating.average.toLocaleString('pt-BR')}</span></p>
            )}
          </div>
          <div className="grid gap-5">
            <p className="max-w-[27rem] text-lg leading-snug max-md:line-clamp-3 max-md:text-base">{product.description}</p>
            <div className="flex flex-wrap items-center gap-x-8 gap-y-4">
              <p className="numero titulo text-3xl md:text-4xl">{formatMoney(product.price)}</p>
              <ArrowLink to={`/produtos/${product.id}`}>Conhecer<span className="sr-only"> {product.name}</span></ArrowLink>
            </div>
          </div>
        </div>
        <m.div style={calm ? undefined : { rotate: turn, y: rise }} className="absolute aspect-square max-md:top-[20%] max-md:left-[14%] max-md:w-[72%] md:top-[6%] md:right-[3%] md:h-[88%] md:max-w-[56%]">
          <Float index={index}><Photo image={product.images[0]} sizes="(min-width: 768px) 50vw, 72vw" decorative className="size-full" /></Float>
        </m.div>
        {!calm && <m.div aria-hidden="true" style={{ opacity: shade }} className="pointer-events-none absolute inset-0 z-20 bg-tinta" />}
      </m.article>
    </div>
  );
}
