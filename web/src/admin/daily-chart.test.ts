import { describe, expect, it } from 'vitest';
import { niceTop } from './daily-chart';

describe('niceTop', () => {
  it.each([[0, 1], [-5, 1], [1, 1], [1.2, 2], [2, 2], [2.2, 2.5], [3, 5], [5.01, 10], [349.9, 500], [1000, 1000], [1001, 2000], [0.3, 0.5]])(
    'rounds %d up to %d', (max, top) => {
      expect(niceTop(max)).toBeCloseTo(top, 10);
    });
});
