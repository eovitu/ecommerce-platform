import { useQuery } from '@tanstack/react-query';
import { useSpring, useTransform } from 'motion/react';
import * as m from 'motion/react-m';
import { useEffect, useState } from 'react';
import { Link, useLocation, useParams } from 'react-router';
import { ApiError } from '@/lib/api';
import { cart, MAX_QUANTITY } from '@/lib/cart';
import { formatMoney, plural } from '@/lib/format';
import { productQuery, productsQuery, stockQuery } from '@/lib/queries';
import type { Product } from '@/lib/types';
import { useCalm } from '@/ui/media';
import { Photo } from '@/ui/photo';
import { Empty, Failure, Loading } from '@/ui/states';
import { Stepper } from '@/ui/stepper';
import { useTitle } from '@/ui/title';
import { toneOf } from '@/lib/tone';
import { Rise } from '@/ui/smooth';
import { Stars } from '@/ui/stars';
import { GRID, ProductCard, type CardProduct } from './product-card';
import { Reviews } from './reviews';
import { toCard } from './to-card';

export function ProductPage() {
  const { id = '' } = useParams();
  const { state } = useLocation() as { state?: { preview?: CardProduct } };
  const preview = state?.preview?.id === id ? state.preview : undefined;
  const { data, error, isError, refetch } = useQuery(productQuery(id));
  useTitle(data?.name ?? preview?.name ?? 'Produto');

  if (isError && !data) {
    const missing = error instanceof ApiError && (error.status === 404 || error.status === 400);
    return (
      <div className="margem pt-32 pb-10">
        {missing
          ? <Empty title="Esse produto não está mais aqui" action={<Link to="/produtos" className="tecla">Ver produtos</Link>}>Ele pode ter saído de linha ou o endereço está errado.</Empty>
          : <Failure error={error} retry={() => void refetch()} title="O produto não abriu" />}
      </div>
    );
  }
  // O que já se sabia pela lista aparece na hora; o resto chega em seguida.
  const shown = data ? toCard(data) : preview;
  const tone = shown ? toneOf(shown.name) : 'bg-placa';
  const images = data?.images ?? [preview?.image, preview?.second].filter(image => !!image);
  return (
    <>
      <div className="px-3 md:px-5">
        <div className={`relative isolate flex flex-col rounded-placa pt-24 md:rounded-[44px] lg:h-[max(44rem,calc(100svh-1.25rem))] ${tone}`}>
          {shown ? <h1 className="titulo px-4 text-center text-[clamp(3.25rem,11.5vw,12.5rem)] leading-[0.84] text-balance lg:text-nowrap">{shown.name}</h1> : <><Loading /><div className="mx-auto h-40 w-2/3" /></>}
          <Showcase key={id} images={images} ready={!!shown} />
          <div className="mt-auto grid gap-7 p-5 md:p-9 lg:grid-cols-[minmax(0,24rem)_minmax(0,25rem)] lg:items-end lg:justify-between">
            <div className="grid gap-4">
              {data ? <p className="surgir text-lg leading-snug">{data.description}</p> : <div className="h-28" />}
              {data && (
                <p className="flex flex-wrap items-center gap-x-5 gap-y-2">
                  {data.rating && (
                    <a href="#avaliacoes" className="elo flex items-center gap-2" onClick={event => { event.preventDefault(); document.getElementById('avaliacoes')?.scrollIntoView({ behavior: 'smooth' }); }}>
                      <Stars value={data.rating.average} /><span className="numero">{plural(data.rating.count, 'avaliação', 'avaliações')}</span>
                    </a>
                  )}
                  {data.categories.map(category => <Link key={category.id} className="elo" to={`/produtos?categoria=${category.id}`}>{category.name}</Link>)}
                </p>
              )}
            </div>
            {data ? <Buy product={data} /> : <div className="h-40" />}
          </div>
        </div>
      </div>
      {data && <Reviews productId={data.id} tone={tone} />}
      {data && <Related product={data} />}
    </>
  );
}

/** O produto solto na frente do nome. Inclina na direção do ponteiro e dá para trocar de foto. */
function Showcase({ images, ready }: { images: Product['images']; ready: boolean }) {
  const [current, setCurrent] = useState(0);
  const calm = useCalm();
  const px = useSpring(0, { stiffness: 90, damping: 16 });
  const py = useSpring(0, { stiffness: 90, damping: 16 });
  const rotateY = useTransform(px, [-1, 1], [-24, 24]);
  const rotateX = useTransform(py, [-1, 1], [18, -18]);
  const x = useTransform(px, [-1, 1], [-26, 26]);
  useEffect(() => {
    if (calm || !window.matchMedia('(hover: hover)').matches) return;
    const move = (event: PointerEvent) => {
      px.set((event.clientX / window.innerWidth) * 2 - 1);
      py.set((event.clientY / window.innerHeight) * 2 - 1);
    };
    window.addEventListener('pointermove', move, { passive: true });
    return () => window.removeEventListener('pointermove', move);
  }, [calm, px, py]);
  if (!ready) return <div className="mx-auto aspect-square w-[82%] lg:absolute lg:inset-0 lg:m-auto lg:h-[66svh] lg:w-auto" aria-hidden="true" />;
  return (
    <>
      <div className="relative z-10 mx-auto -mt-[9vw] aspect-square w-[86%] perspective-[1100px] lg:pointer-events-none lg:absolute lg:inset-x-0 lg:top-[25%] lg:mt-0 lg:h-[62%] lg:w-auto">
        <m.div style={{ rotateX, rotateY, x }} className="size-full">
          <div className="flutua size-full" style={{ viewTransitionName: 'foto' }}>
            <Photo key={current} image={images[current]} priority sizes="(min-width: 1024px) 66vh, 86vw" className="surgir size-full" />
          </div>
        </m.div>
      </div>
      {images.length > 1 && (
        <div className="z-20 flex justify-center gap-2 lg:absolute lg:top-1/2 lg:right-9 lg:flex-col">
          {images.map((image, index) => (
            <button key={image.url} type="button" aria-label={`Foto ${index + 1} de ${images.length}`} aria-current={index === current} onClick={() => setCurrent(index)}
              className={`size-16 rounded-tecla p-1.5 transition-colors ${index === current ? 'bg-white' : 'bg-white/35 hover:bg-white/70'}`}>
              <Photo image={image} sizes="64px" decorative className="size-full" />
            </button>
          ))}
        </div>
      )}
    </>
  );
}

function Buy({ product }: { product: Product }) {
  const [quantity, setQuantity] = useState(1);
  const [added, setAdded] = useState(false);
  const stock = useQuery(stockQuery(product.id));
  // O estoque responde na hora; se ele estiver fora do ar, vale o que o catálogo sabe.
  const level = stock.data ?? (product.available ? 'IN_STOCK' : 'OUT_OF_STOCK');
  useEffect(() => {
    if (!added) return;
    const timer = setTimeout(() => setAdded(false), 2500);
    return () => clearTimeout(timer);
  }, [added]);
  const add = () => {
    cart.add({ productId: product.id, name: product.name, price: product.price, image: product.images[0] }, quantity);
    setAdded(true);
    setQuantity(1);
  };
  const soldOut = level === 'OUT_OF_STOCK';
  return (
    // No celular os blocos viram filhos diretos da coluna: o preço sobe e a barra de compra fica presa embaixo.
    <div className="grid gap-5 max-lg:contents">
      <div className="flex items-end justify-between gap-4 max-lg:-order-1">
        <p className="numero titulo text-4xl">{formatMoney(product.price)}</p>
        <p className={level === 'LOW_STOCK' ? 'font-semibold' : ''}>
          {{ IN_STOCK: 'Em estoque', LOW_STOCK: 'Últimas unidades', OUT_OF_STOCK: 'Esgotado' }[level]}
        </p>
      </div>
      <div className="flex items-center gap-4 max-lg:sticky max-lg:bottom-3 max-lg:z-20 max-lg:-mx-2 max-lg:mb-1 max-lg:rounded-full max-lg:bg-white max-lg:p-1.5 max-lg:shadow-[0_10px_30px_rgb(18_18_18/0.18)]">
        {!soldOut && <Stepper value={quantity} max={MAX_QUANTITY} label={product.name} onChange={setQuantity} />}
        <button type="button" className="tecla flex-1 whitespace-nowrap max-lg:px-3 max-lg:text-[0.95rem]" disabled={soldOut} onClick={add}>{soldOut ? 'Esgotado' : 'Adicionar ao carrinho'}</button>
      </div>
      <p role="status" className="min-h-6">
        {added && <span className="surgir">Adicionado. <button type="button" className="elo" onClick={() => window.dispatchEvent(new Event('tatil:carrinho'))}>Ver carrinho</button></span>}
      </p>
    </div>
  );
}

function Related({ product }: { product: Product }) {
  const others = useQuery(productsQuery(product.categories[0]?.id));
  const same = others.data?.items ?? [];
  // Categoria pequena não enche a linha: o resto vem da loja toda.
  const all = useQuery({ ...productsQuery(), enabled: !!others.data && same.length < 5 });
  const items = [...same, ...(all.data?.items ?? []).filter(other => !same.some(item => item.id === other.id))]
    .filter(other => other.id !== product.id && other.available).slice(0, 4);
  if (items.length < 2) return null;
  return (
    <section aria-labelledby="junto" className="margem pt-24 pb-24 lg:pt-36 lg:pb-32">
      <Rise><h2 id="junto" className="titulo pb-10 text-[clamp(2.5rem,6vw,6.25rem)]">Combina na mesa</h2></Rise>
      <div className={`${GRID} lg:grid-cols-4`}>
        {items.slice(0, items.length < 4 ? 2 : 4).map((other, index) => <Rise key={other.id} index={index}><ProductCard product={toCard(other)} sizes="(min-width: 1024px) 25vw, 50vw" /></Rise>)}
      </div>
    </section>
  );
}
