import * as m from 'motion/react-m';
import { useEffect, useRef, type CSSProperties, type ReactNode } from 'react';
import type { Order } from '@/lib/types';
import { useCalm, useMedia } from '@/ui/media';
import { Photo } from '@/ui/photo';

/** banco: esperando a resposta. tarde e vencido são os dois fins de quem demorou mais que a reserva. */
export type Verdict = 'banco' | 'aprovado' | 'recusado' | 'atrasado' | 'tarde' | 'vencido';

const LOOK: Record<Verdict, { flood: string; dark?: boolean; seal: string; mark: string }> = {
  banco: { flood: 'bg-tinta', dark: true, seal: '#ffffff', mark: '#121212' },
  aprovado: { flood: 'bg-aprovado', seal: '#121212', mark: '#3ddc7f' },
  recusado: { flood: 'bg-recusado', dark: true, seal: '#ffffff', mark: '#dc2f22' },
  atrasado: { flood: 'bg-sol', seal: '#121212', mark: '#f7cb4d' },
  tarde: { flood: 'bg-sol', seal: '#121212', mark: '#f7cb4d' },
  vencido: { flood: 'bg-lilas', seal: '#121212', mark: '#d3c5f4' },
};

const POINTS = 96;
/** Todos os contornos têm os mesmos pontos, então um vira o outro sem emenda. */
function outline(radius: (angle: number) => number) {
  return `${Array.from({ length: POINTS }, (_, index) => {
    const angle = (index / POINTS) * Math.PI * 2;
    return `${index ? 'L' : 'M'}${(Math.cos(angle) * radius(angle)).toFixed(2)},${(Math.sin(angle) * radius(angle)).toFixed(2)}`;
  }).join(' ')} Z`;
}
const EIGHTH = Math.PI / 4;
const CIRCLE = outline(() => 94);
const SEAL: Record<Verdict, string> = {
  banco: outline(angle => 92 + 6 * Math.cos(6 * angle)),
  aprovado: outline(angle => 93 + 7 * Math.cos(12 * angle)),
  // A placa de pare: oito lados.
  recusado: outline(angle => 92 / Math.cos(((angle + EIGHTH / 2) % EIGHTH) - EIGHTH / 2)),
  atrasado: CIRCLE,
  tarde: CIRCLE,
  vencido: CIRCLE,
};

const SPRING = { type: 'spring', stiffness: 260, damping: 17 } as const;

function Mark({ kind, calm }: { kind: Verdict; calm: boolean }) {
  const line = { stroke: LOOK[kind].mark, strokeWidth: 15, strokeLinecap: 'round', strokeLinejoin: 'round', fill: 'none' } as const;
  if (kind === 'banco') {
    return [-34, 0, 34].map((x, index) => (
      <m.circle key={x} cx={x} r={10} fill={LOOK.banco.mark} animate={calm ? {} : { cy: [0, -20, 0] }} transition={{ duration: 0.7, repeat: Infinity, delay: index * 0.12, ease: 'easeInOut' }} />
    ));
  }
  if (kind === 'aprovado') {
    return <m.path d="M-40 4 L-12 33 L43 -29" {...line} initial={calm ? false : { pathLength: 0, opacity: 0 }} animate={{ pathLength: 1, opacity: 1 }} transition={{ pathLength: { delay: 0.45, duration: 0.45, ease: [0.6, 0, 0.2, 1] }, opacity: { delay: 0.45, duration: 0.01 } }} />;
  }
  if (kind === 'recusado') {
    // Cada risco cai de cima, um depois do outro. O tremor da tela acompanha as duas batidas.
    return ['M-31 -31 L31 31', 'M31 -31 L-31 31'].map((d, index) => (
      <m.g key={d} initial={calm ? false : { scale: 4.5, opacity: 0 }} animate={{ scale: 1, opacity: 1 }} transition={{ delay: 0.38 + index * 0.2, duration: 0.17, ease: 'easeIn' }}>
        <path d={d} {...line} />
      </m.g>
    ));
  }
  const stopped = kind !== 'atrasado';
  // Os ponteiros correm, cansam e passam a se arrastar.
  const spin = (turns: number) => (calm || stopped ? {} : { rotate: [0, turns * 300, turns * 345, turns * 360] });
  const pace = { duration: 9, times: [0, 0.16, 0.5, 1], repeat: Infinity, ease: 'easeOut' as const };
  return (
    <>
      {[0, 90, 180, 270].map(turn => <path key={turn} d="M0 -76 L0 -70" {...line} strokeWidth={8} transform={`rotate(${turn})`} />)}
      {/* O círculo invisível centra a caixa do grupo no eixo do relógio. */}
      <m.g animate={spin(1)} transition={pace}><circle r={58} fill="none" /><path d="M0 0 L30 16" {...line} /></m.g>
      <m.g animate={spin(4)} transition={pace}><circle r={58} fill="none" /><path d="M0 0 L0 -50" {...line} strokeWidth={11} /></m.g>
    </>
  );
}

function Seal({ kind, calm }: { kind: Verdict; calm: boolean }) {
  return (
    <svg viewBox="-110 -110 220 220" aria-hidden="true" className="w-[clamp(9.5rem,23vh,15rem)] overflow-visible">
      {kind !== 'banco' && !calm && (
        <m.circle key={`${kind}-onda`} r={94} fill="none" stroke={LOOK[kind].seal} initial={{ scale: 0.9, opacity: 0.55, strokeWidth: 16 }} animate={{ scale: 2.5, opacity: 0, strokeWidth: 1 }} transition={{ delay: kind === 'recusado' ? 0.72 : 0.5, duration: 0.95, ease: 'easeOut' }} />
      )}
      <m.g
        initial={calm ? false : { scale: 0 }}
        animate={{ scale: 1, rotate: kind === 'banco' && !calm ? 360 : 0 }}
        transition={{ scale: SPRING, rotate: kind === 'banco' ? { duration: 7, repeat: Infinity, ease: 'linear' } : SPRING }}
      >
        <m.path initial={false} animate={{ d: SEAL[kind], fill: LOOK[kind].seal }} transition={{ duration: calm ? 0 : 0.45, ease: [0.3, 1.4, 0.5, 1] }} />
      </m.g>
      <Mark key={kind} kind={kind} calm={calm} />
    </svg>
  );
}

const BITS = ['bg-limao', 'bg-sol', 'bg-white', 'bg-tinta', 'bg-coral', 'bg-lilas', 'bg-ceu'];
const SHAPES = ['rounded-full', 'rounded-tr-full', 'rounded-[3px]', 'h-2.5! rounded-full', 'rounded-t-full'];

/** Papel picado com as formas da marca. Sobe do selo, abre e cai. */
function Burst() {
  return Array.from({ length: 34 }, (_, index) => {
    const angle = (index / 34) * Math.PI * 2;
    const reach = 22 + ((index * 7) % 5) * 7;
    const x = Math.cos(angle) * reach;
    const y = Math.sin(angle) * reach * 0.8 - 16;
    return (
      <m.span
        key={index}
        className={`absolute top-[38%] left-1/2 size-5 md:size-7 ${BITS[index % BITS.length]} ${SHAPES[index % SHAPES.length]}`}
        initial={{ x: 0, y: 0, scale: 0 }}
        animate={{ x: ['0vw', `${x}vw`, `${x * 1.25}vw`], y: ['0vh', `${y}vh`, '85vh'], scale: [0, 1, 1], rotate: [0, index * 47, index * 47 + 420] }}
        transition={{ delay: 0.5, duration: 2.5 + (index % 4) * 0.35, times: [0, 0.24, 1], ease: ['easeOut', 'easeIn'] }}
      />
    );
  });
}

/** Centro de cada produto em % da tela. No celular (mx, my) eles vão para os cantos, longe do texto. */
const AROUND = [{ x: 13, y: 30, mx: 14, my: 17 }, { x: 87, y: 33, mx: 87, my: 20 }, { x: 16, y: 79, mx: 15, my: 91 }, { x: 85, y: 80, mx: 86, my: 90 }];
const FLOOR = [{ x: 9, turn: -24 }, { x: 91, turn: 19 }, { x: 27, turn: 13 }, { x: 74, turn: -12 }];

/** Os produtos do pedido reagem ao resultado: saltam do selo, despencam ou ficam dando voltas. */
function Bought({ kind, items, calm }: { kind: Verdict; items: Order['items']; calm: boolean }) {
  const wide = useMedia('(min-width: 768px)');
  const shown = items.filter(item => item.imageUrl).slice(0, 4);
  return shown.map((item, index) => {
    const photo = <Photo image={{ url: item.imageUrl!, alt: '' }} sizes="(min-width: 768px) 18vw, 36vw" decorative priority className="size-full" />;
    const size = 'aspect-square w-[34vw] md:w-[17vw]';
    if (kind === 'recusado') {
      const { x, turn } = FLOOR[index]!;
      return (
        <m.div key={item.productId} className={`absolute -bottom-[4vw] -translate-x-1/2 ${size}`} style={{ left: `${x}%` }}
          initial={calm ? false : { y: '-115vh', rotate: turn * 7 }} animate={{ y: ['-115vh', '0vh', '-7vh', '0vh', '-1.5vh', '0vh'], rotate: turn }}
          transition={{ delay: 0.62 + index * 0.09, duration: 1.15, times: [0, 0.42, 0.6, 0.78, 0.89, 1], ease: ['easeIn', 'easeOut', 'easeIn', 'easeOut', 'easeIn'], rotate: { delay: 0.62 + index * 0.09, duration: 0.95 } }}>
          {photo}
        </m.div>
      );
    }
    if (kind === 'atrasado' && !calm && wide) {
      return <div key={item.productId} className={`volta ${size}`} style={{ '--parte': index / shown.length } as CSSProperties}><div className="flutua size-full">{photo}</div></div>;
    }
    const spot = AROUND[index]!;
    const { x, y } = wide ? spot : { x: spot.mx, y: spot.my };
    return (
      <div key={item.productId} className={`absolute -translate-1/2 ${size}`} style={{ left: `${x}%`, top: `${y}%` }}>
        <m.div className="size-full" initial={calm ? false : { x: `${50 - x}vw`, y: `${38 - y}vh`, scale: 0, rotate: index % 2 ? 200 : -200 }} animate={{ x: 0, y: 0, scale: 1, rotate: index % 2 ? 9 : -9 }}
          transition={{ delay: 0.62 + index * 0.07, type: 'spring', stiffness: 85, damping: 12 }}>
          <div className="flutua size-full" style={{ '--atraso': `${index * -1.3}s` } as CSSProperties}>{photo}</div>
        </m.div>
      </div>
    );
  });
}

interface Props {
  kind: Verdict;
  title: string;
  children: ReactNode;
  actions?: ReactNode;
  items: Order['items'];
  /** De onde a cor nasce, em pixels da tela. Sem isso ela abre do selo. */
  origin?: { x: number; y: number };
  /** Passou pela espera do banco: a cor nova cobre a tela preta, e não o papel. */
  waited: boolean;
}

export function PaymentStage({ kind, title, children, actions, items, origin, waited }: Props) {
  const calm = useCalm();
  const heading = useRef<HTMLHeadingElement>(null);
  const { flood, dark } = LOOK[kind];
  const from = kind === 'banco' && origin ? `${origin.x}px ${origin.y}px` : '50% 38%';
  useEffect(() => heading.current?.focus({ preventScroll: true }), [kind]);
  return (
    <m.section
      className={`relative isolate flex min-h-svh flex-col items-center justify-center overflow-clip px-4 pt-28 pb-16 text-center ${dark ? 'sobre-tinta text-white' : ''} ${waited && kind !== 'banco' ? 'bg-tinta' : ''}`}
      animate={{ x: kind === 'recusado' && !calm ? [0, -16, 11, -5, 0, 22, -17, 10, -5, 0] : 0 }}
      transition={{ delay: 0.53, duration: 0.55 }}
    >
      <m.div key={kind} aria-hidden="true" className={`absolute -inset-x-8 inset-y-0 -z-20 ${flood}`} initial={calm ? false : { clipPath: `circle(0% at ${from})` }} animate={{ clipPath: `circle(150% at ${from})` }} transition={{ duration: 0.85, ease: [0.7, 0, 0.2, 1] }} />
      <div key={`${kind}-pecas`} aria-hidden="true" className="absolute inset-0 -z-10 overflow-clip">
        {kind === 'aprovado' && !calm && <Burst />}
        {kind !== 'banco' && <Bought kind={kind} items={items} calm={calm} />}
      </div>
      <Seal kind={kind} calm={calm} />
      <div key={`${kind}-texto`} role="status" className="mt-8">
        <h1 ref={heading} tabIndex={-1} className="titulo mx-auto max-w-[11ch] text-[clamp(2.9rem,8.2vw,7.5rem)] outline-none">
          {title.split(' ').map((word, index) => (
            <span key={index}><span className="mascara -mx-[0.06em] inline-block! px-[0.06em] align-bottom"><span style={{ '--linha': (kind === 'banco' ? 2 : 9) + index * 1.4 } as CSSProperties}>{word}</span></span>{' '}</span>
          ))}
        </h1>
        <div className="chegar mx-auto mt-5 max-w-[27rem] text-lg leading-snug">{children}</div>
      </div>
      {actions && <div key={`${kind}-acoes`} className="chegar chegar-depois mt-8 flex flex-wrap items-center justify-center gap-3">{actions}</div>}
    </m.section>
  );
}
