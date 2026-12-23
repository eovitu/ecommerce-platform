import { useCallback, useEffect, useState, useSyncExternalStore } from 'react';
import { Link, Outlet, ScrollRestoration, useLocation } from 'react-router';
import { useAuth } from '@/lib/auth';
import { useCart } from '@/lib/cart';
import { DEMO } from '@/lib/demo';
import { useCategories } from '@/lib/queries';
import { Digits } from '@/ui/digits';
import { Panel } from '@/ui/panel';
import { SmoothScroll } from '@/ui/smooth';
import { CartPanel } from './cart-panel';
import { Footer } from './footer';
import { SearchPanel } from './search-panel';

export type Opened = 'menu' | 'busca' | 'carrinho' | null;

const onScroll = (notify: () => void) => {
  window.addEventListener('scroll', notify, { passive: true });
  return () => window.removeEventListener('scroll', notify);
};
const useScrolled = () => useSyncExternalStore(onScroll, () => window.scrollY > 90);

export function StoreLayout() {
  const { pathname, key } = useLocation();
  // O painel pertence à página em que foi aberto: navegar fecha.
  const [panel, setPanel] = useState<{ name: Opened; at: string }>({ name: null, at: key });
  const opened = panel.at === key ? panel.name : null;
  const { count } = useCart();
  const { user, loading } = useAuth();
  const categories = useCategories();
  const compact = useScrolled();
  // A abertura e as páginas de produto começam por trás do topo.
  const own = pathname === '/' || pathname.startsWith('/produtos') || pathname.endsWith('/pagamento');
  const setOpened = useCallback((name: Opened) => setPanel({ name, at: key }), [key]);
  const close = () => setOpened(null);

  useEffect(() => {
    // "/" abre a busca, como em sites de documentação.
    const onKey = (event: KeyboardEvent) => {
      const typing = event.target instanceof HTMLElement && event.target.closest('input, textarea, select, [contenteditable]');
      if (event.key === '/' && !typing && !event.ctrlKey && !event.metaKey) {
        event.preventDefault();
        setOpened('busca');
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [setOpened]);
  useEffect(() => {
    const open = () => setOpened('carrinho');
    window.addEventListener('tatil:carrinho', open);
    return () => window.removeEventListener('tatil:carrinho', open);
  }, [setOpened]);

  const item = 'rotulo inline-flex min-h-11 items-center rounded-full px-3.5 text-base transition-colors hover:bg-tinta/8';
  return (
    <div className="flex min-h-dvh flex-col">
      <SmoothScroll />
      <a href="#conteudo" className="tecla fixed top-3 left-3 z-50 -translate-y-24 focus:translate-y-0">Pular para o conteúdo</a>
      <header className="pointer-events-none fixed inset-x-0 top-0 z-40 px-3 pt-3 md:px-5 md:pt-4">
        <div className={`pointer-events-auto mx-auto grid h-15 grid-cols-[1fr_auto] items-center rounded-full border border-tinta/12 pr-1.5 pl-6 backdrop-blur-xl transition-[max-width,background-color] duration-600 ease-saida lg:grid-cols-[1fr_auto_1fr] ${compact ? 'max-w-[58rem] bg-white/90' : `max-w-[100rem] ${pathname.endsWith('/pagamento') ? 'bg-white/90' : 'bg-white/45'}`}`}>
          <Link to="/" viewTransition className="titulo justify-self-start text-[1.75rem]" aria-label="tátil, página inicial">tátil</Link>
          <nav aria-label="Categorias" className="hidden lg:flex">
            <Link to="/produtos" className={item}>Tudo</Link>
            {categories.data?.map(category => (
              <Link key={category.id} to={`/produtos?categoria=${category.id}`} className={item}>{category.name}</Link>
            ))}
          </nav>
          <div className="flex items-center justify-self-end">
            <button type="button" className={item} onClick={() => setOpened('busca')}>Buscar</button>
            <Link to={user ? '/pedidos' : '/entrar'} className={`${item} max-sm:hidden ${loading ? 'invisible' : ''}`}>{user ? 'Pedidos' : 'Entrar'}</Link>
            <button type="button" className={`${item} lg:hidden`} onClick={() => setOpened('menu')}>Menu</button>
            <button type="button" className="tecla tecla-pequena ml-1 min-h-12 gap-2" onClick={() => setOpened('carrinho')} aria-label={`Carrinho, ${count} ${count === 1 ? 'item' : 'itens'}`}>
              <span className="max-sm:hidden">Carrinho</span>
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" aria-hidden="true" className="size-5 sm:hidden"><path d="M5 8h14l-1.2 12H6.2zM9 8a3 3 0 0 1 6 0" /></svg>
              {count > 0 && <span className="numero grid h-6 min-w-6 place-items-center rounded-full bg-limao px-1.5 text-sm text-tinta"><Digits value={String(count)} /></span>}
            </button>
          </div>
        </div>
      </header>
      <main id="conteudo" tabIndex={-1} className={`flex-1 overflow-x-clip outline-none ${own ? '' : 'pt-24'}`}>
        <Outlet />
      </main>
      <Footer />
      {DEMO && <p role="note" className="pointer-events-none fixed bottom-3 left-3 z-30 mr-3 rounded-full bg-tinta px-3.5 py-1.5 text-sm text-papel">Demonstração: dados de exemplo, sem pagamento real</p>}

      <Panel open={opened === 'menu'} onClose={close} kind="cortina" label="Menu">
        <div className="margem flex h-16 items-center justify-between">
          <span className="titulo text-[1.75rem]">tátil</span>
          <button type="button" className={`${item} -mr-2`} onClick={close}>Fechar</button>
        </div>
        <nav aria-label="Menu" className="margem flex flex-1 flex-col justify-end gap-1 pb-10">
          {[{ to: '/produtos', name: 'Tudo' }, ...(categories.data ?? []).map(c => ({ to: `/produtos?categoria=${c.id}`, name: c.name }))].map(link => (
            <Link key={link.to} to={link.to} className="titulo py-1.5 text-[clamp(2.5rem,13vw,4.5rem)]" onClick={close}>{link.name}</Link>
          ))}
          <div className="mt-8 flex flex-wrap gap-x-6 text-nevoa">
            <Link to={user ? '/pedidos' : '/entrar'} className="py-2" onClick={close}>{user ? 'Meus pedidos' : 'Entrar'}</Link>
            <Link to={user ? '/conta' : '/criar-conta'} className={`py-2 ${DEMO && !user ? 'hidden' : ''}`} onClick={close}>{user ? 'Minha conta' : 'Criar conta'}</Link>
          </div>
        </nav>
      </Panel>
      <SearchPanel open={opened === 'busca'} onClose={close} />
      <CartPanel open={opened === 'carrinho'} onClose={close} />
      {/* Num carregamento completo a chave é sempre "default"; o caminho evita que uma página herde a rolagem da outra. */}
      <ScrollRestoration getKey={location => (location.pathname === '/produtos' ? location.pathname + location.search : location.pathname + location.key)} />
    </div>
  );
}
