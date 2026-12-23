import { describe, expect, it } from 'vitest';
import { parsePrice } from './product-editor';

describe('parsePrice', () => {
  it.each([
    ['349,90', '349.90'], ['1.234,56', '1234.56'], ['1234.56', '1234.56'], ['R$ 1.234,5', '1234.50'], ['7', '7.00'], [' 0,01 ', '0.01'],
  ])('reads %j as %s', (text, price) => {
    expect(parsePrice(text)).toBe(price);
  });

  it.each(['', '0', '0,00', '-1', 'abc', '1,234', '1,2,3', '12345678', '1e3'])('rejects %j', text => {
    expect(parsePrice(text)).toBeNull();
  });

  // Quem digita "1.234" no Brasil quer mil duzentos e trinta e quatro: recusar serve, virar 1,23 não.
  it('does not turn "1.234" into a price a thousand times smaller', () => {
    expect([null, '1234.00']).toContain(parsePrice('1.234'));
  });
});
