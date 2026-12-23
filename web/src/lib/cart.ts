import { useSyncExternalStore } from 'react';
import { toCents } from './format';
import type { ProductImage } from './types';

/** Fica no navegador, sem dado pessoal. O preço é o que a pessoa viu ao adicionar; o servidor confere de novo. */
export interface CartItem { productId: string; name: string; price: string; image?: ProductImage; quantity: number }

const KEY = 'tatil.carrinho';
export const MAX_QUANTITY = 10;
const listeners = new Set<() => void>();
let items = read();

function read(): CartItem[] {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(KEY) ?? '[]');
    return Array.isArray(stored)
      ? stored.filter((item): item is CartItem => typeof item?.productId === 'string' && typeof item.price === 'string' && item.quantity > 0)
      : [];
  } catch {
    return [];
  }
}

function write(next: CartItem[]) {
  items = next;
  try {
    localStorage.setItem(KEY, JSON.stringify(next));
  } catch {
    // Armazenamento cheio ou bloqueado: o carrinho vale até fechar a aba.
  }
  listeners.forEach(listener => listener());
}

window.addEventListener('storage', event => {
  if (event.key === KEY) {
    items = read();
    listeners.forEach(listener => listener());
  }
});

export const cart = {
  all: () => items,
  add(item: Omit<CartItem, 'quantity'>, quantity = 1) {
    const current = items.find(other => other.productId === item.productId);
    const total = Math.min(MAX_QUANTITY, (current?.quantity ?? 0) + quantity);
    write(current
      ? items.map(other => (other === current ? { ...other, ...item, quantity: total } : other))
      : [...items, { ...item, quantity: total }]);
  },
  setQuantity(productId: string, quantity: number) {
    write(items.flatMap(item => (item.productId !== productId ? [item] : quantity > 0 ? [{ ...item, quantity: Math.min(MAX_QUANTITY, quantity) }] : [])));
  },
  setPrice(productId: string, price: string) {
    write(items.map(item => (item.productId === productId ? { ...item, price } : item)));
  },
  remove: (productId: string) => write(items.filter(item => item.productId !== productId)),
  clear: () => write([]),
};

export function useCart() {
  const current = useSyncExternalStore(
    listener => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    () => items,
  );
  return {
    items: current,
    count: current.reduce((sum, item) => sum + item.quantity, 0),
    totalCents: current.reduce((sum, item) => sum + toCents(item.price) * item.quantity, 0),
  };
}
