import type { Product } from '@/lib/types';
import type { CardProduct } from './product-card';

export const toCard = (product: Product): CardProduct => ({
  id: product.id, name: product.name, price: product.price, available: product.available, image: product.images[0], second: product.images[1], rating: product.rating,
});
