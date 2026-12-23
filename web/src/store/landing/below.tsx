import type { Product } from '@/lib/types';
import { Categories } from './categories';
import { Close } from './close';
import { Listen } from './listen';
import { Range } from './range';
import { Stack } from './stack';
import { Voices } from './voices';

export default function Below({ products, calm }: { products: Product[]; calm: boolean }) {
  return (
    <>
      <Listen product={products.find(product => product.images[0])} calm={calm} />
      <Stack products={products.filter(product => product.available).slice(1, 5)} calm={calm} />
      <Range products={products} calm={calm} />
      <Categories products={products} calm={calm} />
      <Voices />
      <Close products={products.slice(-6)} calm={calm} />
    </>
  );
}
