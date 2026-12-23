import type { QueryClient } from '@tanstack/react-query';
import { productsQuery } from './lib/queries';
import { heroPhotos } from './store/landing/hero';
import { CARD_SIZES, sources } from './ui/photo';

const SHORTEST = 1000;
const LONGEST = 3000;
const LEAVING = 600;
const SEEN = 'tatil.aberta';

const wait = (ms: number) => new Promise<void>(done => setTimeout(done, Math.max(0, ms)));

/** Baixa e decodifica a foto no tamanho que a tela vai pedir. Ela fica no cache do navegador. */
function photo(url: string, sizes: string, later = false) {
  const image = new Image();
  image.fetchPriority = later ? 'low' : 'high';
  image.sizes = sizes;
  const { src, srcSet } = sources(url);
  if (srcSet) image.srcset = srcSet;
  image.src = src;
  return image.decode().catch(() => undefined);
}

/** O que a primeira tela usa: fonte, animações e, no início, os produtos e as fotos da abertura. */
async function essentials(client: QueryClient, chunks: Promise<unknown>[]) {
  const home = async () => {
    if (location.pathname !== '/') return;
    const below = import('./store/landing/below');
    const products = await client.fetchQuery(productsQuery());
    await Promise.all(heroPhotos(products.items).map(({ url, sizes }) => photo(url, sizes)));
    await below;
  };
  await Promise.allSettled([document.fonts.ready, home(), ...chunks]);
}

/** Com a loja já aberta, guarda no cache as próximas telas e as fotos da lista, uma por vez. */
async function warm(client: QueryClient) {
  const connection = (navigator as Navigator & { connection?: { saveData?: boolean } }).connection;
  if (connection?.saveData || location.pathname.startsWith('/admin')) return;
  await Promise.all([import('./store/products'), import('./store/product')]);
  const products = await client.ensureQueryData(productsQuery());
  for (const { images } of products.items) if (images[0]) await photo(images[0].url, CARD_SIZES, true);
}

/**
 * A tela de carregamento já vem no HTML. Na primeira abertura da aba ela dura de 1 a 3 segundos;
 * num F5 sai assim que a loja estiver pronta, porque quase tudo já está no cache.
 */
export async function boot(client: QueryClient, chunks: Promise<unknown>[], render: () => void) {
  let seen = false;
  try {
    seen = sessionStorage.getItem(SEEN) === '1';
    sessionStorage.setItem(SEEN, '1');
  } catch {
    // Armazenamento bloqueado: trata como primeira abertura.
  }
  await Promise.race([
    Promise.all([essentials(client, chunks), wait(seen ? 0 : SHORTEST - performance.now())]),
    wait(LONGEST - performance.now()),
  ]);
  render();
  await wait(60);
  const screen = document.getElementById('carregando');
  screen?.classList.add('carregando-saindo');
  await wait(LEAVING);
  screen?.remove();
  await warm(client).catch(() => undefined);
}
