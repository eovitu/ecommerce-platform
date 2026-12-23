import { useInfiniteQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router';
import { get, query } from '@/lib/api';
import { formatDay } from '@/lib/format';
import type { Page, Role } from '@/lib/types';
import { Empty, Failure } from '@/ui/states';
import { useTitle } from '@/ui/title';
import { Heading, More, Plate, RowsSkeleton, SearchBox } from './parts';

interface User { id: string; name: string; email: string; roles: Role[]; createdAt: string }

export function Users() {
  useTitle('Clientes');
  const [q, setQ] = useState('');
  const users = useInfiniteQuery({
    queryKey: ['admin', 'users', q],
    queryFn: ({ pageParam, signal }) => get<Page<User>>(`/admin/users${query({ q, limit: 30, cursor: pageParam })}`, { auth: true, signal }),
    initialPageParam: '',
    getNextPageParam: page => page.nextCursor ?? undefined,
  });
  const items = users.data?.pages.flatMap(page => page.items) ?? [];
  return (
    <>
      <Heading title="Clientes"><SearchBox label="Nome ou e-mail" value={q} onChange={setQ} /></Heading>
      {users.isPending ? <RowsSkeleton /> : users.isError && !items.length ? <Failure error={users.error} retry={() => void users.refetch()} title="Os clientes não abriram" />
        : items.length === 0 ? <Empty title="Ninguém com esse nome" /> : (
          <>
            <Plate><ul>
              {items.map(user => (
                <li key={user.id} className="grid gap-x-4 items-center border-b border-risca py-4 md:grid-cols-[1fr_1.4fr_15rem_5rem]">
                  <span className="font-medium">{user.name}{user.roles.includes('ADMIN') && <span className="ml-2 rounded-full bg-limao px-2.5 py-0.5 text-sm font-normal">equipe</span>}</span>
                  <span className="truncate text-grafite">{user.email}</span>
                  <span className="text-grafite">desde {formatDay(user.createdAt)}</span>
                  <Link to={`/admin/pedidos?q=${encodeURIComponent(user.name)}`} className="elo w-fit md:justify-self-end">Pedidos</Link>
                </li>
              ))}
            </ul></Plate>
            <More query={users} />
          </>
        )}
    </>
  );
}
