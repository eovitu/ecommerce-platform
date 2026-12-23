import { fileURLToPath } from 'node:url';
import { expect, test } from '@playwright/test';
import { admin, heading } from './support';

const PHOTO = fileURLToPath(new URL('./photo.jpg', import.meta.url));

test('cria um produto, envia a foto, repõe o estoque e ele chega à loja', async ({ page }) => {
  const { email, password } = admin();
  const name = `Tapete de teste ${Date.now()}`;
  await page.goto('/admin');
  await page.getByLabel('E-mail').fill(email);
  await page.getByLabel('Senha').fill(password);
  await page.getByRole('main').getByRole('button', { name: 'Entrar' }).click();
  await expect(heading(page, 'Visão geral')).toBeVisible();

  await page.getByRole('link', { name: 'Produtos', exact: true }).click();
  await page.getByRole('link', { name: 'Novo produto' }).click();
  await page.getByLabel('Nome').fill(name);
  await page.getByLabel('Descrição').fill('Criado pelo teste do painel.');
  await page.getByLabel('Preço em reais').fill('1.234,56');
  await page.getByText('Mesa', { exact: true }).click();
  await page.getByRole('button', { name: 'Criar produto' }).click();
  await expect(heading(page, name)).toBeVisible();

  await page.getByLabel(/Nova foto/).setInputFiles(PHOTO);
  await page.getByLabel('O que a foto mostra').fill('Um quadrado liso');
  await page.getByRole('button', { name: 'Enviar foto' }).click();
  const photo = page.getByRole('main').getByRole('img', { name: 'Um quadrado liso' });
  await expect(photo).toBeVisible();
  await expect.poll(() => photo.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);
  const id = page.url().split('/').pop()!;

  await page.getByRole('link', { name: 'Estoque', exact: true }).click();
  await page.getByLabel('Buscar pelo nome').fill(name);
  await page.getByRole('button', { name: `Repor ${name}` }).click({ timeout: 20_000 });
  await page.getByLabel('Quantas unidades chegaram').fill('3');
  await page.getByLabel('Motivo').fill('Teste do painel');
  await page.getByRole('button', { name: 'Somar ao estoque' }).click();
  await expect(page.getByText('3 unidades somadas.')).toBeVisible();

  await page.goto(`/produtos/${id}`);
  await expect(page.getByText(/R\$\s1\.234,56/)).toBeVisible();
  // Poucas unidades, então o aviso já aparece.
  await expect(page.getByText('Últimas unidades')).toBeVisible();

  await page.goto(`/admin/produtos/${id}`);
  await page.getByRole('button', { name: 'Arquivar' }).click();
  await page.getByRole('button', { name: 'Arquivar produto' }).click();
  await expect(page.getByText('Este produto está arquivado')).toBeVisible();
  // O cache só solta o produto quando o evento chega, uma fração de segundo depois.
  await expect(async () => {
    await page.goto(`/produtos/${id}`);
    await expect(page.getByText('Esse produto não está mais aqui')).toBeVisible({ timeout: 2_000 });
  }).toPass({ timeout: 15_000 });

  await page.goto('/admin/saude');
  await expect(heading(page, 'Tudo no ar')).toBeVisible();
  await expect(page.getByText('PostgreSQL').first()).toBeVisible();
});
