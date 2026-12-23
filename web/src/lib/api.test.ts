import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Session } from './types';

type Api = typeof import('./api');
let api: Api;
let fetchMock: ReturnType<typeof vi.fn<typeof fetch>>;

const session = (token: string, expiresIn = 900): Session => ({
  accessToken: token, expiresIn, user: { id: 'u1', name: 'Ana', email: 'ana@example.test', roles: ['USER'] },
});
const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } });
const calls = () => fetchMock.mock.calls.map(([url, init]) => ({
  path: String(url).replace('http://localhost:8080/api/v1', ''),
  auth: (init?.headers as Record<string, string>).Authorization,
}));

beforeEach(async () => {
  // O módulo guarda a sessão: cada teste começa com uma cópia nova.
  vi.resetModules();
  localStorage.clear();
  fetchMock = vi.fn<typeof fetch>();
  vi.stubGlobal('fetch', fetchMock);
  api = await import('./api');
});
afterEach(() => vi.unstubAllGlobals());

describe('request', () => {
  it('does not send Authorization on public routes, even with a session', async () => {
    api.setSession(session('old', 0));
    fetchMock.mockResolvedValue(json(200, { items: [] }));
    await api.get('/products');
    expect(calls()).toEqual([{ path: '/products', auth: undefined }]);
  });

  it('refreshes once for concurrent calls with an expired token', async () => {
    api.setSession(session('old', 0));
    fetchMock.mockImplementation(async url => (String(url).endsWith('/auth/refresh') ? json(200, session('new')) : json(200, {})));
    await Promise.all([api.get('/a', { auth: true }), api.get('/b', { auth: true })]);
    expect(calls().filter(call => call.path === '/auth/refresh')).toHaveLength(1);
    expect(calls().filter(call => call.path !== '/auth/refresh').map(call => call.auth)).toEqual(['Bearer new', 'Bearer new']);
  });

  it('refreshes on 401 and repeats the call once', async () => {
    api.setSession(session('old'));
    fetchMock
      .mockResolvedValueOnce(json(401, { code: 'UNAUTHORIZED' }))
      .mockResolvedValueOnce(json(200, session('new')))
      .mockResolvedValueOnce(json(200, { ok: true }));
    await expect(api.get('/users/me', { auth: true })).resolves.toEqual({ ok: true });
    expect(calls()).toEqual([
      { path: '/users/me', auth: 'Bearer old' },
      { path: '/auth/refresh', auth: undefined },
      { path: '/users/me', auth: 'Bearer new' },
    ]);
  });

  it('does not loop when the repeated call is still 401', async () => {
    api.setSession(session('old'));
    fetchMock.mockImplementation(async url => (String(url).endsWith('/auth/refresh') ? json(200, session('new')) : json(401, {})));
    await expect(api.get('/users/me', { auth: true })).rejects.toMatchObject({ status: 401 });
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it('ends the session when the refresh is refused', async () => {
    api.setSession(session('old', 0));
    const listener = vi.fn();
    api.onSession(listener);
    fetchMock.mockImplementation(async () => json(401, { code: 'INVALID_REFRESH_TOKEN' }));
    await expect(api.get('/users/me', { auth: true })).rejects.toMatchObject({ status: 401, code: 'UNAUTHORIZED' });
    expect(listener).toHaveBeenLastCalledWith(null);
    expect(api.mayHaveSession()).toBe(false);
  });

  it.each([
    ['503', async () => json(503, { code: 'SERVICE_UNAVAILABLE' }), 503],
    ['a network failure', () => Promise.reject(new TypeError('Failed to fetch')), 0],
  ])('keeps the session when the refresh fails with %s', async (_, respond, status) => {
    api.setSession(session('old', 0));
    const listener = vi.fn();
    api.onSession(listener);
    fetchMock.mockImplementation(respond);
    await expect(api.get('/users/me', { auth: true })).rejects.toMatchObject({ status });
    expect(listener).not.toHaveBeenCalled();
    expect(api.mayHaveSession()).toBe(true);
  });

  it('turns a Problem response into ApiError', async () => {
    const errors = [{ field: 'items[0]', message: 'Preço mudou', productId: 'p1', currentPrice: '10.00' }];
    fetchMock.mockResolvedValue(json(429, { code: 'RATE_LIMITED', detail: 'Calma.', correlationId: 'abc-123', errors }, { 'Retry-After': '30' }));
    const error: unknown = await api.post('/orders', {}).catch((reason: unknown) => reason);
    expect(error).toBeInstanceOf(api.ApiError);
    expect(error).toMatchObject({ status: 429, code: 'RATE_LIMITED', message: 'Calma.', correlationId: 'abc-123', errors, retryAfter: 30 });
  });

  it('falls back to the correlation header when the body is not a Problem', async () => {
    fetchMock.mockResolvedValue(new Response('<html>', { status: 502, headers: { 'X-Correlation-Id': 'from-header' } }));
    await expect(api.get('/products')).rejects.toMatchObject({ code: 'HTTP_502', correlationId: 'from-header', isOutage: true });
  });

  it('reports a network failure as NETWORK', async () => {
    fetchMock.mockRejectedValue(new TypeError('Failed to fetch'));
    await expect(api.get('/products')).rejects.toMatchObject({ status: 0, code: 'NETWORK', isOutage: true });
  });

  it('keeps a caller cancellation as AbortError', async () => {
    fetchMock.mockImplementation((_, init) => new Promise((_resolve, reject) => {
      init?.signal?.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')));
    }));
    const controller = new AbortController();
    const pending = api.get('/products', { signal: controller.signal }).catch((reason: unknown) => reason);
    controller.abort();
    const error = await pending;
    expect(error).not.toBeInstanceOf(api.ApiError);
    expect(error).toMatchObject({ name: 'AbortError' });
  });
});

describe('query', () => {
  it('skips empty values and false', () => {
    expect(api.query({ a: 'x y', b: '', c: undefined, d: null, e: false, f: 0, g: true })).toBe('?a=x+y&f=0&g=true');
    expect(api.query({})).toBe('');
  });
});
