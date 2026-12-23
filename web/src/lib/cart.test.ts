import { act, cleanup, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

type Cart = typeof import('./cart');
const KEY = 'tatil.carrinho';
const item = (productId: string, price = '10.00') => ({ productId, name: `Produto ${productId}`, price });

/** O carrinho lê o localStorage ao ser importado. */
async function load(stored?: string): Promise<Cart> {
  vi.resetModules();
  localStorage.clear();
  if (stored !== undefined) localStorage.setItem(KEY, stored);
  return import('./cart');
}
const saved = () => JSON.parse(localStorage.getItem(KEY) ?? '[]') as { productId: string; quantity: number }[];

let mod: Cart;
beforeEach(async () => {
  mod = await load();
});
afterEach(cleanup);

describe('cart', () => {
  it('adds up the quantity of the same product and keeps the latest data', () => {
    mod.cart.add(item('a'));
    mod.cart.add(item('a', '12.00'), 2);
    expect(mod.cart.all()).toEqual([{ ...item('a', '12.00'), quantity: 3 }]);
    expect(saved()).toEqual(mod.cart.all());
  });

  it('never goes above 10 units', () => {
    mod.cart.add(item('a'), 8);
    mod.cart.add(item('a'), 8);
    mod.cart.add(item('b'), 99);
    expect(mod.cart.all().map(line => line.quantity)).toEqual([10, 10]);
    mod.cart.setQuantity('a', 25);
    expect(mod.cart.all()[0]?.quantity).toBe(10);
  });

  it('removes the line when the quantity is 0', () => {
    mod.cart.add(item('a'));
    mod.cart.add(item('b'));
    mod.cart.setQuantity('a', 0);
    expect(saved().map(line => line.productId)).toEqual(['b']);
  });

  it.each([
    ['broken JSON', '{'],
    ['something that is not a list', '{"productId":"a"}'],
    ['lines without the required fields', JSON.stringify([null, 1, { productId: 'a' }, { productId: 2, price: '1.00', quantity: 1 }, { ...item('b'), quantity: 0 }])],
  ])('starts empty with %s in storage', async (_, stored) => {
    const fresh = await load(stored);
    expect(fresh.cart.all()).toEqual([]);
    fresh.cart.add(item('z'));
    expect(fresh.cart.all()).toHaveLength(1);
  });

  it('follows changes made in another tab', () => {
    const { result } = renderHook(() => mod.useCart());
    expect(result.current.count).toBe(0);
    act(() => {
      localStorage.setItem(KEY, JSON.stringify([{ ...item('a', '5.50'), quantity: 2 }]));
      window.dispatchEvent(new StorageEvent('storage', { key: KEY }));
    });
    expect(result.current.count).toBe(2);
    expect(result.current.totalCents).toBe(1100);
  });

  it('ignores storage events from other keys', () => {
    mod.cart.add(item('a'));
    localStorage.setItem(KEY, '[]');
    window.dispatchEvent(new StorageEvent('storage', { key: 'outra' }));
    expect(mod.cart.all()).toHaveLength(1);
  });

  it('totals in cents without floating point error', () => {
    const { result } = renderHook(() => mod.useCart());
    act(() => {
      mod.cart.add(item('a', '0.10'));
      mod.cart.add(item('b', '0.20'));
      mod.cart.add(item('c', '19.99'), 3);
    });
    expect(result.current.totalCents).toBe(6027);
  });
});
