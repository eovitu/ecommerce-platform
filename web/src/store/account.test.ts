import { describe, expect, it } from 'vitest';
import { safeReturn } from './account';

describe('safeReturn', () => {
  it.each(['/', '/checkout', '/pedidos/1/pagamento?x=1#y'])('keeps the local path %s', path => {
    expect(safeReturn(path)).toBe(path);
  });

  it.each([null, '', 'checkout', '//evil.com', '/\\evil.com', 'https://evil.com', 'javascript:alert(1)'])('sends %j to the home page', target => {
    expect(safeReturn(target)).toBe('/');
  });

  // O navegador apaga TAB e quebras de linha da URL: "/\t/evil.com" vira "//evil.com".
  it.each(['/\t/evil.com', '/\n/evil.com', '/\r/evil.com', '/\t\\evil.com'])('rejects %j, which the browser reads as another host', target => {
    expect(safeReturn(target)).toBe('/');
  });
});
