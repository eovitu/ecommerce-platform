import type { ReactNode } from 'react';
import { ApiError } from '@/lib/api';

export function Failure({ error, retry, title = 'Não deu para carregar', children }: {
  error: unknown; retry?: () => void; title?: string; children?: ReactNode;
}) {
  const problem = error instanceof ApiError ? error : null;
  return (
    <div role="alert" className="surgir max-w-xl py-10">
      <h2 className="titulo text-3xl">{title}</h2>
      <p className="mt-3 text-grafite">{problem?.message ?? 'Algo falhou deste lado. Tente de novo.'}</p>
      <div className="mt-6 flex flex-wrap items-center gap-4">
        {retry && <button type="button" className="tecla tecla-pequena" onClick={retry}>Tentar de novo</button>}
        {children}
      </div>
      {problem?.correlationId && (
        <p className="mt-6 text-sm text-grafite">Código para o suporte: <code className="numero font-sans select-all">{problem.correlationId}</code></p>
      )}
    </div>
  );
}

export function Empty({ title, children, action, page = false }: { /** A tela inteira é este aviso. */ page?: boolean; title: string; children?: ReactNode; action?: ReactNode }) {
  const Title = page ? 'h1' : 'h2';
  return (
    <div className="surgir max-w-xl py-10">
      <Title className="titulo text-3xl">{title}</Title>
      {children && <p className="mt-3 text-grafite">{children}</p>}
      {action && <div className="mt-7">{action}</div>}
    </div>
  );
}

export function Loading({ label = 'Carregando' }: { label?: string }) {
  return <span role="status" className="sr-only">{label}</span>;
}
