export function Stepper({ value, max, label, onChange }: { value: number; max: number; label: string; onChange(value: number): void }) {
  const side = 'grid size-10 place-items-center text-xl leading-none disabled:text-nevoa';
  return (
    <div role="group" aria-label={`Quantidade de ${label}`} className="inline-flex items-center rounded-tecla border border-[#898d8a] bg-white">
      <button type="button" className={side} aria-label="Diminuir" disabled={value <= 1} onClick={() => onChange(value - 1)}>−</button>
      <span className="numero min-w-7 text-center" aria-live="polite">{value}</span>
      <button type="button" className={side} aria-label="Aumentar" disabled={value >= max} onClick={() => onChange(value + 1)}>+</button>
    </div>
  );
}
