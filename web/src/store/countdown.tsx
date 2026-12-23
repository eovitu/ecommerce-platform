import { useEffect, useRef, useState } from 'react';
import { Digits } from '@/ui/digits';

/** Diferença entre o relógio do servidor e o deste aparelho, medida quando a resposta chegou. */
export const clockOffset = (serverTime: string, receivedAt: number) => new Date(serverTime).getTime() - receivedAt;

export const formatLeft = (ms: number) => {
  const seconds = Math.max(0, Math.ceil(ms / 1000));
  return `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`;
};
const MARKS = [300, 120, 30];
const spoken = (seconds: number) => (seconds >= 60 ? `${seconds / 60} minutos` : `${seconds} segundos`);

export function Countdown({ expiresAt, createdAt, offset, onEnd }: { expiresAt: string; createdAt: string; offset: number; onEnd(): void }) {
  const end = new Date(expiresAt).getTime();
  const total = end - new Date(createdAt).getTime();
  const [left, setLeft] = useState(() => end - (Date.now() + offset));
  const [announced, setAnnounced] = useState('');
  const finished = useRef(false);
  const onEndRef = useRef(onEnd);
  useEffect(() => { onEndRef.current = onEnd; });

  useEffect(() => {
    let before = Infinity;
    const tick = () => {
      const now = end - (Date.now() + offset);
      setLeft(now);
      const seconds = Math.ceil(now / 1000);
      const mark = MARKS.find(value => before > value && seconds <= value);
      if (mark && before !== Infinity) setAnnounced(`Faltam ${spoken(mark)} para a reserva acabar.`);
      before = seconds;
      if (now <= 0 && !finished.current) {
        finished.current = true;
        onEndRef.current();
      }
    };
    tick();
    const timer = setInterval(tick, 250);
    return () => clearInterval(timer);
  }, [end, offset]);

  const text = formatLeft(left);
  return (
    <div className={left <= 120_000 ? 'text-esc' : ''}>
      <p className="mb-1 text-lg text-tinta">Reservado para você por</p>
      <p role="timer" className="titulo text-[clamp(6rem,19vw,17rem)] leading-[0.85]! transition-colors duration-300"><Digits value={text} /></p>
      <div className="mt-6 h-1 bg-placa" aria-hidden="true">
        <div className="h-full origin-left bg-current transition-transform duration-300 ease-linear" style={{ transform: `scaleX(${Math.max(0, Math.min(1, left / total))})` }} />
      </div>
      <p className="sr-only" aria-live="assertive">{announced}</p>
    </div>
  );
}
