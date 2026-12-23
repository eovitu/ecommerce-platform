import { fileURLToPath } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';
import { demo } from './demo/plugin.ts';

export default defineConfig(({ mode }) => ({
  plugins: [react(), tailwindcss(), ...(mode === 'demo' ? [demo()] : [])],
  // Origem vazia: na demonstração as fotos saem do próprio site.
  ...(mode === 'demo' && { build: { outDir: 'dist-demo' }, define: { 'import.meta.env.VITE_API_ORIGIN': '""' } }),
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  // A API só aceita esta origem.
  server: { port: 3000, strictPort: true },
  // A demonstração usa outra porta para conviver com a plataforma no ar.
  preview: { port: mode === 'demo' ? 3100 : 3000, strictPort: true },
  test: { environment: 'jsdom', include: ['src/**/*.test.{ts,tsx}'] },
}));
