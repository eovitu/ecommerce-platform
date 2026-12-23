import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { expect, type APIRequestContext, type Page } from '@playwright/test';

export const API = 'http://localhost:8080/api/v1';

/** Conta de administrador criada pelo dev.ps1. O valor nunca aparece no relatório. */
export function admin() {
  const env = readFileSync(fileURLToPath(new URL('../../../.env', import.meta.url)), 'utf8');
  const read = (name: string) => env.match(new RegExp(`^${name}=(.*)$`, 'm'))?.[1]?.trim() ?? '';
  return { email: read('ADMIN_EMAIL'), password: read('ADMIN_PASSWORD') };
}

export async function adminApi(request: APIRequestContext) {
  const login = await request.post(`${API}/auth/login`, { data: admin() });
  expect(login.ok()).toBe(true);
  const headers = { Authorization: `Bearer ${((await login.json()) as { accessToken: string }).accessToken}` };
  return {
    async product(name: string, stock: number) {
      const categories = (await (await request.get(`${API}/categories`)).json()) as { items: { id: string }[] };
      const created = await request.post(`${API}/admin/products`, { headers, data: { name, description: 'Produto criado por um teste.', price: '10.00', categoryIds: [categories.items[0]!.id], images: [] } });
      expect(created.status()).toBe(201);
      const { id } = (await created.json()) as { id: string };
      // O estoque só conhece o produto depois que o evento chega.
      await expect(async () => {
        const added = await request.post(`${API}/admin/stock/${id}/replenishments`, { headers: { ...headers, 'Idempotency-Key': crypto.randomUUID() }, data: { quantity: stock, reason: 'Teste de ponta a ponta' } });
        expect(added.ok()).toBe(true);
      }).toPass({ timeout: 15_000 });
      return id;
    },
    archive: (id: string) => request.post(`${API}/admin/products/${id}/archive`, { headers }),
  };
}

export async function register(page: Page) {
  const email = `teste-${crypto.randomUUID()}@exemplo.local`;
  await page.getByLabel('Nome').fill('Pessoa de Teste');
  await page.getByLabel('E-mail').fill(email);
  await page.getByLabel('Senha').fill(`Aa1!${crypto.randomUUID()}`);
  await page.getByRole('button', { name: 'Criar conta' }).click();
  return email;
}
export const heading = (page: Page, name: string | RegExp) => page.getByRole('heading', { level: 1, name });
