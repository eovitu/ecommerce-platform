import { useInfiniteQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router';
import { get, query } from '@/lib/api';
import { formatMoney } from '@/lib/format';
import { useCategories } from '@/lib/queries';
import type { Page, Product } from '@/lib/types';
import { toneOf } from '@/lib/tone';
import { Photo } from '@/ui/photo';
import { Empty, Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { Choice, Heading, More, Plate, RowsSkeleton, SearchBox } from './parts';

export function AdminProducts() {
  useTitle('Produtos');
  const [params, setParams] = useSearchParams();
  const categories = useCategories();
  const q = params.get('q') ?? '';
  const category = params.get('categoria') ?? '';
  const status = params.get('situacao') === 'ARCHIVED' ? 'ARCHIVED' : 'ACTIVE';
  const set = (key: string, value: string) => setParams(current => {
    const next = new URLSearchParams(current);
    if (value) next.set(key, value);
    else next.delete(key);
    return next;
  }, { replace: true });
  const products = useInfiniteQuery({
    queryKey: ['admin', 'products', { q, category, status }],
    queryFn: ({ pageParam, signal }) => get<Page<Product>>(`/admin/products${query({ q, category, status, limit: 30, cursor: pageParam })}`, { auth: true, signal }),
    initialPageParam: '',
    getNextPageParam: page => page.nextCursor ?? undefined,
  });
  const items = products.data?.pages.flatMap(page => page.items) ?? [];
  return (
    <>
      <Heading title="Produtos"><Link to="/admin/produtos/novo" className="tecla tecla-pequena">Novo produto</Link></Heading>
      <div className="flex flex-wrap items-center gap-3 pb-4">
        <SearchBox label="Buscar pelo nome" value={q} onChange={value => set('q', value)} />
        <select aria-label="Categoria" className="campo campo-solto w-auto" value={category} onChange={event => set('categoria', event.target.value)}>
          <option value="">Todas as categorias</option>
          {categories.data?.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
        </select>
        <Choice label="Situação" value={status} options={[{ value: 'ACTIVE', label: 'À venda' }, { value: 'ARCHIVED', label: 'Arquivados' }]} onChange={value => set('situacao', value === 'ACTIVE' ? '' : value)} />
      </div>
      {products.isPending ? <RowsSkeleton /> : products.isError && !items.length ? <Failure error={products.error} retry={() => void products.refetch()} title="Os produtos não abriram" />
        : items.length === 0 ? <Empty title="Nenhum produto aqui">{q || category ? 'Troque a busca ou a categoria.' : status === 'ARCHIVED' ? 'O que sair de linha aparece nesta lista.' : 'Comece criando o primeiro.'}</Empty> : (
          <>
            <Plate><ul>
              {items.map(product => (
                <li key={product.id} className="border-b border-risca">
                  <Link to={`/admin/produtos/${product.id}`} className="grid grid-cols-[3.5rem_1fr_auto] items-center gap-4 rounded-tecla py-3 transition-[translate] duration-300 ease-saida hover:translate-x-1.5 md:grid-cols-[3.5rem_1.4fr_1fr_8rem_7rem]">
                    <span className={`size-14 rounded-tecla p-1 ${toneOf(product.name)}`}><Photo image={product.images[0]} sizes="56px" decorative className="size-full" /></span>
                    <span className="truncate font-medium">{product.name}</span>
                    <span className="truncate text-grafite max-md:hidden">{product.categories.map(item => item.name).join(', ')}</span>
                    <span className="max-md:hidden">{product.status === 'ARCHIVED' ? 'Arquivado' : product.available ? 'Em estoque' : <span className="text-esc">Esgotado</span>}</span>
                    <span className="numero text-right">{formatMoney(product.price)}</span>
                  </Link>
                </li>
              ))}
            </ul></Plate>
            <More query={products} />
          </>
        )}
    </>
  );
}
