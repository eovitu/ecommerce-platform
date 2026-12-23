import { defineConfig, devices } from '@playwright/test';

/** Com DEMO_URL, os testes rodam na demonstração publicada em vez da local. */
const published = process.env.DEMO_URL;

/** A loja de demonstração (`npm run build:demo`), servida sem nenhuma API. */
export default defineConfig({
  testDir: './e2e/demo',
  timeout: 60_000,
  fullyParallel: true,
  workers: 4,
  forbidOnly: !!process.env.CI,
  reporter: 'list',
  use: { actionTimeout: 15_000, baseURL: published ?? 'http://localhost:3100', locale: 'pt-BR', timezoneId: 'America/Sao_Paulo', trace: 'retain-on-failure' },
  webServer: published ? undefined : { command: 'npm run preview:demo', url: 'http://localhost:3100', reuseExistingServer: !process.env.CI },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'] } },
    { name: 'mobile', use: { ...devices['Pixel 7'] } },
  ],
});
