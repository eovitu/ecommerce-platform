import { useState, type ReactNode } from 'react';
import { Link, Navigate, NavLink, Route, Routes, useLocation } from 'react-router';
import { useAuth } from '@/lib/auth';
import { PublicHealth } from '@/store/public-health';
import { Panel } from '@/ui/panel';
import { Empty, Loading } from '@/ui/states';
import { Health } from './health';
import { AdminOrders } from './orders';
import { Overview } from './overview';
import { ProductEditor } from './product-editor';
import { AdminProducts } from './products';
import { Sales } from './sales';
import { Stock } from './stock';
import { Users } from './users';

const SECTIONS = [
  { to: '/admin', label: 'Visão geral' },
  { to: '/admin/vendas', label: 'Vendas' },
  { to: '/admin/pedidos', label: 'Pedidos' },
  { to: '/admin/produtos', label: 'Produtos' },
  { to: '/admin/estoque', label: 'Estoque' },
  { to: '/admin/clientes', label: 'Clientes' },
  { to: '/admin/saude', label: 'Saúde' },
];

function Sections({ onChoose }: { onChoose?: () => void }) {
  return (
    <nav aria-label="Painel">
      <ul className="grid gap-1">
        {SECTIONS.map(section => (
          <li key={section.to}>
            <NavLink to={section.to} end={section.to === '/admin'} onClick={onChoose}
              className={({ isActive }) => `flex min-h-11 items-center gap-3 rounded-full px-4 transition-colors ${isActive ? 'bg-tinta font-medium text-white in-[.cortina]:bg-white in-[.cortina]:text-tinta' : 'hover:bg-papel in-[.cortina]:hover:bg-tinta-2'}`}>
              {section.label}
            </NavLink>
          </li>
        ))}
      </ul>
    </nav>
  );
}

/** A tela só esconde o que não serve à pessoa. Quem decide o acesso é a API, em cada chamada. */
export function Admin() {
  const { user, isAdmin, loading, unreachable, retry, logout } = useAuth();
  const { pathname } = useLocation();
  const [menu, setMenu] = useState(false);

  if (loading) return <Plain><Loading /><div className="bloco h-72 max-w-3xl rounded-tecla" /></Plain>;
  if (!user && unreachable) {
    // Com o serviço de contas fora não dá para provar quem é a pessoa, mas a situação dos serviços é pública.
    return (
      <Plain>
        <div className="flex flex-wrap items-center gap-5 rounded-tecla bg-placa p-5">
          <p className="max-w-xl flex-1 basis-72">O serviço de contas não respondeu, então o painel não consegue abrir sua sessão. Esta é a situação de agora:</p>
          <button type="button" className="tecla tecla-pequena" onClick={retry}>Tentar de novo</button>
        </div>
        <PublicHealth />
      </Plain>
    );
  }
  if (!user) return <Navigate to={`/entrar?voltar=${encodeURIComponent(pathname)}`} replace />;
  if (!isAdmin) return <Plain><Empty title="O painel é só da equipe" action={<Link to="/" className="tecla">Voltar para a loja</Link>}>Sua conta não tem permissão de administrador.</Empty></Plain>;

  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[16rem_minmax(0,1fr)]">
      <a href="#conteudo" className="tecla tecla-papel fixed top-3 left-3 z-50 -translate-y-24 focus:translate-y-0">Pular para o conteúdo</a>
      <aside className="sticky top-0 hidden h-dvh p-3 pr-0 lg:block">
        <div className="flex h-full flex-col justify-between overflow-y-auto rounded-placa bg-white p-3">
        <div>
          <Link to="/" className="titulo block px-4 pt-3 pb-8 text-[2rem]" aria-label="tátil, ir para a loja">tátil</Link>
          <Sections />
        </div>
        <div className="grid gap-1 px-4 pb-2 text-sm">
          <span className="truncate text-grafite">{user.name}</span>
          <Link to="/" className="py-1 hover:underline">Ver a loja</Link>
          <button type="button" className="w-fit py-1 hover:underline" onClick={() => void logout().catch(() => undefined)}>Sair</button>
        </div>
        </div>
      </aside>
      <header className="sticky top-3 z-30 mx-3 mt-3 flex h-15 items-center justify-between rounded-full border border-tinta/12 bg-white/90 pr-3 pl-6 backdrop-blur-xl lg:hidden">
        <Link to="/admin" className="titulo text-[1.75rem]">tátil</Link>
        <button type="button" className="rotulo min-h-11 rounded-full px-3.5 hover:bg-tinta/8" onClick={() => setMenu(true)}>Menu</button>
      </header>
      <Panel open={menu} onClose={() => setMenu(false)} kind="cortina" label="Menu do painel">
        <div className="flex h-14 items-center justify-between px-4">
          <span className="titulo text-2xl">tátil</span>
          <button type="button" className="rotulo -mr-2 min-h-11 px-2" onClick={() => setMenu(false)}>Fechar</button>
        </div>
        <div className="p-4 text-2xl"><Sections onChoose={() => setMenu(false)} /></div>
        <div className="mt-auto flex gap-6 p-7"><Link to="/">Ver a loja</Link><button type="button" onClick={() => void logout().catch(() => undefined)}>Sair</button></div>
      </Panel>
      <main id="conteudo" tabIndex={-1} className="min-w-0 px-3 pt-8 pb-16 outline-none sm:px-5 lg:px-6 lg:pt-8 lg:pb-6">
        <Routes>
          <Route index element={<Overview />} />
          <Route path="vendas" element={<Sales />} />
          <Route path="pedidos" element={<AdminOrders />} />
          <Route path="produtos" element={<AdminProducts />} />
          <Route path="produtos/novo" element={<ProductEditor />} />
          <Route path="produtos/:id" element={<ProductEditor />} />
          <Route path="estoque" element={<Stock />} />
          <Route path="clientes" element={<Users />} />
          <Route path="saude" element={<Health />} />
          <Route path="*" element={<Empty title="Essa página não existe" action={<Link to="/admin" className="tecla">Ir para a visão geral</Link>} />} />
        </Routes>
      </main>
    </div>
  );
}

function Plain({ children }: { children: ReactNode }) {
  return <main className="margem py-10">{children}</main>;
}
