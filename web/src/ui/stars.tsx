const PATH = 'M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.4L12 17.4l-5.8 3 1.1-6.4L2.6 9.4l6.5-.9z';

/** Cinco estrelas preenchidas até a nota. O leitor de tela ouve só o número. */
export function Stars({ value, className = 'size-4' }: { value: number; className?: string }) {
  return (
    <span role="img" aria-label={`Nota ${value.toLocaleString('pt-BR')} de 5`} className="inline-flex gap-0.5">
      {[0, 1, 2, 3, 4].map(index => (
        <span key={index} className={`relative ${className}`}>
          <svg viewBox="0 0 24 24" aria-hidden="true" className="absolute inset-0 fill-current opacity-20"><path d={PATH} /></svg>
          <svg viewBox="0 0 24 24" aria-hidden="true" className="absolute inset-0 fill-current" style={{ clipPath: `inset(0 ${100 - Math.max(0, Math.min(1, value - index)) * 100}% 0 0)` }}><path d={PATH} /></svg>
        </span>
      ))}
    </span>
  );
}
