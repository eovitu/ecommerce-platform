import AxeBuilder from '@axe-core/playwright';
import { expect, test as base, type Page } from '@playwright/test';

/** Nada pode sair do endereço da loja, nem quebrar ou esbarrar na política de segurança. */
const test = base.extend<{ quiet: void }>({
  quiet: [async ({ page, baseURL }, use) => {
    const problems: string[] = [];
    page.on('request', request => {
      const { origin, pathname } = new URL(request.url());
      if (origin !== baseURL || pathname.startsWith('/api') || request.method() !== 'GET') problems.push(`${request.method()} ${request.url()}`);
    });
    page.on('pageerror', error => problems.push(error.message));
    page.on('console', message => { if (message.type() === 'error') problems.push(message.text()); });
    await use();
    expect(problems).toEqual([]);
  }, { auto: true }],
});
const heading = (page: Page, name: string) => page.getByRole('heading', { level: 1, name });

async function pay(page: Page, answer: string) {
  await page.getByRole('main').locator('label', { hasText: answer }).click();
  await expect(page.getByRole('radio', { name: new RegExp(answer) })).toBeChecked();
  await page.getByRole('button', { name: /^Pagar/ }).click();
}
async function buy(page: Page) {
  await page.getByRole('button', { name: 'Adicionar ao carrinho' }).click();
  await page.goto('/checkout');
  await expect(heading(page, 'Entrar')).toBeVisible();
  await expect(page.locator('input[type=password], input[type=email]')).toHaveCount(0);
  await page.getByRole('button', { name: 'Entrar como Marina' }).click();
  await page.getByRole('button', { name: 'Reservar e pagar' }).click();
  await expect(page.getByRole('timer')).toContainText(/14:\d\d/);
}

test('busca com erro de digitação, compra, é recusado e paga', async ({ page }) => {
  await page.goto('/');
  await expect(heading(page, 'Coisas boas de tocar e de ouvir')).toBeVisible();
  await expect(page.getByText('Demonstração: dados de exemplo, sem pagamento real')).toBeVisible();
  await page.getByRole('button', { name: 'Buscar' }).click();
  await page.getByRole('combobox').fill('tevlado');
  await expect(page.getByRole('option', { name: /Teclado/ }).first()).toBeVisible();
  await page.keyboard.press('Enter');
  const results = page.getByRole('region', { name: 'Resultados' });
  await expect(results.getByRole('link', { name: /Teclado/ }).first()).toBeVisible();
  await results.getByRole('link', { name: /Teclado Areia/ }).click();
  await expect(heading(page, 'Teclado Areia')).toBeVisible();
  await expect(page.getByRole('region', { name: 'Quem já usa' }).getByText(/\d avaliaç/)).toBeAttached();
  await buy(page);
  await page.reload();
  await expect(page.getByRole('timer')).toContainText(/14:\d\d/);

  await pay(page, 'Recusar');
  await expect(heading(page, 'Pagamento recusado')).toBeVisible();
  await page.getByRole('button', { name: 'Tentar de novo' }).click();
  await pay(page, 'Aprovar');
  await expect(heading(page, 'Sua compra foi aprovada')).toBeVisible();
  await page.getByRole('link', { name: 'Ver o pedido' }).click();
  await expect(heading(page, 'Pagamento aprovado')).toBeVisible();
  await page.goto('/pedidos');
  await expect(page.getByRole('main').getByText('Pago', { exact: true })).toBeVisible();
});

test('a tela de carregamento dura de 1 a 3 segundos e deixa tudo no cache', async ({ page }) => {
  await page.addInitScript(() => {
    new MutationObserver((_, observer) => {
      const screen = document.getElementById('carregando');
      if (!screen?.classList.contains('carregando-saindo')) return;
      (window as unknown as { left: number }).left = performance.now();
      observer.disconnect();
    }).observe(document, { subtree: true, childList: true, attributes: true, attributeFilter: ['class'] });
  });
  const left = async () => {
    await expect(page.locator('#carregando')).toHaveCount(0);
    return page.evaluate(() => (window as unknown as { left: number }).left);
  };
  await page.goto('/', { waitUntil: 'commit' });
  await expect(page.getByRole('status', { name: 'Carregando a loja' })).toBeVisible();
  const first = await left();
  expect(first).toBeGreaterThanOrEqual(990);
  expect(first).toBeLessThan(3500);
  const downloaded = () => page.evaluate(() => performance.getEntriesByType('resource')
    .filter(entry => entry.name.includes('/media/') && (entry as PerformanceResourceTiming).transferSize > 0).length);
  // As fotos das próximas telas também chegam, sem ninguém rolar a página. O cabo é o último da lista.
  await expect.poll(() => page.evaluate(() => performance.getEntriesByType('resource').some(entry => entry.name.includes('/media/cabo-trancado-1-')))).toBe(true);
  await page.reload();
  expect(await left()).toBeLessThan(1000);
  expect(await downloaded()).toBe(0);
});

test('na abertura, a foto só aparece depois de decodificada', async ({ page }) => {
  let release = () => {};
  const held = new Promise<void>(done => { release = done; });
  await page.route(/\/media\/mouse-sem-fio-1-/, async route => { await held; await route.continue(); });
  await page.goto('/', { waitUntil: 'commit' });
  const photo = (name: string) => page.locator(`section img[src*="${name}"]`).first().locator('xpath=ancestor::div[1]');
  await expect(photo('fone-grafite')).toHaveCSS('opacity', '1');
  await expect(photo('mouse-sem-fio')).toHaveCSS('opacity', '0');
  release();
  await expect(photo('mouse-sem-fio')).toHaveCSS('opacity', '1');
});

test('sem rolagem lateral, as setas percorrem a coleção inteira', async ({ page }) => {
  await page.setViewportSize({ width: 900, height: 800 });
  await page.goto('/');
  const section = page.getByRole('region', { name: 'A coleção inteira cabe numa mesa' });
  const next = section.getByRole('button', { name: 'Próximos produtos' });
  const back = section.getByRole('button', { name: 'Produtos anteriores' });
  await expect(back).toHaveAttribute('aria-disabled', 'true');
  await next.click();
  await expect(back).toHaveAttribute('aria-disabled', 'false');
  const last = section.getByRole('listitem').last();
  await expect(async () => {
    await next.click();
    await expect(next).toHaveAttribute('aria-disabled', 'true', { timeout: 1500 });
  }).toPass();
  // Só a posição lateral importa: a altura depende de onde a página parou.
  await expect.poll(async () => { const box = await last.boundingBox(); return box!.x >= 0 && box!.x + box!.width <= 900; }).toBe(true);
  await back.click();
  await expect(next).toHaveAttribute('aria-disabled', 'false');
});

test('a última unidade acaba depois da compra e o banco pode atrasar', async ({ page }) => {
  await page.goto('/produtos?q=menta');
  await page.getByRole('region', { name: 'Resultados' }).getByRole('link', { name: /Teclado Menta/ }).click();
  await expect(heading(page, 'Teclado Menta')).toBeVisible();
  const address = page.url();
  await buy(page);
  await pay(page, 'Atrasar');
  await expect(heading(page, 'O banco está demorando')).toBeVisible();
  await page.goto(address);
  await expect(heading(page, 'Teclado Menta')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Adicionar ao carrinho' })).toHaveCount(0);
});

test('nada de sessão ou pedido passa para outra aba, e sair volta ao início', async ({ page }) => {
  await page.goto('/entrar?voltar=/conta');
  await page.getByRole('button', { name: 'Entrar como Marina' }).click();
  await expect(page).toHaveURL('/conta');
  await expect(page.locator('input[type=password]')).toHaveCount(0);
  await page.getByLabel('Nome').fill('Texto digitado');
  await page.getByRole('button', { name: /^Salvar/ }).click();
  expect(await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]))).not.toContain('Texto digitado');
  await page.getByRole('button', { name: 'Sair de todos os aparelhos' }).click();
  await expect(page).toHaveURL('/');
});

for (const path of ['/', '/produtos', '/entrar', '/creditos', '/pedidos', '/admin', '/nada']) {
  test(`${path} abre pelo endereço, com cabeçalhos e sem falha de acessibilidade`, async ({ page }) => {
    await page.emulateMedia({ reducedMotion: 'reduce' });
    const response = await page.goto(path);
    expect(response!.headers()).toMatchObject({ 'x-robots-tag': 'noindex, nofollow', 'x-content-type-options': 'nosniff', 'content-security-policy': expect.stringContaining("connect-src 'none'") });
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await page.waitForLoadState('networkidle');
    if (path === '/creditos') expect(await page.getByRole('main').getByRole('listitem').count()).toBeGreaterThan(14);
    if (path === '/admin') await expect(heading(page, 'Essa página não existe')).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa']).analyze();
    expect(violations.map(violation => `${violation.id}: ${violation.nodes.map(node => node.target.join(' ')).join(', ')}`)).toEqual([]);
  });
}
