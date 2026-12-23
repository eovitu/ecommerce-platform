import { useMutation, useQuery } from '@tanstack/react-query';
import { useRef, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router';
import { ApiError, post } from '@/lib/api';
import { formatMoney } from '@/lib/format';
import { orderQuery } from '@/lib/queries';
import type { Order, PaymentScenario } from '@/lib/types';
import { Failure, Loading } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { clockOffset, Countdown } from './countdown';
import { OrderItems, useBuyAgain } from './order-parts';
import { PaymentStage, type Verdict } from './payment-stage';

const SCENARIOS: { value: PaymentScenario; label: string; hint: string; tone: string; icon: string }[] = [
  { value: 'APROVAR', label: 'Aprovar', hint: 'O pagamento entra em poucos segundos.', tone: 'bg-aprovado', icon: 'M5 12.5l4.5 4.5L19 7.5' },
  { value: 'RECUSAR', label: 'Recusar', hint: 'O banco nega e você pode tentar de novo.', tone: 'bg-recusado text-white', icon: 'M7 7l10 10M17 7L7 17' },
  { value: 'ATRASAR', label: 'Atrasar', hint: 'O dinheiro chega depois que a reserva acaba.', tone: 'bg-sol', icon: 'M12 6v6l4 2.5' },
];

/** O banco simulado responde na hora. A espera mínima dá tempo de ver que houve uma. */
const pause = () => new Promise(resolve => setTimeout(resolve, 1400));
const hour = new Intl.DateTimeFormat('pt-BR', { hour: '2-digit', minute: '2-digit' });

export function Payment() {
  useTitle('Pagamento');
  const { id = '' } = useParams();
  const [scenario, setScenario] = useState<PaymentScenario>('APROVAR');
  // Só quem acabou de pagar vê a animação da resposta; quem volta à página depois encontra o formulário.
  const [watching, setWatching] = useState<{ x: number; y: number } | null>(null);
  const order = useQuery({
    ...orderQuery(id),
    // Enquanto o pagamento está em processamento, a resposta vem de um worker; a tela pergunta até saber.
    refetchInterval: ({ state }) => (state.data?.status === 'AGUARDANDO_PAGAMENTO' ? (state.data.payment?.lastAttempt?.status === 'PENDENTE' ? 1000 : 15_000) : false),
  });
  const attempt = order.data?.payment?.lastAttempt;
  // Cada tentativa tem a própria chave; repetir a mesma depois de uma falha de rede não cobra duas vezes.
  const keys = useRef(new Map<string, string>());
  const pay = useMutation({
    mutationFn: async () => {
      const tried = `${attempt?.id}/${scenario}`;
      const key = keys.current.get(tried) ?? crypto.randomUUID();
      keys.current.set(tried, key);
      await Promise.all([post(`/orders/${id}/payments`, { method: 'PIX_SIMULADO', scenario }, { auth: true, idempotencyKey: key }), pause()]);
    },
    onError: error => {
      if (!(error instanceof ApiError && error.code === 'PAYMENT_IN_PROGRESS')) setWatching(null);
    },
    // Espera a consulta terminar: antes dela, a última tentativa ainda é a anterior.
    onSettled: () => order.refetch(),
  });

  if (order.isPending) return <div className="margem pt-36 pb-16"><Loading /><div className="bloco h-72 max-w-3xl rounded-placa" /></div>;
  if (!order.data) return <div className="margem pt-32 pb-10"><Failure error={order.error} retry={() => void order.refetch()} title="O pedido não abriu" /></div>;
  const data = order.data;
  const open = data.status === 'AGUARDANDO_PAGAMENTO';
  if (open && !watching) {
    return (
      <Paying order={data} receivedAt={order.dataUpdatedAt} refresh={() => void order.refetch()} scenario={scenario} setScenario={setScenario}
        processing={pay.isPending || attempt?.status === 'PENDENTE'} error={pay.error}
        onPay={button => {
          const box = button.getBoundingClientRect();
          // A tela nova começa do topo, então o ponto vale para a janela.
          setWatching({ x: box.x + box.width / 2, y: box.y + box.height / 2 });
          window.scrollTo({ top: 0, behavior: 'instant' });
          pay.mutate();
        }} />
    );
  }
  const kind: Verdict = !open ? (ENDED[data.status] ?? 'aprovado')
    : pay.isPending ? 'banco'
    : attempt?.status === 'RECUSADA' ? 'recusado'
    : attempt?.scenario === 'ATRASAR' ? 'atrasado' : 'banco';
  return <Result kind={kind} order={data} origin={watching ?? undefined} back={() => setWatching(null)} />;
}
const ENDED: Partial<Record<Order['status'], Verdict>> = { CANCELADO: 'vencido', RECONCILIACAO_PENDENTE: 'tarde' };

function Paying({ order, receivedAt, refresh, scenario, setScenario, processing, error, onPay }: {
  order: Order; receivedAt: number; refresh(): void; scenario: PaymentScenario; setScenario(scenario: PaymentScenario): void;
  processing: boolean; error: Error | null; onPay(button: HTMLElement): void;
}) {
  const [over, setOver] = useState(false);
  const attempt = order.payment?.lastAttempt;
  const late = processing && attempt?.scenario === 'ATRASAR';
  const button = useRef<HTMLButtonElement>(null);
  return (
    <div className="margem grid gap-12 pt-32 pb-16 lg:grid-cols-[1fr_27rem] lg:gap-16 lg:pt-36">
      <div>
        <h1 className="sr-only">Pagamento</h1>
        <Countdown
          expiresAt={order.expiresAt}
          createdAt={order.createdAt}
          offset={clockOffset(order.serverTime, receivedAt)}
          onEnd={() => {
            setOver(true);
            // O worker cancela em seguida; dá um respiro e confere.
            setTimeout(refresh, 1500);
            setTimeout(refresh, 6000);
          }}
        />
        <div className="mt-10 max-w-3xl rounded-placa bg-white px-5 pt-3 sm:px-7"><OrderItems order={order} /></div>
      </div>
      <form className="grid content-start gap-5 self-start rounded-placa bg-white p-5 sm:p-7" onSubmit={event => { event.preventDefault(); if (button.current) onPay(button.current); }}>
        <fieldset disabled={processing || over}>
          <legend className="titulo mb-2 text-4xl">Pix simulado</legend>
          <p className="mb-5 text-grafite">Escolha o que o banco vai responder.</p>
          <div className="grid gap-2">
            {SCENARIOS.map(option => (
              <label key={option.value} className="group grid cursor-pointer grid-cols-[auto_1fr] items-center gap-x-4 rounded-[22px] bg-papel p-3.5 transition-[background-color,box-shadow] has-checked:bg-white has-checked:shadow-[inset_0_0_0_2px_var(--color-tinta)] has-focus-visible:outline-2 has-focus-visible:outline-offset-2">
                <input type="radio" name="scenario" value={option.value} checked={scenario === option.value} onChange={() => setScenario(option.value)} className="sr-only" />
                <span aria-hidden="true" className={`grid size-12 place-items-center rounded-full transition-transform duration-500 ease-saida group-has-checked:scale-110 group-has-checked:-rotate-12 ${option.tone}`}>
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" className="size-6"><path d={option.icon} /></svg>
                </span>
                <span><span className="font-medium">{option.label}</span><span className="block text-sm text-grafite">{option.hint}</span></span>
              </label>
            ))}
          </div>
        </fieldset>
        <button ref={button} type="submit" className="tecla w-full" disabled={processing || over}>
          {over ? 'A reserva acabou' : processing ? 'Aguardando o banco' : `Pagar ${formatMoney(order.total)}`}
        </button>
        <div role="status" className="empty:hidden">
          {late && <p className="surgir">O banco vai demorar mais que a reserva. Você pode sair daqui: o pedido fica em <Link to="/pedidos" className="elo">Meus pedidos</Link>.</p>}
          {!processing && attempt?.status === 'RECUSADA' && !over && <p className="surgir text-esc">A última tentativa foi recusada. Seus itens continuam reservados.</p>}
          {error && !(error instanceof ApiError && error.code === 'PAYMENT_IN_PROGRESS') && <p className="text-esc">{error.message}</p>}
        </div>
      </form>
    </div>
  );
}

function Result({ kind, order, origin, back }: { kind: Verdict; order: Order; origin?: { x: number; y: number }; back(): void }) {
  const buyAgain = useBuyAgain();
  const see = <Link to={`/pedidos/${order.id}`} className="tecla">Ver o pedido</Link>;
  const more = <Link to="/produtos" className="tecla tecla-clara">Continuar comprando</Link>;
  // Pago, enviado ou entregue: a compra já deu certo e a tela verde continua valendo.
  const says: Record<Verdict, { title: string; text: string; actions?: ReactNode }> = {
    banco: { title: 'Falando com o banco', text: 'Leva poucos segundos.' },
    aprovado: { title: 'Sua compra foi aprovada', text: `Recebemos ${formatMoney(order.total)}. Agora é com a gente: o envio aparece no seu pedido.`, actions: <>{see}{more}</> },
    recusado: {
      title: 'Pagamento recusado',
      text: `Nada foi cobrado. Seus itens continuam reservados até ${hour.format(new Date(order.expiresAt))}.`,
      actions: <><button type="button" className="tecla" onClick={back}>Tentar de novo</button><Link to={`/pedidos/${order.id}`} className="elo px-3 py-2">Ver o pedido</Link></>,
    },
    atrasado: {
      title: 'O banco está demorando',
      text: 'Pode sair daqui sem medo. Se o dinheiro chegar depois da reserva, a loja confere e devolve o valor.',
      actions: <><Link to="/pedidos" className="tecla">Acompanhar em Meus pedidos</Link>{more}</>,
    },
    tarde: { title: 'O pagamento chegou tarde', text: 'A reserva já tinha acabado. Uma pessoa da loja vai conferir e devolver o valor.', actions: <>{see}{more}</> },
    vencido: {
      title: 'A reserva acabou',
      text: 'O pagamento não chegou a tempo e os itens voltaram para a loja. Nada foi cobrado.',
      actions: <><button type="button" className="tecla" onClick={() => buyAgain(order)}>Tentar comprar de novo</button><Link to={`/pedidos/${order.id}`} className="tecla tecla-clara">Ver o pedido</Link></>,
    },
  };
  const { title, text, actions } = says[kind];
  return <PaymentStage kind={kind} title={title} actions={actions} items={order.items} origin={origin} waited={!!origin}><p>{text}</p></PaymentStage>;
}
