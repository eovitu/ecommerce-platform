import { useId, type InputHTMLAttributes, type ReactNode } from 'react';

interface Props extends InputHTMLAttributes<HTMLInputElement> {
  label: string;
  hint?: ReactNode;
  error?: string;
}

export function Field({ label, hint, error, className = '', ...input }: Props) {
  const id = useId();
  const described = [hint && `${id}-hint`, error && `${id}-error`].filter(Boolean).join(' ') || undefined;
  return (
    <div className={className}>
      <label htmlFor={id} className="rotulo mb-1.5 block text-[0.9375rem]">{label}</label>
      <input id={id} className="campo" aria-invalid={error ? true : undefined} aria-describedby={described} {...input} />
      {hint && <p id={`${id}-hint`} className="mt-1.5 text-sm text-grafite">{hint}</p>}
      {error && <p id={`${id}-error`} className="mt-1.5 text-sm text-esc">{error}</p>}
    </div>
  );
}
