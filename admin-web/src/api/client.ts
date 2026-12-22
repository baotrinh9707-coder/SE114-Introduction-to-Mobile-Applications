import { session as defaultSession, type SessionManager } from '@/auth/session';
import { isApiError } from './errors';
import { buildUrl, readJson, send, type QueryValue } from './http';

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  query?: Record<string, QueryValue>;
  body?: unknown;
  /** W08 commands: one UUID per user action, reused on retry. */
  idempotencyKey?: string;
  signal?: AbortSignal;
  /** Return the raw Response (CSV download). */
  raw?: boolean;
}

/** Every admin call goes through here: bearer token, problem parsing, single-flight refresh. */
export function createClient(session: SessionManager) {
  async function attempt(path: string, opts: RequestOptions): Promise<Response> {
    const headers: Record<string, string> = { Accept: 'application/json' };
    if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
    if (opts.idempotencyKey) headers['Idempotency-Key'] = opts.idempotencyKey;
    const token = session.getAccessToken();
    if (token) headers.Authorization = `Bearer ${token}`;
    return send(buildUrl(path, opts.query), {
      method: opts.method ?? 'GET',
      headers,
      body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
      signal: opts.signal,
    });
  }

  async function request<T>(path: string, opts: RequestOptions = {}): Promise<T> {
    await session.ensureFresh();
    let response: Response;
    try {
      response = await attempt(path, opts);
    } catch (e) {
      if (
        isApiError(e) &&
        e.status === 401 &&
        e.code === 'UNAUTHENTICATED' &&
        session.hasRefreshToken()
      ) {
        await session.refresh();
        response = await attempt(path, opts);
      } else {
        if (isApiError(e) && session.isSessionEndCode(e.code)) session.end('revoked');
        throw e;
      }
    }
    if (opts.raw) return response as T;
    return readJson<T>(response);
  }

  return {
    request,
    get: <T>(path: string, query?: Record<string, QueryValue>, signal?: AbortSignal) =>
      request<T>(path, { query, signal }),
    post: <T>(path: string, body?: unknown, extra?: Omit<RequestOptions, 'method' | 'body'>) =>
      request<T>(path, { ...extra, method: 'POST', body: body ?? {} }),
    put: <T>(path: string, body?: unknown) => request<T>(path, { method: 'PUT', body }),
  };
}

export const api = createClient(defaultSession);
