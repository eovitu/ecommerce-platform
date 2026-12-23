import { useEffect, useRef, type ReactNode } from 'react';

interface Props {
  open: boolean;
  onClose(): void;
  label: string;
  kind: 'gaveta' | 'folha' | 'cortina';
  children: ReactNode;
}

const SHAPE = {
  gaveta: 'ml-auto h-dvh w-full sm:max-w-[28rem] sm:rounded-l-[28px] bg-papel text-tinta',
  folha: 'mt-auto w-full max-h-[88dvh] rounded-t-[28px] bg-papel text-tinta',
  cortina: 'w-full h-dvh bg-tinta text-papel sobre-tinta',
};

export function Panel({ open, onClose, label, kind, children }: Props) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);
  return (
    <dialog
      data-lenis-prevent
      ref={ref}
      aria-label={label}
      className={`painel ${kind} fixed inset-0 m-0 overflow-y-auto overscroll-contain p-0 ${SHAPE[kind]}`}
      onClose={onClose}
      onClick={event => {
        // Clique no fundo: o alvo é o próprio dialog, fora da caixa do conteúdo.
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div className="flex min-h-full flex-col">{children}</div>
    </dialog>
  );
}
