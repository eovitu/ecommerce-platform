import { useTransform, type MotionValue } from 'motion/react';
import * as m from 'motion/react-m';
import { useRef } from 'react';
import type { Product } from '@/lib/types';
import { ArrowLink } from '@/ui/arrow';
import { Photo } from '@/ui/photo';
import { Rise, useGlide } from '@/ui/smooth';

/** Onde cada produto pousa: centro em % da largura, giro final e tamanho. */
const LANDING = [
  { x: 9, turn: -14, size: 1 }, { x: 25, turn: 10, size: 0.8 }, { x: 41, turn: -6, size: 0.92 },
  { x: 59, turn: 12, size: 0.8 }, { x: 76, turn: -9, size: 0.95 }, { x: 92, turn: 16, size: 0.85 },
];

/** O fim: os produtos caem e param na borda de baixo. */
export function Close({ products, calm }: { products: Product[]; calm: boolean }) {
  const ref = useRef<HTMLElement>(null);
  const scrollYProgress = useGlide({ target: ref, offset: ['start 0.6', 'end end'] });
  return (
    <section ref={ref} className="bg-white">
      <div className="relative flex min-h-svh flex-col items-center overflow-clip rounded-t-[56px] bg-limao pt-[17vh] text-center md:rounded-t-[120px]">
        <Rise><h2 className="titulo px-4 text-[clamp(3.4rem,11vw,12rem)]">Ache o seu</h2></Rise>
        <p className="mt-5 max-w-[24rem] px-4 text-lg leading-snug">O pedido fica reservado por 15 minutos enquanto você decide o pagamento.</p>
        <div className="relative z-10 mt-8"><ArrowLink to="/produtos">Ver a coleção</ArrowLink></div>
        <div aria-hidden="true" className="absolute inset-x-0 bottom-0">
          {products.map((product, index) => <Drop key={product.id} product={product} index={index} p={scrollYProgress} calm={calm} />)}
        </div>
      </div>
    </section>
  );
}

function Drop({ product, index, p, calm }: { product: Product; index: number; p: MotionValue<number>; calm: boolean }) {
  const { x, turn, size } = LANDING[index % LANDING.length] ?? { x: 50, turn: 0, size: 1 };
  const from = ((index * 4) % 6) * 0.07;
  const y = useTransform(p, [from, from + 0.42, from + 0.52, from + 0.62], ['-130vh', '0vh', '-5vh', '0vh']);
  const rotate = useTransform(p, [from, from + 0.42, from + 0.62], [turn * 9, turn * 1.5, turn]);
  return (
    <m.div
      style={{ left: `calc(${x}vw - ${size / 2} * var(--u))`, width: `calc(${size} * var(--u))`, ...(calm ? { rotate: turn } : { y, rotate }) }}
      className={`absolute -bottom-[3vw] aspect-square [--u:42vw] md:[--u:26vw] ${index % 2 ? 'max-md:bottom-[30vw]' : ''}`}
    >
      <Photo image={product.images[0]} sizes="26vw" decorative className="size-full" />
    </m.div>
  );
}
