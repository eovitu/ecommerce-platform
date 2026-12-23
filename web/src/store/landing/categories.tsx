import { useTransform, type MotionValue } from 'motion/react';
import * as m from 'motion/react-m';
import { useRef } from 'react';
import { Link } from 'react-router';
import { plural } from '@/lib/format';
import { useCategories } from '@/lib/queries';
import type { Category, Product } from '@/lib/types';
import { Photo } from '@/ui/photo';
import { Rise, useGlide } from '@/ui/smooth';

const LOOK = ['bg-ceu', 'bg-coral', 'bg-limao', 'bg-lilas'];

/** Placas que se desdobram da borda de cima, com o produto saltando para fora. */
export function Categories({ products, calm }: { products: Product[]; calm: boolean }) {
  const categories = useCategories();
  if (!categories.data?.length) return null;
  return (
    <section aria-labelledby="partes" className="grade pt-[18vh] pb-[14vh]">
      <Rise><h2 id="partes" className="titulo margem pb-[9vh] text-[clamp(2.5rem,6vw,6.25rem)]">Comece pelo que falta na mesa</h2></Rise>
      <Folds categories={categories.data} products={products} calm={calm} />
    </section>
  );
}

function Folds({ categories, products, calm }: { categories: Category[]; products: Product[]; calm: boolean }) {
  const ref = useRef<HTMLDivElement>(null);
  const scrollYProgress = useGlide({ target: ref, offset: ['start 1', 'start 0.1'] });
  return (
    <div ref={ref} className="grid grid-cols-2 perspective-[1600px] lg:grid-cols-4">
      {categories.map((category, index) => (
        <Fold key={category.id} category={category} index={index} p={scrollYProgress} calm={calm} items={products.filter(product => product.categories.some(own => own.id === category.id))} />
      ))}
    </div>
  );
}

function Fold({ category, items, index, p, calm }: { category: Category; items: Product[]; index: number; p: MotionValue<number>; calm: boolean }) {
  const from = index * 0.12;
  const rotateX = useTransform(p, [from, from + 0.5], [-88, 0]);
  const pop = useTransform(p, [from + 0.32, from + 0.58], [0.3, 1]);
  const lift = useTransform(p, [from + 0.32, from + 0.58], ['40%', '0%']);
  // Cada placa mostra um produto diferente, mesmo quando ele está em duas categorias.
  const shown = items[Math.min(index, items.length - 1)];
  return (
    <m.div style={calm ? undefined : { rotateX }} className="origin-top">
      <Link to={`/produtos?categoria=${category.id}`} className={`group relative flex aspect-[3/4] flex-col justify-between p-4 outline-offset-[-6px] md:p-7 ${LOOK[index % LOOK.length]}`}>
        <span className="titulo text-[clamp(1.5rem,2.9vw,3.1rem)]">{category.name}</span>
        <m.span style={calm ? undefined : { scale: pop, y: lift }} className="absolute inset-x-[15%] top-[30%] md:inset-x-[4%] md:top-[20%] block aspect-square">
          {shown && (
            <span className="block size-full transition-transform duration-500 ease-saida group-hover:-translate-y-3 group-hover:rotate-6">
              <Photo image={shown.images[0]} sizes="(min-width: 1024px) 25vw, 50vw" decorative className="size-full" />
            </span>
          )}
        </m.span>
        <span className="numero">{plural(items.length, 'produto', 'produtos')}</span>
      </Link>
    </m.div>
  );
}
