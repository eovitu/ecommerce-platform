import { defineConfig, devices } from '@playwright/test';

/**
 * screens-*: cada tela com uma API de mentira, sem subir a plataforma.
 * flows: a compra e o painel na plataforma de verdade, que precisa estar no ar (./dev.ps1 up).
 */
export default defineConfig({
  timeout: 90_000,
  forbidOnly: !!process.env.CI,
  reporter: 'list',
  use: { actionTimeout: 15_000, baseURL: 'http://localhost:3000', locale: 'pt-BR', timezoneId: 'America/Sao_Paulo', trace: 'retain-on-failure' },
  // Quem estiver na porta 3000 é aproveitado: o servidor de desenvolvimento ou a loja no contêiner.
  webServer: { command: 'npx vite preview', url: 'http://localhost:3000', reuseExistingServer: true },
  projects: [
    { name: 'screens-desktop', testDir: './e2e/screens', fullyParallel: true, use: { ...devices['Desktop Chrome'], contextOptions: { reducedMotion: 'reduce' } } },
    { name: 'screens-mobile', testDir: './e2e/screens', fullyParallel: true, use: { ...devices['Pixel 7'], contextOptions: { reducedMotion: 'reduce' } } },
    // Um por vez: o cadastro e o login têm limite de tentativas por IP.
    { name: 'flows', testDir: './e2e/flows', use: { ...devices['Desktop Chrome'] } },
  ],
  workers: process.argv.some(argument => argument.endsWith('flows')) ? 1 : 4,
});
