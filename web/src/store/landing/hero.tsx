import { useTransform, type MotionValue } from 'motion/react';
import * as m from 'motion/react-m';
import { useEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import type { Product } from '@/lib/types';
import { ArrowLink } from '@/ui/arrow';
import { useMedia } from '@/ui/media';
import { Photo } from '@/ui/photo';
import { useGlide } from '@/ui/smooth';

const clamp = (value: number) => Math.min(1, Math.max(0, value));
/** Quanto do trecho [from, to] já passou, com entrada e saída suaves. */
const span = (value: number, from: number, to: number) => {
  const t = clamp((value - from) / (to - from));
  return t * t * (3 - 2 * t);
};
const mix = (a: number, b: number, t: number) => a + (b - a) * t;

const WIDE_SCREEN = '(min-width: 768px)';

interface Tile { at: [col: number, row: number, cols: number, rows: number]; look: string; holds?: number }
/** O mosaico: coluna, linha, largura e altura em casas da grade. `holds` diz qual produto mora ali. */
const WIDE: Tile[] = [
  { at: [0, 0, 2, 2], look: 'rounded-full bg-ceu', holds: 0 },
  { at: [2, 0, 1, 1], look: 'rounded-tl-full bg-limao' },
  { at: [2, 1, 1, 1], look: 'bg-coral', holds: 1 },
  { at: [3, 0, 2, 2], look: 'bg-sol', holds: 2 },
  { at: [5, 0, 1, 1], look: 'rounded-full bg-lilas', holds: 3 },
  { at: [5, 1, 1, 1], look: 'bg-tinta [clip-path:polygon(0_100%,100%_0,100%_100%)]' },
  { at: [6, 0, 2, 1], look: 'bg-limao', holds: 4 },
  { at: [6, 1, 1, 1], look: 'rounded-br-full bg-coral', holds: 5 },
  { at: [7, 1, 1, 1], look: 'bg-salvia', holds: 6 },
];
const TALL: Tile[] = [
  { at: [0, 0, 2, 2], look: 'rounded-full bg-ceu', holds: 0 },
  { at: [2, 0, 2, 1], look: 'bg-limao', holds: 4 },
  { at: [2, 1, 1, 1], look: 'bg-coral', holds: 1 },
  { at: [3, 1, 1, 1], look: 'rounded-tr-full bg-lilas', holds: 3 },
  { at: [0, 2, 1, 1], look: 'bg-tinta [clip-path:polygon(0_0,100%_100%,0_100%)]' },
  { at: [1, 2, 1, 1], look: 'rounded-br-full bg-salvia', holds: 5 },
  { at: [2, 2, 2, 1], look: 'bg-sol', holds: 2 },
];

const sizesOf = (tile: Tile, wide: boolean) => (wide ? '34vh' : tile.holds === 0 || tile.holds === 4 ? '42vw' : '36vw');

/** As fotos do mosaico, no tamanho em que ele vai pedir. */
export function heroPhotos(products: Product[]) {
  const wide = window.matchMedia(WIDE_SCREEN).matches;
  return (wide ? WIDE : TALL).flatMap(tile => {
    const image = tile.holds === undefined ? undefined : products[tile.holds]?.images[0];
    return image ? [{ url: image.url, sizes: sizesOf(tile, wide) }] : [];
  });
}

interface Stage { w: number; h: number }
function useStage() {
  const ref = useRef<HTMLDivElement>(null);
  const [stage, setStage] = useState<Stage | null>(null);
  useEffect(() => {
    const element = ref.current;
    if (!element) return;
    const observer = new ResizeObserver(([entry]) => entry && setStage({ w: entry.contentRect.width, h: entry.contentRect.height }));
    observer.observe(element);
    return () => observer.disconnect();
  }, []);
  return [ref, stage] as const;
}

function boxOf({ at: [col, row, cols, rows] }: Tile, stage: Stage, wide: boolean) {
  const [columns, lines] = wide ? [8, 2] : [4, 3];
  const w = stage.w / columns;
  const h = Math.min(w, stage.h * (wide ? 0.225 : 0.15));
  return { x: col * w, y: stage.h - (lines - row) * h, w: cols * w, h: rows * h };
}

const STATEMENT = 'Cada objeto daqui foi escolhido pelo toque, pelo som e pelo peso na mão.';

export function Hero({ products, calm }: { products: Product[]; calm: boolean }) {
  const section = useRef<HTMLElement>(null);
  const [stageRef, stage] = useStage();
  const wide = useMedia(WIDE_SCREEN);
  const p = useGlide({ target: section, offset: ['start start', 'end end'] });
  const tiles = wide ? WIDE : TALL;
  const bodies = tiles.filter(tile => tile.holds !== undefined);

  const titleY = useTransform(p, [0, 0.16], [0, -140]);
  const titleOpacity = useTransform(p, [0.02, 0.13], [1, 0]);
  const statementOpacity = useTransform(p, [0.13, 0.17], [0, 1]);
  // A próxima seção sobe por cima: esta recua e perde o foco.
  const leaveScale = useTransform(p, [0.72, 1], [1, 0.9]);
  const leaveBlur = useTransform(p, [0.72, 1], ['blur(0px)', 'blur(14px)']);

  return (
    <section ref={section} className={calm ? 'relative' : 'relative h-[420vh]'}>
      <m.div
        ref={stageRef}
        style={calm ? undefined : { scale: leaveScale, filter: leaveBlur }}
        className={`grade overflow-clip ${calm ? 'relative h-dvh min-h-[40rem]' : 'sticky top-0 h-svh min-h-[36rem]'}`}
      >
        <m.div style={calm ? undefined : { y: titleY, opacity: titleOpacity }} className="margem relative z-10 grid gap-6 pt-28 md:grid-cols-[2.3fr_1fr] md:items-end md:pt-[18svh]">
          <h1 className="titulo text-[clamp(3.1rem,8vw,9.25rem)]">
            <span className="mascara"><span>Coisas boas de</span></span>{' '}
            <span className="mascara [--linha:1]"><span>tocar e de ouvir</span></span>
          </h1>
          <div className="grid gap-6 md:pb-2">
            <p className="mascara max-w-[26rem] text-lg leading-snug [--linha:3]"><span>Fones, teclados, microfones e luz de mesa. Poucos objetos, os que valem o lugar que ocupam.</span></p>
            <ArrowLink to="/produtos">Ver a coleção</ArrowLink>
          </div>
        </m.div>

        {stage && tiles.map((tile, index) => <Shape key={index} tile={tile} index={index} p={p} stage={stage} wide={wide} />)}
        {!calm && (
          <m.p style={{ opacity: statementOpacity }} className="titulo absolute inset-0 m-auto h-fit w-[min(78vw,50rem)] text-center text-[clamp(1.9rem,4.1vw,4.25rem)] leading-[1.04] text-balance">
            <Words p={p} text={STATEMENT} />
          </m.p>
        )}
        {stage && bodies.map((tile, index) => {
          const product = products[tile.holds ?? 0];
          return product && <Body key={product.id} product={product} tile={tile} index={index} total={bodies.length} p={p} stage={stage} wide={wide} />;
        })}
      </m.div>
      {calm && <p className="titulo margem py-24 text-[clamp(1.9rem,4.1vw,4.25rem)] md:max-w-[60rem]">{STATEMENT}</p>}
    </section>
  );
}

interface PieceProps { tile: Tile; index: number; p: MotionValue<number>; stage: Stage; wide: boolean }

function Shape({ tile, index, p, stage, wide }: PieceProps) {
  const box = boxOf(tile, stage, wide);
  const start = 0.015 + ((index * 5) % 9) * 0.009;
  const fall = (value: number) => clamp((value - start) / 0.15) ** 2;
  const y = useTransform(p, value => box.y + fall(value) * (stage.h - box.y + box.h * 0.4));
  const rotate = useTransform(p, value => fall(value) * (index % 2 ? 38 : -30));
  return (
    <m.div className="absolute top-0 left-0 will-change-transform" style={{ x: box.x, y, rotate, width: box.w, height: box.h }}>
      <div className={`brota size-full ${tile.look}`} style={{ '--i': index } as CSSProperties} />
    </m.div>
  );
}

function Body({ product, tile, index, total, p, stage, wide }: PieceProps & { product: Product; total: number }) {
  const [ready, setReady] = useState(false);
  const box = boxOf(tile, stage, wide);
  const size = Math.min(stage.w, stage.h) * (wide ? 0.34 : 0.42);
  // Em casa o produto passa um pouco da borda da peça; na peça deitada, quem manda é a largura.
  const home = {
    x: box.x + box.w / 2,
    y: box.y + box.h / 2,
    scale: (box.w > box.h * 1.5 ? box.w * 0.8 : Math.min(box.w, box.h) * 1.02) / size,
  };
  const state = (value: number) => {
    const free = span(value, 0.03 + index * 0.012, 0.24 + index * 0.012);
    const away = span(value, 0.62, 0.95);
    const angle = (index / total) * Math.PI * 2 + Math.PI * 0.75 + value * 4.6;
    const near = (Math.sin(angle) + 1) / 2;
    const reach = 1 + away * 0.75;
    return {
      x: mix(home.x, stage.w / 2 + Math.cos(angle) * stage.w * (wide ? 0.4 : 0.36) * reach, free),
      y: mix(home.y, stage.h / 2 + Math.sin(angle) * stage.h * (wide ? 0.36 : 0.35) * reach, free),
      scale: mix(home.scale, mix(0.55, 0.95, near) + away * 0.4, free),
      rotate: Math.sin(angle) * 16 * free,
    };
  };
  const x = useTransform(p, value => state(value).x - size / 2);
  const y = useTransform(p, value => state(value).y - size / 2);
  const scale = useTransform(p, value => state(value).scale);
  const rotate = useTransform(p, value => state(value).rotate);
  return (
    <m.div className="pointer-events-none absolute top-0 left-0 z-10 will-change-transform" style={{ x, y, scale, rotate, width: size, height: size }}>
      {/* Até a foto estar decodificada fica só a forma colorida; depois ela entra animada. */}
      <div className={`size-full ${ready ? 'brota' : 'opacity-0'}`} style={{ '--i': index + 5 } as CSSProperties}>
        <Float index={index}><Photo image={product.images[0]} sizes={sizesOf(tile, wide)} decorative priority onReady={() => setReady(true)} className="size-full" /></Float>
      </div>
    </m.div>
  );
}

export function Float({ index, children }: { index: number; children: ReactNode }) {
  return <span className="flutua block size-full" style={{ '--tempo': `${3.6 + (index % 4) * 0.7}s`, '--atraso': `${-index * 1.3}s` } as CSSProperties}>{children}</span>;
}

function Words({ p, text }: { p: MotionValue<number>; text: string }) {
  const words = text.split(' ');
  return words.map((word, index) => <Word key={index} p={p} at={0.18 + (index / words.length) * 0.3}>{word}</Word>);
}
function Word({ p, at, children }: { p: MotionValue<number>; at: number; children: string }) {
  const opacity = useTransform(p, [at, at + 0.05], [0.12, 1]);
  return <><m.span style={{ opacity }}>{children}</m.span>{' '}</>;
}
