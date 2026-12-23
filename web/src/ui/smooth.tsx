import { ReactLenis, useLenis } from 'lenis/react';
import 'lenis/dist/lenis.css';
import { useScroll, useSpring } from 'motion/react';
import * as m from 'motion/react-m';
import { useLayoutEffect, type ReactNode } from 'react';
import { useLocation } from 'react-router';
import { useCalm } from './media';

/** Rolagem com desaceleração longa. No toque continua a do aparelho, que já é suave. */
export function SmoothScroll() {
  return useCalm() ? null : <><ReactLenis root options={{ lerp: 0.075, wheelMultiplier: 0.95, allowNestedScroll: true }} /><Settle /></>;
}

/** O embalo de uma página não pode continuar na seguinte. */
function Settle() {
  const { key } = useLocation();
  const lenis = useLenis();
  useLayoutEffect(() => {
    lenis?.stop();
    lenis?.start();
  }, [key, lenis]);
  return null;
}

/** Progresso da rolagem amortecido: um passo seco da roda vira um movimento contínuo. */
export function useGlide(options: Parameters<typeof useScroll>[0]) {
  return useSpring(useScroll(options).scrollYProgress, { stiffness: 140, damping: 26, restDelta: 0.0002 });
}

/** Aparece subindo devagar quando entra na tela, uma vez só. */
export function Rise({ children, className, index = 0 }: { children: ReactNode; className?: string; index?: number }) {
  if (useCalm()) return <div className={className}>{children}</div>;
  return (
    <m.div
      className={className}
      initial={{ opacity: 0, y: 44 }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, margin: '0px 0px -8% 0px' }}
      transition={{ duration: 1.2, delay: index * 0.09, ease: [0.16, 1, 0.3, 1] }}
    >
      {children}
    </m.div>
  );
}
