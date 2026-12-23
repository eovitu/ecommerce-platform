import { useQuery } from '@tanstack/react-query';
import { lazy, Suspense } from 'react';
import { productsQuery } from '@/lib/queries';
import { useCalm } from '@/ui/media';
import { Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { Hero } from './hero';

// Só a abertura entra no primeiro pacote; o resto da página chega enquanto ela é lida.
const Below = lazy(() => import('./below'));

export function Landing() {
  useTitle('');
  const calm = useCalm();
  const { data, error, isError, refetch } = useQuery(productsQuery());
  const products = data?.items ?? [];
  return (
    <>
      <Hero products={products} calm={calm} />
      {isError && !data ? (
        <div className="margem relative py-24"><Failure error={error} retry={() => void refetch()} title="Os produtos não chegaram" /></div>
      ) : (
        <Suspense fallback={<div className="h-dvh" />}>{data && <Below products={products} calm={calm} />}</Suspense>
      )}
    </>
  );
}
