import { env } from '@/lib/env';
import { networkError, problemFromResponse } from './errors';

export type QueryValue = string | number | boolean | null | undefined;

export function buildUrl(path: string, query?: Record<string, QueryValue>): string {
  const url = new URL(`${env.apiBaseUrl}/api/v1${path}`);
  if (query) {
    for (const [key, value] of Object.entries(query)) {
      if (value === undefined || value === null || value === '') continue;
      url.searchParams.set(key, String(value));
    }
  }
  return url.toString();
}

/** One fetch with no auth logic. Throws ApiError for network failures and non-2xx answers. */
export async function send(url: string, init: RequestInit): Promise<Response> {
  let response: Response;
  try {
    // No cookies: tokens travel in the Authorization header only.
    response = await fetch(url, { ...init, credentials: 'omit' });
  } catch (e) {
    throw networkError(e);
  }
  if (!response.ok) throw await problemFromResponse(response);
  return response;
}

export async function readJson<T>(response: Response): Promise<T> {
  if (response.status === 204) return undefined as T;
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

/** POST a JSON body without a bearer token (sign-in steps, refresh, logout). */
export async function postPublic<T>(path: string, body: unknown): Promise<T> {
  const response = await send(buildUrl(path), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify(body),
  });
  return readJson<T>(response);
}
