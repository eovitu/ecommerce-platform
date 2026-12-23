import { describe, expect, it } from 'vitest';
import type { ServiceState } from '@/store/public-health';
import { ago, summary } from './health';

const services = (...states: ServiceState[]) => states.map(state => ({ state }));

describe('summary', () => {
  it.each([
    [services(), 'Sem dados ainda'],
    [services('UP', 'UP'), 'Tudo no ar'],
    [services('SLOW', 'UP'), 'Um serviço lento'],
    [services('SLOW', 'SLOW'), '2 serviços lentos'],
    [services('DOWN', 'SLOW'), 'Um serviço fora'],
    [services('DOWN', 'DOWN'), '2 serviços fora'],
  ])('describes %j as %s', (list, text) => {
    expect(summary(list)).toBe(text);
  });

  it('does not say everything is up when a state is unknown', () => {
    expect(summary(services('UP', 'UNKNOWN'))).not.toBe('Tudo no ar');
  });
});

describe('ago', () => {
  const now = Date.parse('2026-12-22T12:00:00Z');
  const before = (seconds: number) => new Date(now - seconds * 1000).toISOString();

  it.each([[0, 'há 0 s'], [59, 'há 59 s'], [60, 'há 1 min'], [3599, 'há 59 min'], [3600, 'há 1 h'], [86_399, 'há 23 h'], [172_800, 'há 2 d'], [-30, 'há 0 s']])(
    'shows %i s ago as %s', (seconds, text) => {
      expect(ago(before(seconds), now)).toBe(text);
    });

  it('says never without a date', () => {
    expect(ago(null, now)).toBe('nunca');
  });
});
