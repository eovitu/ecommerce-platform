import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { formatMoney } from '@/lib/format';
import { productsQuery, useCategories } from '@/lib/queries';
import type { Product } from '@/lib/types';
import { Photo } from '@/ui/photo';
import { Failure, Loading } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { CardSkeleton, GRID, ProductCard, type CardProduct } from './product-card';

export const toCard = (product: Product): CardProduct => ({
  id: product.id, name: product.name, price: product.price, available: product.available, image: product.images[0], second: product.images[1],
});

const SEEN = 'tatil.abertura';

function Hero() {
  // A abertura acontece uma vez por visita; voltar para a página inicial não repete.
  const [seen] = useState(() => sessionStorage.getItem(SEEN) === '1');
  useEffect(() => sessionStorage.setItem(SEEN, '1'), []);
  return (
    <section data-visto={seen} className="sobre-tinta relative isolate flex min-h-[max(34rem,92svh)] flex-col justify-end overflow-hidden bg-tinta text-papel">
      <picture className="absolute inset-0 -z-10">
        <source media="(max-width: 767px)" srcSet="/hero/tall-800.webp 800w, /hero/tall-1200.webp 1200w" sizes="100vw" width={1200} height={1500} />
        <img
          src="/hero/wide-1600.webp"
          srcSet="/hero/wide-1200.webp 1200w, /hero/wide-1600.webp 1600w, /hero/wide-2400.webp 2400w"
          sizes="100vw"
          width={2400}
          height={1350}
          alt=""
          fetchPriority="high"
          className="size-full object-cover object-[60%_0%] md:object-[70%_35%]"
        />
      </picture>
      <div className="margem grid gap-8 pt-24 pb-10 md:grid-cols-[1fr_auto] md:items-end md:pb-14">
        <h1 className="titulo text-[clamp(3.5rem,11.6vw,12rem)]">
          <span className="mascara"><span>feito para</span></span>{' '}
          <span className="mascara"><span style={{ '--linha': 1 } as React.CSSProperties}>as mãos</span></span>
        </h1>
        <div className="flex max-w-xs flex-col items-start gap-6 md:pb-3">
          <p className="text-lg leading-snug">Teclados, áudio e objetos de mesa que você usa sem olhar.</p>
          <Link to="/produtos" className="tecla tecla-clara" viewTransition>Ver produtos</Link>
        </div>
      </div>
    </section>
  );
}

function Categories({ products }: { products: Product[] }) {
  const categories = useCategories();
  const [active, setActive] = useState(0);
  if (!categories.data?.length) return null;
  const photo = (id: string) => products.find(product => product.categories.some(category => category.id === id) && product.available)?.images[0];
  return (
    <section aria-labelledby="categorias" className="margem grid gap-8 py-20 lg:grid-cols-[1fr_minmax(20rem,34rem)] lg:items-center lg:py-28">
      <div>
        <h2 id="categorias" className="sr-only">Categorias</h2>
        <ul>
          {categories.data.map((category, index) => (
            <li key={category.id}>
              <Link
                to={`/produtos?categoria=${category.id}`}
                onMouseEnter={() => setActive(index)}
                onFocus={() => setActive(index)}
                className={`titulo block py-[0.08em] text-[clamp(2.75rem,8.4vw,8.5rem)] transition-colors duration-200 ${index === active ? '' : 'lg:text-[#8b8f8c]'}`}
              >
                {category.name}
              </Link>
            </li>
          ))}
        </ul>
      </div>
      <div className="relative hidden aspect-square overflow-hidden rounded-2xl bg-placa lg:block" aria-hidden="true">
        {categories.data.map((category, index) => (
          <Photo key={category.id} image={photo(category.id)} sizes="34rem" decorative
            className={`absolute inset-0 size-full transition-opacity duration-300 ${index === active ? 'opacity-100' : 'opacity-0'}`} />
        ))}
      </div>
    </section>
  );
}

function Limited({ product }: { product: Product }) {
  return (
    <section className="sobre-tinta grid bg-tinta text-papel lg:grid-cols-2">
      <div className="margem flex flex-col items-start justify-center gap-6 py-16 lg:py-28">
        <h2 className="titulo text-[clamp(3rem,7vw,7rem)]">{product.available ? 'só tem um' : 'já foi'}</h2>
        <p className="max-w-md text-lg text-nevoa">
          {product.available
            ? `${product.name}, ${formatMoney(product.price)}. Se duas pessoas comprarem no mesmo instante, uma leva e a outra fica sabendo na hora.`
            : `O ${product.name.toLowerCase()} saiu para alguém. Os outros teclados continuam aqui.`}
        </p>
        <Link to={product.available ? `/produtos/${product.id}` : '/produtos'} state={product.available ? { preview: toCard(product) } : undefined} viewTransition className="tecla tecla-clara">
          {product.available ? 'Ver o teclado' : 'Ver produtos'}
        </Link>
      </div>
      <Photo image={product.images[1] ?? product.images[0]} sizes="(min-width: 1024px) 50vw, 100vw" decorative className="aspect-square w-full" />
    </section>
  );
}

export function Home() {
  useTitle();
  const products = useQuery(productsQuery());
  const items = products.data?.items ?? [];
  const limited = items.find(product => /edição limitada/i.test(product.name));
  const shelf = items.filter(product => product !== limited && product.available).slice(0, 9);
  return (
    <>
      <Hero />
      <section aria-label="Destaques">
        {products.isError ? (
          <div className="margem"><Failure error={products.error} retry={() => void products.refetch()} title="A vitrine não abriu" /></div>
        ) : (
          <div className={`${GRID} border-t-0 lg:grid-cols-4`} aria-busy={products.isPending}>
            {products.isPending ? <><Loading /><CardSkeleton count={8} /></> : shelf.map((product, index) => {
              const big = index === 0 && shelf.length > 4;
              return (
                <div key={product.id} className={big ? 'col-span-2 lg:row-span-2' : shelf.length % 2 === 0 && index === shelf.length - 1 ? 'max-lg:hidden' : ''}>
                  <ProductCard product={toCard(product)} sizes={big ? '(min-width: 1024px) 50vw, 100vw' : '(min-width: 1024px) 25vw, 50vw'} />
                </div>
              );
            })}
          </div>
        )}
      </section>
      <Categories products={items} />
      {limited && <Limited product={limited} />}
    </>
  );
}
