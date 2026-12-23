import { API_ORIGIN } from '@/lib/api';
import type { ProductImage } from '@/lib/types';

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
}

export function Photo({ image, sizes, priority, className = '', decorative }: Props) {
  if (!image) {
    return <span className={`grid place-items-center text-sm text-grafite ${className}`} aria-hidden={decorative}>sem foto</span>;
  }
  const url = absolute(image.url);
  const srcSet = VARIANT.test(url) ? WIDTHS.map(width => `${url.replace(VARIANT, `-${width}.$2`)} ${width}w`).join(', ') : undefined;
  return (
    <img
      src={url}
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
