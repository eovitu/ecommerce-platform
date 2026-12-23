import { act, cleanup, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { clockOffset, Countdown, formatLeft } from './countdown';

const SERVER_NOW = Date.parse('2026-12-22T12:00:00Z');
const at = (seconds: number) => new Date(SERVER_NOW + seconds * 1000).toISOString();

describe('formatLeft', () => {
  it.each([[900_000, '15:00'], [61_000, '01:01'], [60_001, '01:01'], [999, '00:01'], [0, '00:00'], [-5000, '00:00']])('shows %i ms as %s', (ms, text) => {
    expect(formatLeft(ms)).toBe(text);
  });
});

describe('clockOffset', () => {
  it('is server time minus the moment the response arrived', () => {
    expect(clockOffset(at(0), SERVER_NOW + 300_000)).toBe(-300_000);
    expect(clockOffset(at(0), SERVER_NOW - 300_000)).toBe(300_000);
  });
});

describe('Countdown', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  function start(secondsLeft: number, skew = 0) {
    // O relógio do aparelho está errado em `skew` segundos.
    vi.setSystemTime(SERVER_NOW + skew * 1000);
    const onEnd = vi.fn();
    const offset = clockOffset(at(0), Date.now());
    const view = render(<Countdown expiresAt={at(secondsLeft)} createdAt={at(secondsLeft - 900)} offset={offset} onEnd={onEnd} />);
    const shown = () => screen.getByRole('timer').querySelector('.sr-only')?.textContent;
    const pass = (seconds: number) => act(() => vi.advanceTimersByTime(seconds * 1000));
    const announced = () => view.container.querySelector('[aria-live="assertive"]')?.textContent;
    return { onEnd, shown, pass, announced };
  }

  it.each([0, 300, -300])('counts the same with the device clock off by %i s', skew => {
    const { shown, pass, onEnd } = start(600, skew);
    expect(shown()).toBe('10:00');
    pass(61);
    expect(shown()).toBe('08:59');
    expect(onEnd).not.toHaveBeenCalled();
  });

  it('calls onEnd a single time', () => {
    const { onEnd, shown, pass } = start(3);
    pass(2);
    expect(onEnd).not.toHaveBeenCalled();
    pass(30);
    expect(shown()).toBe('00:00');
    expect(onEnd).toHaveBeenCalledTimes(1);
  });

  it('announces 5 minutes, 2 minutes and 30 seconds', () => {
    const { announced, pass } = start(302);
    expect(announced()).toBe('');
    pass(2);
    expect(announced()).toBe('Faltam 5 minutos para a reserva acabar.');
    pass(179);
    expect(announced()).toBe('Faltam 5 minutos para a reserva acabar.');
    pass(1);
    expect(announced()).toBe('Faltam 2 minutos para a reserva acabar.');
    pass(90);
    expect(announced()).toBe('Faltam 30 segundos para a reserva acabar.');
  });

  it('does not announce marks that had already passed when it opened', () => {
    const { announced, pass } = start(100);
    pass(10);
    expect(announced()).toBe('');
  });
});
