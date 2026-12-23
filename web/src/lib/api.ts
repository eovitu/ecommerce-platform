import { transport } from './transport';
import type { Session } from './types';

export const API_ORIGIN: string = import.meta.env.VITE_API_ORIGIN ?? 'http://localhost:8080';
const BASE = `${API_ORIGIN}/api/v1`;
const TIMEOUT_MS = 12_000;

export interface FieldProblem { field: string; message: string; productId?: string; currentPrice?: string }

export class ApiError extends Error {
  constructor(
    readonly status: number,
    /** `NETWORK` quando nem chegou resposta. */
    readonly code: string,
    message: string,
    readonly correlationId?: string,
    readonly errors: FieldProblem[] = [],
    readonly retryAfter?: number,
  ) {
    super(message);
  }

  /** Falha do sistema, e não algo que a pessoa possa corrigir no formulário. */
  get isOutage() {
    return this.status === 0 || this.status >= 500;
  }
}

type Listener = (session: Session | null) => void;
let session: Session | null = null;
let expiresAt = 0;
let refreshing: Promise<Session | null> | null = null;
const listeners = new Set<Listener>();
// Só diz que já houve login neste navegador, para não pedir refresh a quem nunca entrou.
const HINT = 'tatil.sessao';

export function setSession(next: Session | null) {
  session = next;
  expiresAt = next ? Date.now() + next.expiresIn * 1000 : 0;
  if (next) localStorage.setItem(HINT, '1');
  else localStorage.removeItem(HINT);
  listeners.forEach(listener => listener(next));
}
export function onSession(listener: Listener) {
  listeners.add(listener);
  return () => void listeners.delete(listener);
}
export const mayHaveSession = () => localStorage.getItem(HINT) === '1';

/** Uma renovação por vez: duas em paralelo gastariam o mesmo refresh token. */
export function refreshSession(): Promise<Session | null> {
  refreshing ??= send<Session>('POST', '/auth/refresh', {})
    .then(next => {
      setSession(next);
      return next;
    })
    .catch((error: unknown) => {
      // Com o serviço fora do ar a sessão pode continuar boa; só a recusa encerra.
      if (error instanceof ApiError && (error.status === 401 || error.status === 403)) {
        setSession(null);
        return null;
      }
      throw error;
    })
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

export interface Options {
  body?: unknown;
  /** Exige sessão: manda o token e renova quando ele vence. */
  auth?: boolean;
  idempotencyKey?: string;
  signal?: AbortSignal;
  timeoutMs?: number;
}

async function send<T>(method: string, path: string, options: Options, token?: string): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  const isForm = options.body instanceof FormData;
  if (options.body !== undefined && !isForm) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  if (options.idempotencyKey) headers['Idempotency-Key'] = options.idempotencyKey;
  const timeout = AbortSignal.timeout(options.timeoutMs ?? TIMEOUT_MS);
  let response: Response;
  try {
    response = await transport(BASE + path, {
      method,
      headers,
      credentials: 'include',
      body: options.body === undefined ? undefined : isForm ? (options.body as FormData) : JSON.stringify(options.body),
      signal: options.signal ? AbortSignal.any([options.signal, timeout]) : timeout,
    });
  } catch (error) {
    if (options.signal?.aborted) throw error;
    throw new ApiError(0, 'NETWORK', 'Não conseguimos falar com a loja. Confira sua conexão e tente de novo.');
  }
  if (response.status === 204) return undefined as T;
  const data: unknown = await response.json().catch(() => null);
  if (response.ok) return data as T;
  const problem = (data ?? {}) as { code?: string; detail?: string; title?: string; correlationId?: string; errors?: FieldProblem[] };
  throw new ApiError(
    response.status,
    problem.code ?? `HTTP_${response.status}`,
    problem.detail ?? problem.title ?? 'Algo falhou do nosso lado. Tente de novo.',
    problem.correlationId ?? response.headers.get('X-Correlation-Id') ?? undefined,
    problem.errors,
    Number(response.headers.get('Retry-After')) || undefined,
  );
}

export async function request<T>(method: string, path: string, options: Options = {}): Promise<T> {
  // Rota pública vai sem token: um token vencido faria o gateway recusar o que é aberto a todos.
  if (!options.auth) return send<T>(method, path, options);
  let current = session;
  if (!current || Date.now() > expiresAt - 15_000) current = await refreshSession();
  if (!current) throw new ApiError(401, 'UNAUTHORIZED', 'Entre para continuar.');
  try {
    return await send<T>(method, path, options, current.accessToken);
  } catch (error) {
    if (!(error instanceof ApiError) || error.status !== 401) throw error;
    const renewed = await refreshSession();
    if (!renewed) throw error;
    return send<T>(method, path, options, renewed.accessToken);
  }
}

export const get = <T>(path: string, options?: Options) => request<T>('GET', path, options);
export const post = <T>(path: string, body?: unknown, options?: Options) => request<T>('POST', path, { ...options, body });
export const put = <T>(path: string, body: unknown, options?: Options) => request<T>('PUT', path, { ...options, body });
export const del = (path: string, options?: Options) => request<void>('DELETE', path, options);

export function query(params: Record<string, string | number | boolean | null | undefined>) {
  const entries = Object.entries(params).filter(([, value]) => value !== undefined && value !== null && value !== '' && value !== false);
  return entries.length ? `?${new URLSearchParams(entries.map(([key, value]) => [key, String(value)]))}` : '';
}
