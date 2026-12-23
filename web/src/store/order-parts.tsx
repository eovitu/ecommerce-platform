import { useNavigate } from 'react-router';
import { toneOf } from '@/lib/tone';
import { cart } from '@/lib/cart';
import { formatCents, formatMoney, ORDER_STATUS, toCents } from '@/lib/format';
import type { Order, OrderStatus } from '@/lib/types';
import { Photo } from '@/ui/photo';

export function OrderItems({ order }: { order: Order }) {
  return (
    <>
      <ul>
        {order.items.map(item => (
          <li key={item.productId} className="grid grid-cols-[4rem_1fr_auto] items-center gap-4 border-b border-risca py-3">
            <span className={`aspect-square rounded-tecla p-1.5 ${toneOf(item.name)}`}><Photo image={item.imageUrl ? { url: item.imageUrl, alt: '' } : null} sizes="64px" decorative className="size-full" /></span>
            <span><span className="font-medium">{item.name}</span><span className="numero block text-sm text-grafite">{item.quantity} × {formatMoney(item.unitPrice)}</span></span>
            <span className="numero">{formatCents(toCents(item.unitPrice) * item.quantity)}</span>
          </li>
        ))}
      </ul>
      <p className="flex items-baseline justify-between py-4 text-lg">Total <span className="numero font-semibold">{formatMoney(order.total)}</span></p>
    </>
  );
}

/** Estado sempre escrito; a cor só ajuda a achar com os olhos. */
export function StatusText({ status }: { status: OrderStatus }) {
  return <span className={`inline-flex rounded-full px-3 py-1 text-[0.9375rem] font-medium whitespace-nowrap ${STATUS_TONE[status]}`}>{ORDER_STATUS[status]}</span>;
}
const STATUS_TONE: Record<OrderStatus, string> = {
  AGUARDANDO_PAGAMENTO: 'bg-sol', PAGO: 'bg-aprovado', ENVIADO: 'bg-ceu', ENTREGUE: 'bg-salvia', CANCELADO: 'bg-placa', RECONCILIACAO_PENDENTE: 'bg-coral', REEMBOLSADO: 'bg-lilas',
};

export function useBuyAgain() {
  const navigate = useNavigate();
  return (order: Order) => {
    for (const item of order.items) {
      cart.add({ productId: item.productId, name: item.name, price: item.unitPrice, image: item.imageUrl ? { url: item.imageUrl, alt: item.name } : undefined }, item.quantity);
    }
    void navigate('/checkout');
  };
}
