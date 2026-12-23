import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import { fakeApi, order, products } from './api';

const product = products[0]!;
const OPEN = ['/', '/produtos', `/produtos/${product.id}`, '/entrar', '/criar-conta', '/saude', '/nada'];
const SIGNED = ['/checkout', '/pedidos', `/pedidos/${order.id}`, `/pedidos/${order.id}/pagamento`, '/conta', '/admin', '/admin/vendas', '/admin/pedidos', '/admin/produtos', `/admin/produtos/${product.id}`, '/admin/estoque', '/admin/clientes', '/admin/saude'];

for (const path of [...OPEN, ...SIGNED]) {
  const name = path.replaceAll(/[0-9a-f]{8}-[0-9a-f-]+/g, 'id');
  test(`${name}: abre sem erro, sem sobra na largura e sem falha de acessibilidade`, async ({ page }) => {
    const problems: string[] = [];
    page.on('pageerror', error => problems.push(error.message));
    page.on('console', message => { if (message.type() === 'error') problems.push(message.text()); });
    await page.clock.setFixedTime('2026-12-23T15:00:00Z');
    await page.addInitScript(([signed, cart]) => {
      if (signed) localStorage.setItem('tatil.sessao', '1');
      localStorage.setItem('tatil.carrinho', cart!);
    }, [SIGNED.includes(path) ? '1' : '', JSON.stringify([{ productId: product.id, name: product.name, price: product.price, image: product.images[0], quantity: 1 }])]);
    await fakeApi(page);
    await page.goto(path);
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await page.waitForLoadState('networkidle');
    // Passa por toda a página, para as partes que só carregam ao rolar entrarem na conferência.
    await page.evaluate(async () => {
      for (let y = 0; y < document.documentElement.scrollHeight; y += innerHeight) {
        scrollTo(0, y);
        await new Promise(done => requestAnimationFrame(() => requestAnimationFrame(done)));
      }
    });
    await page.waitForLoadState('networkidle');
    expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth)).toBeLessThanOrEqual(0);
    const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa']).analyze();
    expect(violations.map(violation => `${violation.id}: ${violation.nodes.map(node => node.target.join(' ')).join(', ')}`)).toEqual([]);
    expect(problems).toEqual([]);
  });
}
