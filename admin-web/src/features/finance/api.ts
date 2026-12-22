import { api } from '@/api/client';
import type {
  CursorPage,
  FinancePayment,
  FinanceRefund,
  PayoutBatch,
  PayoutBatchSummary,
} from '@/api/types';

export const financeKeys = {
  payments: (status: string) => ['finance', 'payments', status] as const,
  refunds: ['finance', 'refunds'] as const,
  batches: ['finance', 'batches'] as const,
  batch: (ref: string) => ['finance', 'batch', ref] as const,
};

/** Every Finance command carries an Idempotency-Key: the same key replays the stored answer. */
export const financeApi = {
  payments: (q: { status?: string; cursor?: string }, signal?: AbortSignal) =>
    api.get<CursorPage<FinancePayment>>('/admin/payments', { ...q, limit: 20 }, signal),
  failedRefunds: (cursor: string | undefined, signal?: AbortSignal) =>
    api.get<CursorPage<FinanceRefund>>(
      '/admin/refunds',
      { status: 'REFUND_FAILED', cursor, limit: 20 },
      signal,
    ),
  retryRefund: (id: string, idempotencyKey: string) =>
    api.request<FinanceRefund>(`/admin/refunds/${id}/retry`, { method: 'POST', idempotencyKey }),
  batches: (cursor: string | undefined, signal?: AbortSignal) =>
    api.get<CursorPage<PayoutBatchSummary>>(
      '/admin/payouts/batches',
      { cursor, limit: 20 },
      signal,
    ),
  createBatch: (idempotencyKey: string) =>
    api.request<PayoutBatch>('/admin/payouts/batches', { method: 'POST', idempotencyKey }),
  batch: (ref: string, signal?: AbortSignal) =>
    api.get<PayoutBatch>(`/admin/payouts/batches/${encodeURIComponent(ref)}`, undefined, signal),
  batchCsv: (ref: string) =>
    api.request<Response>(`/admin/payouts/batches/${encodeURIComponent(ref)}/csv`, { raw: true }),
  markPaid: (ref: string, idempotencyKey: string) =>
    api.request<PayoutBatch>(`/admin/payouts/batches/${encodeURIComponent(ref)}/mark-paid`, {
      method: 'POST',
      idempotencyKey,
    }),
  markFailed: (payoutId: string, reason: string, idempotencyKey: string) =>
    api.request<unknown>(`/admin/payouts/${payoutId}/mark-failed`, {
      method: 'POST',
      body: { reason },
      idempotencyKey,
    }),
};
