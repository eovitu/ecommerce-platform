import { useTransform } from 'motion/react';
import * as m from 'motion/react-m';
import { useRef } from 'react';
import { Link } from 'react-router';
import { formatMoney } from '@/lib/format';
import { toneOf } from '@/lib/tone';
import type { Product } from '@/lib/types';
import { Photo } from '@/ui/photo';
import { useGlide } from '@/ui/smooth';

/** A foto sobe como um cartão por cima da abertura e toma a tela inteira. */
export function Listen({ product, calm }: { product?: Product; calm: boolean }) {
  const ref = useRef<HTMLElement>(null);
  const p = useGlide({ target: ref, offset: ['start end', 'end end'] });
  const clipPath = useTransform(p, [0.08, 0.5], ['inset(0% 9% 0% 9% round 48px)', 'inset(0% 0% 0% 0% round 0px)']);
  const zoom = useTransform(p, [0, 1], [1.3, 1]);
  const left = useTransform(p, [0.4, 0.72], ['-60%', '0%']);
  const right = useTransform(p, [0.4, 0.72], ['60%', '0%']);
  const shown = useTransform(p, [0.42, 0.62], [0, 1]);
  const pill = useTransform(p, [0.68, 0.84], [0, 1]);
  const still = <T,>(value: T) => (calm ? undefined : value);
  return (
    <section ref={ref} className={`relative z-20 ${calm ? '' : '-mt-[100svh] h-[210svh]'}`}>
      <m.div style={still({ clipPath })} className={`sobre-tinta overflow-clip bg-[#070b07] text-white ${calm ? 'relative h-svh' : 'sticky top-0 h-svh'}`}>
        <m.picture style={still({ scale: zoom })} className="absolute inset-0 block origin-[60%_40%]">
          <source media="(max-width: 767px)" srcSet="/foto/ouvir-alta-800.webp" />
          <img src="/foto/ouvir-1600.webp" srcSet="/foto/ouvir-1000.webp 1000w, /foto/ouvir-1600.webp 1600w, /foto/ouvir-2400.webp 2400w" sizes="100vw" alt="Homem de boné e camisa xadrez ouvindo música em um fone de ouvido, apoiado em uma cadeira" loading="lazy" className="size-full object-cover object-[50%_18%]" />
        </m.picture>
        <div className="absolute inset-0 bg-linear-to-t from-[#070b07]/90 via-transparent to-transparent" />
        <h2 className="titulo margem absolute inset-x-0 bottom-[16svh] flex flex-wrap justify-between gap-x-10 text-[clamp(2.75rem,7.4vw,8.25rem)] md:bottom-[9svh]">
          <m.span style={still({ x: left, opacity: shown })} className="block">Coloque o fone.</m.span>{' '}
          <m.span style={still({ x: right, opacity: shown })} className="block">O resto espera.</m.span>
        </h2>
        {product && (
          <m.div style={still({ scale: pill })} className="absolute top-[24svh] left-[clamp(1rem,8vw,9rem)] origin-bottom-left max-md:top-auto max-md:bottom-6">
            <Link to={`/produtos/${product.id}`} className="flex items-center gap-4 rounded-full bg-white py-2 pr-7 pl-2 text-tinta transition-transform hover:scale-[1.03]">
              <span className={`size-14 rounded-full ${toneOf(product.name)}`}><Photo image={product.images[0]} sizes="56px" decorative className="size-full p-1" /></span>
              <span className="leading-tight"><span className="block font-medium">{product.name}</span><span className="numero text-grafite">{formatMoney(product.price)}</span></span>
            </Link>
          </m.div>
        )}
      </m.div>
    </section>
  );
}
