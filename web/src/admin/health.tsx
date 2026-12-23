import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { API_ORIGIN } from '@/lib/api';
import { formatMoment } from '@/lib/format';
import { STATE_LABEL, StateMark, type ServiceState } from '@/store/public-health';
import { Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { platformQuery, type PlatformReport, type ServiceReport } from './data';
import { Heading, RowsSkeleton, Section } from './parts';

export const SERVICE_NAME: Record<string, string> = {
  identity: 'Contas', catalog: 'Catálogo', order: 'Pedidos', search: 'Busca', 'waiting-room': 'Fila de espera',
};
const DEPENDENCY: Record<string, string> = { db: 'PostgreSQL', redis: 'Redis', kafka: 'Kafka', elasticsearch: 'Elasticsearch' };
const number = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 });
const ms = (value: number | null) => (value == null ? 'sem dado' : value >= 1000 ? `${number.format(value / 1000)} s` : `${value} ms`);

function useNow() {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  return now;
}

export function ago(iso: string | null, now: number) {
  if (!iso) return 'nunca';
  const seconds = Math.max(0, Math.round((now - new Date(iso).getTime()) / 1000));
  if (seconds < 60) return `há ${seconds} s`;
  if (seconds < 3600) return `há ${Math.floor(seconds / 60)} min`;
  if (seconds < 86_400) return `há ${Math.floor(seconds / 3600)} h`;
  return `há ${Math.floor(seconds / 86_400)} d`;
}

export function summary(services: Pick<ServiceReport, 'state'>[]) {
  const down = services.filter(service => service.state === 'DOWN').length;
  const slow = services.filter(service => service.state === 'SLOW').length;
  if (down) return down === 1 ? 'Um serviço fora' : `${down} serviços fora`;
  if (slow) return slow === 1 ? 'Um serviço lento' : `${slow} serviços lentos`;
  const silent = services.filter(service => service.state === 'UNKNOWN').length;
  if (silent && silent < services.length) return silent === 1 ? 'Um serviço sem resposta' : `${silent} serviços sem resposta`;
  return services.length && !silent ? 'Tudo no ar' : 'Sem dados ainda';
}

const TICK: Record<ServiceState, string> = { UP: 'h-2/5 bg-aprovado', SLOW: 'h-3/4 bg-sol', DOWN: 'h-full bg-recusado', UNKNOWN: 'h-1/5 bg-risca' };

/** Uma hora, um traço por minuto. Quanto pior, mais alto: dá para ler sem depender da cor. */
function History({ name, history }: { name: string; history: PlatformReport['history'] }) {
  const counts = history.reduce<Partial<Record<ServiceState, number>>>((total, minute) => {
    const state = minute.states[name] ?? 'UNKNOWN';
    return { ...total, [state]: (total[state] ?? 0) + 1 };
  }, {});
  const label = (['DOWN', 'SLOW', 'UP'] as const).filter(state => counts[state]).map(state => `${STATE_LABEL[state].toLowerCase()} em ${counts[state]} min`).join(', ');
  return (
    <div role="img" aria-label={`Última hora: ${label || 'sem dados'}`} className="flex h-9 items-end gap-0.5">
      {history.map(minute => {
        const state = minute.states[name] ?? 'UNKNOWN';
        return <span key={minute.at} title={`${formatMoment(minute.at)}: ${STATE_LABEL[state]}`} className={`min-w-px flex-1 rounded-full ${TICK[state]}`} />;
      })}
    </div>
  );
}

function Service({ service, history, now }: { service: ServiceReport; history: PlatformReport['history']; now: number }) {
  const facts = [
    ['Mediana', ms(service.latencyMs.p50)],
    ['p95', ms(service.latencyMs.p95)],
    ['Erros', `${number.format(service.errorRate * 100)}%`],
    ['Por minuto', number.format(service.requestsPerMinute)],
  ];
  return (
    <li className="mudou grid gap-x-8 gap-y-4 rounded-placa bg-white p-5 sm:p-7 xl:grid-cols-[13rem_1fr_minmax(14rem,20rem)] xl:items-center">
      <div>
        <h3 className="titulo mb-2.5 text-3xl">{SERVICE_NAME[service.name] ?? service.name}</h3>
        <p className="flex flex-wrap items-center gap-x-2.5"><StateMark state={service.state} />{service.lastChangeAt && <span className="text-grafite">{ago(service.lastChangeAt, now)}</span>}</p>
      </div>
      <div>
        <dl className="grid grid-cols-2 gap-x-4 gap-y-2 sm:grid-cols-4">
          {facts.map(([label, value]) => <div key={label}><dt className="text-sm text-grafite">{label}</dt><dd className="titulo numero text-xl">{value}</dd></div>)}
        </dl>
        <p className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-sm">
          {service.dependencies.map(item => (
            <span key={item.name} className={item.state === 'UP' ? 'text-grafite' : 'font-semibold text-esc'}>{DEPENDENCY[item.name] ?? item.name}{item.state !== 'UP' && `: ${STATE_LABEL[item.state].toLowerCase()}`}</span>
          ))}
          {service.dependencies.length === 0 && <span className="text-grafite">Não informou de quem depende.</span>}
        </p>
      </div>
      <div>
        <History name={service.name} history={history} />
        <p className="numero mt-1.5 flex justify-between text-sm text-grafite"><span>última hora</span><span>checado {ago(service.lastCheckedAt, now)}</span></p>
      </div>
    </li>
  );
}

export function Health() {
  useTitle('Saúde dos serviços');
  const report = useQuery(platformQuery);
  const now = useNow();
  const { data, isError } = report;
  return (
    <>
      <Heading title={isError ? 'Sem contato' : data ? summary(data.services) : 'Verificando'}>
        <span className="numero text-grafite" role="status">{data?.checkedAt ? `Última checagem ${ago(data.checkedAt, now)}` : ''}</span>
      </Heading>
      {isError && (data ? (
        <p role="alert" className="mb-6 border-l-3 border-esc pl-4">O gateway não está respondendo. Abaixo está a última situação conhecida, e a tela continua tentando a cada 5 segundos.</p>
      ) : <Failure error={report.error} retry={() => void report.refetch()} title="O gateway não respondeu">
        <p className="basis-full text-grafite">Sem ele a loja inteira para. Esta tela tenta de novo sozinha a cada 5 segundos.</p>
      </Failure>)}
      {report.isPending && <RowsSkeleton rows={4} />}
      {data && (
        <div className={`grid gap-3 ${isError ? 'opacity-60' : ''}`}>
          <ul className="grid gap-3">{data.services.map(service => (
            // O estado na chave faz a linha acender uma vez quando ele muda.
            <Service key={`${service.name}-${service.state}`} service={service} history={data.history} now={now} />
          ))}</ul>
          <Section title="Atraso do Kafka" aside={<span className="text-grafite">mensagens esperando para ser lidas</span>}>
            {data.consumers.length === 0 ? <p className="text-grafite">Sem leitura do Kafka desde que o gateway subiu.</p> : (
              <ul>
                {data.consumers.map(item => (
                  <li key={`${item.group}/${item.topic}`} className="grid grid-cols-[1fr_auto] gap-x-4 border-t border-risca py-3 sm:grid-cols-[13rem_1fr_auto]">
                    <span className="font-medium">{SERVICE_NAME[item.group] ?? item.group}</span>
                    <span className="truncate text-grafite max-sm:row-start-2">{item.topic}</span>
                    <span className={`numero text-right ${item.lag == null || item.lag > 100 ? 'font-semibold text-esc' : ''}`}>{item.lag == null ? 'sem leitura' : item.lag.toLocaleString('pt-BR')}</span>
                  </li>
                ))}
              </ul>
            )}
          </Section>
          <p className="px-1 pt-3 text-sm"><a className="elo" href={`${API_ORIGIN}/swagger-ui.html`} target="_blank" rel="noreferrer">Documentação da API</a></p>
        </div>
      )}
    </>
  );
}
