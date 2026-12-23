import { useQuery } from '@tanstack/react-query';
import { Link, useNavigate } from 'react-router';
import { cart, MAX_QUANTITY, useCart, type CartItem } from '@/lib/cart';
import { formatCents, formatMoney, toCents } from '@/lib/format';
import { productsByIdQuery } from '@/lib/queries';
import { toneOf } from '@/lib/tone';
import type { Product } from '@/lib/types';
import { Digits } from '@/ui/digits';
import { Panel } from '@/ui/panel';
import { Photo } from '@/ui/photo';
import { Stepper } from '@/ui/stepper';

/** Compara o que está no carrinho com a loja de agora. */
export function useFreshCart(enabled: boolean) {
  const { items, count, totalCents } = useCart();
  const fresh = useQuery({ ...productsByIdQuery(items.map(item => item.productId)), enabled: enabled && items.length > 0 });
  const byId = new Map(fresh.data?.map(product => [product.id, product]));
  const lines = items.map(item => {
    const product = byId.get(item.productId);
    // Sem resposta do catálogo, quem decide é o checkout.
    const gone = fresh.isSuccess && !fresh.isFetching && !product;
    return { item, product, gone, unavailable: gone || product?.available === false, repriced: !!product && product.price !== item.price };
  });
  return { lines, count, totalCents, blocked: lines.some(line => line.unavailable || line.repriced), refetch: fresh.refetch };
}

export function CartLine({ item, product, gone, unavailable, repriced }: {
  item: CartItem; product?: Product; gone: boolean; unavailable: boolean; repriced: boolean;
}) {
  return (
    <li className="grid grid-cols-[5.5rem_1fr] gap-4 border-b border-risca py-5">
      <Link to={`/produtos/${item.productId}`} tabIndex={-1} aria-hidden="true" className={`aspect-square rounded-tecla p-1.5 ${toneOf(item.name)}`}>
        <Photo image={item.image} sizes="88px" decorative className="size-full" />
      </Link>
      <div className="grid content-between gap-3">
        <div className="flex items-start justify-between gap-3">
          <Link to={`/produtos/${item.productId}`} className="font-medium leading-snug hover:underline underline-offset-4">{item.name}</Link>
          <span className="numero whitespace-nowrap">{formatCents(toCents(item.price) * item.quantity)}</span>
        </div>
        {unavailable && <p className="text-sm text-esc">{gone ? 'Saiu de linha.' : 'Esgotou.'} Remova para continuar.</p>}
        {repriced && !unavailable && product && (
          <p className="text-sm">
            O preço mudou de {formatMoney(item.price)} para <strong>{formatMoney(product.price)}</strong>.{' '}
            <button type="button" className="elo" onClick={() => cart.setPrice(item.productId, product.price)}>Aceitar</button>
          </p>
        )}
        <div className="flex items-center justify-between">
          {!unavailable && <Stepper value={item.quantity} max={MAX_QUANTITY} label={item.name} onChange={value => cart.setQuantity(item.productId, value)} />}
          <button type="button" className="elo py-2 text-sm text-grafite" onClick={() => cart.remove(item.productId)} aria-label={`Remover ${item.name}`}>Remover</button>
        </div>
      </div>
    </li>
  );
}

export function CartPanel({ open, onClose }: { open: boolean; onClose(): void }) {
  const navigate = useNavigate();
  const { lines, count, totalCents, blocked } = useFreshCart(open);
  return (
    <Panel open={open} onClose={onClose} kind="gaveta" label="Carrinho">
      <div className="flex h-16 items-center justify-between px-5">
        <h2 className="titulo text-[1.75rem]">Carrinho</h2>
        <button type="button" className="rotulo -mr-2 min-h-11 px-2" onClick={onClose}>Fechar</button>
      </div>
      {lines.length === 0 ? (
        <div className="flex flex-1 flex-col items-start justify-center gap-6 px-5 pb-24">
          <p className="max-w-64 text-lg">Nada aqui ainda. O que você adicionar fica guardado neste navegador.</p>
          <button type="button" className="tecla" onClick={() => { onClose(); void navigate('/produtos'); }}>Ver produtos</button>
        </div>
      ) : (
        <>
          <ul className="flex-1 border-t border-risca px-5">{lines.map(line => <CartLine key={line.item.productId} {...line} />)}</ul>
          <div className="sticky bottom-0 grid gap-4 border-t border-risca bg-papel px-5 pt-5 pb-6">
            <p className="flex items-baseline justify-between">
              <span>Total</span>
              <span className="titulo text-3xl normal-case"><Digits value={formatCents(totalCents)} /></span>
            </p>
            <button type="button" className="tecla w-full" disabled={blocked} onClick={() => { onClose(); void navigate('/checkout'); }}>
              Finalizar compra
            </button>
            <p className="text-sm text-grafite" aria-live="polite">
              {blocked ? 'Resolva os itens marcados para continuar.' : `${count === 1 ? 'O item é reservado' : 'Os itens são reservados'} por 15 minutos na próxima etapa.`}
            </p>
          </div>
        </>
      )}
    </Panel>
  );
}
