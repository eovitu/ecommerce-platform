import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { ApiError, post } from '@/lib/api';
import { cart } from '@/lib/cart';
import { formatCents } from '@/lib/format';
import type { Order } from '@/lib/types';
import { Empty } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { CartLine, useFreshCart } from './cart-panel';

const ATTEMPT = 'tatil.compra';

/** A mesma compra repete a mesma chave, inclusive depois de um F5: o servidor devolve o pedido já criado. */
function attemptKey(content: string) {
  try {
    const saved = JSON.parse(sessionStorage.getItem(ATTEMPT) ?? 'null') as { content: string; key: string } | null;
    if (saved?.content === content) return saved.key;
  } catch {
    // Valor antigo ou estragado: começa outra tentativa.
  }
  const key = crypto.randomUUID();
  sessionStorage.setItem(ATTEMPT, JSON.stringify({ content, key }));
  return key;
}

export function Checkout() {
  useTitle('Finalizar compra');
  const { lines, totalCents, blocked, refetch } = useFreshCart(true);
  const [problem, setProblem] = useState<ApiError | null>(null);
  const navigate = useNavigate();
  const client = useQueryClient();

  const reserve = useMutation({
    mutationFn: () => {
      const items = cart.all().map(item => ({ productId: item.productId, quantity: item.quantity, expectedUnitPrice: item.price }));
      return post<Order>('/orders', { items }, { auth: true, idempotencyKey: attemptKey(JSON.stringify(items)) });
    },
    onMutate: () => setProblem(null),
    onSuccess: order => {
      sessionStorage.removeItem(ATTEMPT);
      client.setQueryData(['me', 'order', order.id], order);
      void client.invalidateQueries({ queryKey: ['me', 'orders'] });
      cart.clear();
      void navigate(`/pedidos/${order.id}/pagamento`, { replace: true });
    },
    onError: error => {
      if (!(error instanceof ApiError)) throw error;
      setProblem(error);
      if (error.status === 409) void refetch();
    },
  });

  if (lines.length === 0 && !reserve.isPending && !reserve.isSuccess) {
    return <div className="margem py-10"><Empty title="Seu carrinho está vazio" action={<Link to="/produtos" className="tecla">Ver produtos</Link>} /></div>;
  }
  const limit = problem?.code === 'ORDER_LIMIT_EXCEEDED';
  return (
    <div className="margem grid gap-10 py-10 lg:grid-cols-[1fr_27rem] lg:gap-16 lg:py-14">
      <div>
        <h1 className="titulo text-[clamp(3.25rem,8vw,8rem)]">Confira e reserve</h1>
        <ul className="mt-8 rounded-placa bg-white px-4 sm:px-7 [&>li:last-child]:border-0">{lines.map(line => <CartLine key={line.item.productId} {...line} />)}</ul>
      </div>
      <aside aria-label="Resumo" className="lg:pt-6">
        <div className="grid gap-5 rounded-placa bg-limao p-5 sm:p-7 lg:sticky lg:top-24">
          <p className="flex items-baseline justify-between text-lg">Total <span className="titulo numero text-4xl normal-case">{formatCents(totalCents)}</span></p>
          <p>Ao reservar, os itens são seus por 15 minutos. O pagamento é simulado: nenhum dado de cartão é pedido.</p>
          <button type="button" className="tecla w-full" disabled={blocked || reserve.isPending} onClick={() => reserve.mutate()}>
            {reserve.isPending ? 'Reservando' : 'Reservar e pagar'}
          </button>
          {problem && (
            <div role="alert" className="surgir border-l-3 border-esc pl-4">
              <p className="font-medium">{TITLES[problem.code] ?? 'A reserva não foi feita'}</p>
              <p className="mt-1 text-grafite">{problem.code === 'PRICE_CHANGED' ? 'Aceite o preço novo no item marcado para continuar.' : problem.message}</p>
              {limit && <Link className="elo mt-2 inline-block" to="/pedidos">Ver meus pedidos</Link>}
              {problem.isOutage && <p className="mt-2 text-sm">Pode tentar de novo sem medo: o pedido não será duplicado.</p>}
            </div>
          )}
        </div>
      </aside>
    </div>
  );
}
const TITLES: Record<string, string> = {
  OUT_OF_STOCK: 'Alguém levou antes',
  PRICE_CHANGED: 'O preço mudou',
  PRODUCT_UNAVAILABLE: 'Um item saiu de linha',
  ORDER_LIMIT_EXCEEDED: 'Você já tem reservas em aberto',
  NETWORK: 'Sem conexão com a loja',
};
