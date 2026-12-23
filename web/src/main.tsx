import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { LazyMotion } from 'motion/react';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter, Link, useRouteError } from 'react-router';
import { RouterProvider } from 'react-router/dom';
import { boot } from './boot';
import { ApiError } from './lib/api';
import { AuthProvider } from './lib/auth';
import { Landing } from './store/landing';
import { StoreLayout } from './store/layout';
import './styles.css';
import { Empty } from './ui/states';

const client = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: (count, error) => count < 2 && error instanceof ApiError && error.isOutage,
      retryDelay: attempt => Math.min(4000, 400 * 2 ** attempt) * (0.7 + Math.random() * 0.6),
      // A API é local: estar sem internet não quer dizer que ela esteja fora.
      networkMode: 'always',
    },
    mutations: { networkMode: 'always' },
  },
});

function Broken() {
  const error = useRouteError();
  console.error(error);
  return (
    <main className="margem py-16">
      <Empty page title="Esta tela quebrou" action={<button type="button" className="tecla" onClick={() => location.reload()}>Recarregar</button>}>
        O erro é nosso. Recarregar costuma resolver, e seu carrinho continua guardado.
      </Empty>
    </main>
  );
}
const NotFound = () => (
  <div className="margem pt-32 pb-10"><Empty page title="Essa página não existe" action={<Link to="/produtos" className="tecla">Ver produtos</Link>}>O endereço pode ter mudado.</Empty></div>
);

/** Só o que a loja usa, sem arrastar nem layout, e fora do pacote que abre a primeira tela. */
const animations = () => import('./ui/animations').then(module => module.default);
const account = () => import('./store/account');
const demo = () => import('./demo/pages');
const router = createBrowserRouter([
  {
    element: <StoreLayout />,
    errorElement: <Broken />,
    children: [
      { index: true, element: <Landing /> },
      { path: 'produtos', lazy: async () => ({ Component: (await import('./store/products')).Products }) },
      { path: 'produtos/:id', lazy: async () => ({ Component: (await import('./store/product')).ProductPage }) },
      // A demonstração não pede senha e não tem serviços para mostrar. A comparação fica escrita aqui para o build descartar o outro lado.
      ...(import.meta.env.MODE === 'demo' ? [
        { path: 'entrar', lazy: async () => ({ Component: (await demo()).Enter }) },
        { path: 'criar-conta', lazy: async () => ({ Component: (await demo()).Enter }) },
        { path: 'creditos', lazy: async () => ({ Component: (await demo()).Credits }) },
      ] : [
        { path: 'entrar', lazy: async () => ({ Component: (await account()).Login }) },
        { path: 'criar-conta', lazy: async () => ({ Component: (await account()).Register }) },
        { path: 'saude', lazy: async () => ({ Component: (await import('./store/public-health')).PublicHealth }) },
      ]),
      {
        lazy: async () => ({ Component: (await account()).RequireUser }),
        children: [
          { path: 'checkout', lazy: async () => ({ Component: (await import('./store/checkout')).Checkout }) },
          { path: 'pedidos', lazy: async () => ({ Component: (await import('./store/orders')).Orders }) },
          { path: 'pedidos/:id', lazy: async () => ({ Component: (await import('./store/orders')).OrderPage }) },
          { path: 'pedidos/:id/pagamento', lazy: async () => ({ Component: (await import('./store/payment')).Payment }) },
          { path: 'conta', lazy: async () => ({ Component: (await account()).Account }) },
        ],
      },
      { path: '*', element: <NotFound /> },
    ],
  },
  ...(import.meta.env.MODE === 'demo' ? [] : [{ path: 'admin/*', lazy: async () => ({ Component: (await import('./admin/admin')).Admin }), errorElement: <Broken /> }]),
]);

void boot(client, [animations()], () => createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={client}>
      <AuthProvider>
        <LazyMotion features={animations} strict><RouterProvider router={router} /></LazyMotion>
      </AuthProvider>
    </QueryClientProvider>
  </StrictMode>,
));
