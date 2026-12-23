import { useQuery } from '@tanstack/react-query';
import { get } from '@/lib/api';
import { formatMoment } from '@/lib/format';
import { Failure, Loading } from '@/ui/states';
import { useTitle } from '@/ui/title';

export type ServiceState = 'UP' | 'SLOW' | 'DOWN' | 'UNKNOWN';
export interface PublicStatus { services: { name: string; status: ServiceState; checkedAt?: string | null }[] }

export const STATE_LABEL: Record<ServiceState, string> = { UP: 'No ar', SLOW: 'Lento', DOWN: 'Fora', UNKNOWN: 'Sem resposta' };
const WHAT: Record<string, string> = {
  identity: 'Entrar e criar conta', catalog: 'Produtos e preços', order: 'Compras e pedidos', search: 'Busca', 'waiting-room': 'Fila de espera',
};

/** Estado por forma e por texto, não só por cor. */
export function StateMark({ state }: { state: ServiceState }) {
  const [tone, icon] = ({
    UP: ['bg-aprovado', 'M5 12.5l4.5 4.5L19 7.5'], SLOW: ['bg-sol', 'M12 6v6l4 2.5'], DOWN: ['bg-recusado text-white', 'M7 7l10 10M17 7L7 17'], UNKNOWN: ['bg-placa', 'M7 12h10'],
  } as const)[state];
  return (
    <span className={`inline-flex items-center gap-1.5 rounded-full py-1 pr-3 pl-2 text-[0.9375rem] font-medium whitespace-nowrap ${tone}`}>
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="size-4"><path d={icon} /></svg>
      {STATE_LABEL[state]}
    </span>
  );
}

export function PublicHealth() {
  useTitle('Situação da loja');
  const status = useQuery({ queryKey: ['status'], queryFn: ({ signal }) => get<PublicStatus>('/status', { signal }), refetchInterval: 5000, staleTime: 0 });
  const down = status.data?.services.filter(service => service.status !== 'UP') ?? [];
  return (
    <div className="margem max-w-5xl py-10 lg:py-16">
      <div role="status"><h1 className="titulo text-[clamp(3rem,8vw,7.5rem)]">
        {status.isError ? 'A loja não responde' : !status.data ? 'Verificando' : down.length ? 'Algo está fora' : 'Tudo no ar'}
      </h1></div>
      {status.isError ? <Failure error={status.error} retry={() => void status.refetch()} title="Sem contato com a API" />
        : !status.data ? <><Loading /><div className="bloco mt-10 h-60 rounded-placa" /></>
        : (
          <ul className="mt-10 rounded-placa bg-white px-5 py-2 sm:px-8">
            {status.data.services.map(service => (
              <li key={service.name} className="flex flex-wrap items-center justify-between gap-x-6 border-b border-risca py-5 last:border-0">
                <span className="text-lg font-medium">{WHAT[service.name] ?? service.name}</span>
                <span className="flex items-center gap-6">
                  {service.checkedAt && <span className="numero text-sm text-grafite">{formatMoment(service.checkedAt)}</span>}
                  <span className="flex w-32 justify-end"><StateMark state={service.status} /></span>
                </span>
              </li>
            ))}
          </ul>
        )}
    </div>
  );
}
