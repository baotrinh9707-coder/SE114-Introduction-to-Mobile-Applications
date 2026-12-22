import { vi } from '@/i18n/vi';
import { isApiError, type ApiError } from './errors';

/** Vietnamese message for an error: always branch on `code`, never on `detail`. */
export function errorMessage(e: unknown): string {
  if (!isApiError(e)) return vi.errors.generic;
  return messageForCode(e);
}

export function messageForCode(e: Pick<ApiError, 'code' | 'status' | 'retryAfterSeconds'>): string {
  if (e.code === 'NETWORK_ERROR') return vi.errors.network;
  if (e.code === 'LOGIN_LOCKED') {
    const minutes = Math.max(1, Math.ceil((e.retryAfterSeconds ?? 900) / 60));
    return vi.errors.loginLocked(minutes);
  }
  if (e.status === 429 && e.retryAfterSeconds) {
    return `${vi.errors.codes.RATE_LIMITED}. ${vi.errors.retryIn(e.retryAfterSeconds)}`;
  }
  const known = vi.errors.codes[e.code];
  if (known) return known;
  if (e.status >= 500) return vi.errors.server;
  return vi.errors.generic;
}

/** Codes after which the item and its queue are refetched (optimistic locking, status races). */
export const STALE_CODES = [
  'VERSION_CONFLICT',
  'REPORT_STATUS_CONFLICT',
  'APPEAL_STATUS_CONFLICT',
  'DISPUTE_STATUS_CONFLICT',
  'SANCTION_STATUS_CONFLICT',
  'STAFF_STATUS_CONFLICT',
  'PAYMENT_STATUS_CONFLICT',
];

export function isStale(e: unknown): boolean {
  return isApiError(e) && STALE_CODES.includes(e.code);
}
