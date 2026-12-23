import { describe, expect, it } from 'vitest';
import { change } from './parts';

describe('change', () => {
  it.each([['150', '100', 50], ['50', '100', -50], ['100', '100', 0], [0, 10, -100], ['100.4', '100', 0], [4, 3, 33]])(
    'from %s against %s is %i%%', (now, before, percent) => {
      expect(change(now, before)).toBe(percent);
    });

  it('has no value without a previous period', () => {
    expect(change('10', '0')).toBeNull();
    expect(change('10', '0.00')).toBeNull();
  });
});
