import { expect, test } from '@playwright/test';
import { adminApi, heading, register } from './support';

test('busca com erro de digitação, compra e paga', async ({ page }) => {
  await page.goto('/');
  await page.getByRole('button', { name: 'Buscar' }).click();
  await page.getByRole('combobox').fill('tecldo areia');
  await page.keyboard.press('Enter');
  await page.getByRole('region', { name: 'Resultados' }).getByRole('link', { name: /Teclado Areia/ }).click();
  await expect(heading(page, 'Teclado Areia')).toBeVisible();
  await page.getByRole('button', { name: 'Adicionar ao carrinho' }).click();
  await page.getByRole('button', { name: 'Ver carrinho' }).click();
  await page.getByRole('dialog', { name: 'Carrinho' }).getByRole('button', { name: 'Finalizar compra' }).click();

  // Sem sessão, passa pelo cadastro e volta para onde estava.
  await expect(heading(page, 'Entrar')).toBeVisible();
  await page.getByRole('main').getByRole('link', { name: 'Criar conta' }).click();
  await register(page);
  await page.getByRole('button', { name: 'Reservar e pagar' }).click();

  const timer = page.getByRole('timer');
  await expect(timer).toContainText(/14:\d\d/);
  await page.reload();
  await expect(timer).toContainText(/14:\d\d/);

  await page.getByRole('main').locator('label', { hasText: 'Recusar' }).click();
  await expect(page.getByRole('radio', { name: /Recusar/ })).toBeChecked();
  await page.getByRole('button', { name: /^Pagar/ }).click();
  await expect(heading(page, 'Pagamento recusado')).toBeVisible({ timeout: 20_000 });
  await page.getByRole('button', { name: 'Tentar de novo' }).click();
  await page.getByRole('main').locator('label', { hasText: 'Aprovar' }).click();
  await expect(page.getByRole('radio', { name: /Aprovar/ })).toBeChecked();
  await page.getByRole('button', { name: /^Pagar/ }).click();
  await expect(heading(page, 'Sua compra foi aprovada')).toBeVisible({ timeout: 20_000 });

  await page.getByRole('link', { name: 'Ver o pedido' }).click();
  await expect(heading(page, 'Pagamento aprovado')).toBeVisible();
  await page.goto('/pedidos');
  await expect(page.getByRole('main').getByText('Pago', { exact: true })).toBeVisible();
});

test('duas pessoas disputam a última unidade e uma leva', async ({ browser, request }) => {
  const api = await adminApi(request);
  const id = await api.product(`Última unidade ${Date.now()}`, 1);
  try {
    const pages = await Promise.all([0, 1].map(async () => (await browser.newContext()).newPage()));
    for (const page of pages) {
      await page.goto('/criar-conta');
      await register(page);
      await expect(page).toHaveURL('/');
      await page.goto(`/produtos/${id}`);
      await page.getByRole('button', { name: 'Adicionar ao carrinho' }).click({ timeout: 20_000 });
      await page.goto('/checkout');
      await expect(page.getByRole('button', { name: 'Reservar e pagar' })).toBeEnabled();
    }
    await Promise.all(pages.map(page => page.getByRole('button', { name: 'Reservar e pagar' }).click()));
    const results = await Promise.all(pages.map(async page => {
      const won = page.getByRole('timer');
      const lost = page.getByRole('alert').getByText('Alguém levou antes');
      await expect(won.or(lost)).toBeVisible();
      return won.isVisible();
    }));
    expect(results.filter(Boolean)).toHaveLength(1);
  } finally {
    await api.archive(id);
  }
});

test('a sessão sobrevive ao F5 e termina ao sair', async ({ page }) => {
  await page.goto('/criar-conta?voltar=/conta');
  const email = await register(page);
  // O formulário de cadastro também tem um campo de e-mail.
  await expect(page).toHaveURL('/conta');
  await expect(page.getByLabel('E-mail')).toHaveValue(email);
  await page.reload();
  await expect(page.getByLabel('E-mail')).toHaveValue(email);
  await page.goto('/admin');
  await expect(page.getByText('O painel é só da equipe')).toBeVisible();
  await page.goto('/conta');
  await page.getByRole('button', { name: 'Sair de todos os aparelhos' }).click();
  await expect(page).toHaveURL('/');
  await page.goto('/pedidos');
  await expect(heading(page, 'Entrar')).toBeVisible();
});
