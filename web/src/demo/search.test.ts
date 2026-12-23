import { describe, expect, it } from 'vitest';
import { distance, score } from './search';

describe('search', () => {
  it('counts swapped neighbours as one mistake', () => expect(distance('tevlado', 'teclado')).toBe(1));
  it('finds a product despite typos and missing accents', () => {
    expect(score('tevlado', 'Teclado Areia', '')).toBeGreaterThan(0);
    expect(score('tecldo areia', 'Teclado Areia', '')).toBeGreaterThan(0);
    expect(score('luminaria', 'Luminária de mesa', '')).toBeGreaterThan(0);
  });
  it('requires every word and ignores unrelated products', () => {
    expect(score('teclado azul', 'Teclado Areia', '')).toBe(0);
    expect(score('tevlado', 'Cabo trançado', 'Um cabo para o seu dia.')).toBe(0);
  });
});
