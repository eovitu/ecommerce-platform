import { useEffect, useEffectEvent, useRef } from 'react';
import { API_ORIGIN } from '@/lib/api';
import type { ProductImage } from '@/lib/types';

/** Largura das fotos na grade de produtos. */
export const CARD_SIZES = '(min-width: 1280px) 25vw, (min-width: 1024px) 36vw, 50vw';
const WIDTHS = [400, 800, 1600];
const absolute = (url: string) => (url.startsWith('/') ? API_ORIGIN + url : url);
const VARIANT = /-(400|800|1600)\.(jpg|webp)$/;

interface Props {
  image?: ProductImage | null;
  sizes: string;
  /** Só para a foto principal da tela: baixa antes das outras. */
  priority?: boolean;
  className?: string;
  /** Quando o nome do produto já está ao lado, repetir a foto no leitor de tela só atrapalha. */
  decorative?: boolean;
  /** Chamado quando a foto já pode ser pintada inteira, ou quando não vai chegar. */
  onReady?(): void;
}

/** Endereço e larguras de uma foto. A tela de carregamento usa os mesmos, para acertar o arquivo do cache. */
export function sources(address: string) {
  const src = absolute(address);
  return { src, srcSet: VARIANT.test(src) ? WIDTHS.map(width => `${src.replace(VARIANT, `-${width}.$2`)} ${width}w`).join(', ') : undefined };
}

export function Photo({ image, sizes, priority, className = '', decorative, onReady }: Props) {
  const element = useRef<HTMLImageElement>(null);
  const ready = useEffectEvent(() => onReady?.());
  const source = image?.url;
  useEffect(() => {
    let current = true;
    const done = () => { if (current) ready(); };
    if (element.current) element.current.decode().then(done, done);
    else done();
    return () => { current = false; };
  }, [source]);
  if (!image) {
    return <span className={`grid place-items-center text-sm text-grafite ${className}`} aria-hidden={decorative}>sem foto</span>;
  }
  const { src, srcSet } = sources(image.url);
  return (
    <img
      ref={element}
      src={src}
      srcSet={srcSet}
      sizes={sizes}
      alt={decorative ? '' : image.alt}
      width={800}
      height={800}
      loading={priority ? 'eager' : 'lazy'}
      fetchPriority={priority ? 'high' : 'auto'}
      decoding="async"
      className={`object-contain ${className}`}
    />
  );
}
