import { createHash } from 'node:crypto';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { extname, resolve } from 'node:path';
import type { Plugin } from 'vite';

const root = resolve(import.meta.dirname, '../..');
const media = resolve(root, 'services/catalog/src/main/resources/media');
const read = (name: string) => JSON.parse(readFileSync(resolve(root, `services/catalog/src/main/resources/demo/${name}.json`), 'utf8')) as unknown;

/** O mesmo id que o catálogo gera em Java (UUID.nameUUIDFromBytes). */
function uuid(key: string) {
  const bytes = createHash('md5').update(key).digest();
  bytes[6] = (bytes[6]! & 0x0f) | 0x30;
  bytes[8] = (bytes[8]! & 0x3f) | 0x80;
  return bytes.toString('hex').replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5');
}

interface SeedProduct { slug: string; categories: string[]; images: { url: string }[] }

function data() {
  const products = read('products') as SeedProduct[];
  const credits = [...readFileSync(resolve(root, 'docs/licenses.md'), 'utf8').matchAll(/^\| `([\w-]+)` \| \[([^\]]+)\]\((https:\/\/images\.unsplash\.com\/[^)]+)\) \|/gm)]
    .map(([, use, name, url]) => ({ use, name, url }));
  return {
    products: products.map(product => ({ ...product, id: uuid(`product:${product.slug}`) })),
    categories: [...new Set(products.flatMap(product => product.categories))].map(slug => ({ slug, id: uuid(`category:${slug}`) })),
    reviews: read('reviews'),
    credits,
  };
}

/** As duas maiores fotos da abertura (posições 0 e 4 do mosaico) baixam antes do JavaScript. Adiantar as outras atrasa a primeira tela no celular. */
function preloads() {
  const products = read('products') as SeedProduct[];
  return [0, 4].map(index => {
    const base = products[index]!.images[0]!.url.replace('/api/v1/media/', '/media/').replace(/-800\.webp$/, '');
    const sources = [400, 800, 1600].map(width => `${base}-${width}.webp ${width}w`).join(', ');
    return `<link rel="preload" as="image" imagesrcset="${sources}" imagesizes="(min-width: 768px) 34vh, 42vw" fetchpriority="high" />`;
  }).join('\n    ');
}

const DATA = 'virtual:demo-data';
const TYPES: Record<string, string> = { '.webp': 'image/webp' };

/**
 * Versão de demonstração: a loja inteira no navegador, sem API.
 * Troca o transporte de rede por respostas de exemplo e leva os produtos, as avaliações e as fotos do catálogo.
 */
export function demo(): Plugin {
  return {
    name: 'demo',
    enforce: 'pre',
    async resolveId(source, importer, options) {
      if (source === DATA) return `\0${DATA}`;
      if (!source.endsWith('/transport')) return null;
      const found = await this.resolve(source, importer, { ...options, skipSelf: true });
      return found?.id.replaceAll('\\', '/').endsWith('/src/lib/transport.ts') ? resolve(import.meta.dirname, '../src/demo/transport.ts') : found;
    },
    load(id) {
      return id === `\0${DATA}` ? `export default ${JSON.stringify(data())}` : null;
    },
    transformIndexHtml: {
      order: 'pre',
      handler: html => html.replace('</title>', '</title>\n    <meta name="robots" content="noindex, nofollow" />'),
    },
    generateBundle: {
      order: 'post',
      handler(_, bundle) {
        for (const name of readdirSync(media)) this.emitFile({ type: 'asset', fileName: `media/${name}`, source: readFileSync(resolve(media, name)) });
        this.emitFile({ type: 'asset', fileName: 'vercel.json', source: readFileSync(resolve(import.meta.dirname, 'vercel.json')) });
        const page = bundle['index.html'];
        if (page?.type !== 'asset') throw new Error('index.html não foi gerado');
        const html = String(page.source);
        // As outras rotas abrem por uma página sem as fotos do início.
        this.emitFile({ type: 'asset', fileName: 'app.html', source: html });
        page.source = html.replace('</title>', `</title>\n    ${preloads()}`);
      },
    },
    configureServer(server) {
      server.middlewares.use('/media', (request, response, next) => {
        const name = (request.url ?? '').slice(1).split('?')[0]!;
        const file = resolve(media, name);
        if (!/^[\w-]+\.webp$/.test(name) || !existsSync(file)) return next();
        response.setHeader('Content-Type', TYPES[extname(name)]!);
        response.end(readFileSync(file));
      });
    },
    /** Responde como a hospedagem: mesmos cabeçalhos e a mesma página para as rotas. */
    configurePreviewServer(server) {
      const config = JSON.parse(readFileSync(resolve(import.meta.dirname, 'vercel.json'), 'utf8')) as { headers: { source: string; headers: { key: string; value: string }[] }[] };
      server.middlewares.use((request, response, next) => {
        const path = (request.url ?? '/').split('?')[0]!;
        for (const rule of config.headers) {
          if (new RegExp(`^${rule.source}$`).test(path)) rule.headers.forEach(header => response.setHeader(header.key, header.value));
        }
        if (path !== '/' && !extname(path)) request.url = '/app.html';
        next();
      });
    },
  };
}
