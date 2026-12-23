import { describe, expect, it } from 'vitest';
import { toCents } from './format';

describe('toCents', () => {
  it.each([
    ['349.90', 34990], ['349.9', 34990], ['349', 34900], ['0.07', 7], ['19.99', 1999], ['1234567.89', 123456789],
  ])('reads %s as %i cents', (price, cents) => {
    expect(toCents(price)).toBe(cents);
  });
});
