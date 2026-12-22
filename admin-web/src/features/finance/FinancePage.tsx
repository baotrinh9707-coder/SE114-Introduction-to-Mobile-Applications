import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useIdempotencyKey } from '@/api/idempotency';
import type { FinancePayment, FinanceRefund, PayoutBatchSummary } from '@/api/types';
import { DataTable, type Column } from '@/components/DataTable';
import { ConfirmDialog } from '@/components/Dialogs';
import { DateTime, IdText, Money, UserChip } from '@/components/Display';
import { PageHeader } from '@/components/States';
import { PaymentStatusBadge } from '@/components/StatusBadge';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Select } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { vi } from '@/i18n/vi';
import { formatVnd } from '@/lib/format';
import { useCursorList, useUrlFilters } from '@/lib/hooks';
import { useAdminCommand } from '@/lib/mutations';
import { financeApi, financeKeys } from './api';

const PAYMENT_STATUSES = [
  'PENDING',
  'SUCCEEDED_HELD',
  'RELEASED',
  'REFUND_PENDING',
  'REFUNDED',
  'REFUND_FAILED',
  'FAILED',
  'EXPIRED',
  'QR_ISSUED',
  'CONFIRMED_BY_SELLER',
  'VOIDED',
];

export function FinancePage() {
  const [filters, setFilters] = useUrlFilters(['tab', 'status'] as const);
  const tab = filters.tab || 'payments';
  return (
    <div>
      <PageHeader title={vi.finance.title} />
      <Tabs
        value={tab}
        onValueChange={(v) => setFilters({ tab: v === 'payments' ? '' : v, status: '' })}
      >
        <TabsList>
          <TabsTrigger value="payments">{vi.finance.tabs.payments}</TabsTrigger>
          <TabsTrigger value="refunds">{vi.finance.tabs.refunds}</TabsTrigger>
          <TabsTrigger value="payouts">{vi.finance.tabs.payouts}</TabsTrigger>
        </TabsList>
        <TabsContent value="payments">
          <PaymentsTab status={filters.status} onStatus={(s) => setFilters({ status: s })} />
        </TabsContent>
        <TabsContent value="refunds">
          <RefundsTab />
        </TabsContent>
        <TabsContent value="payouts">
          <PayoutsTab />
        </TabsContent>
      </Tabs>
    </div>
  );
}

function PaymentsTab({ status, onStatus }: { status: string; onStatus: (s: string) => void }) {
  const list = useCursorList(
    financeKeys.payments(status),
    (cursor, signal) => financeApi.payments({ status: status || undefined, cursor }, signal),
    { staleTime: 30_000 },
  );
  const columns: Column<FinancePayment>[] = [
    { key: 'id', header: vi.finance.columns.payment, cell: (p) => <IdText id={p.paymentId} /> },
    {
      key: 'buyer',
      header: vi.finance.columns.buyer,
      cell: (p) => <UserChip id={p.buyerId} name={p.buyerName} />,
    },
    {
      key: 'seller',
      header: vi.finance.columns.seller,
      hideOnMobile: true,
      cell: (p) => <UserChip id={p.sellerId} name={p.sellerName} />,
    },
    {
      key: 'method',
      header: vi.finance.columns.method,
      cell: (p) => (
        <span>
          {vi.dashboard.payMethod[p.method ?? ''] ?? p.method}
          {p.provider && <span className="text-xs text-muted-foreground"> · {p.provider}</span>}
        </span>
      ),
    },
    {
      key: 'amount',
      header: vi.finance.columns.amount,
      hideOnMobile: true,
      className: 'text-right',
      cell: (p) => <Money amount={p.amount} />,
    },
    {
      key: 'fee',
      header: vi.finance.columns.fee,
      hideOnMobile: true,
      className: 'text-right',
      cell: (p) => <Money amount={p.fee} />,
    },
    {
      key: 'total',
      header: vi.finance.columns.total,
      className: 'text-right',
      cell: (p) => <Money amount={p.total} className="font-medium" />,
    },
    {
      key: 'status',
      header: vi.common.status,
      cell: (p) => <PaymentStatusBadge status={p.status} />,
    },
    {
      key: 'created',
      header: vi.common.createdAt,
      hideOnMobile: true,
      cell: (p) => <DateTime value={p.createdAt} />,
    },
  ];
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-col gap-1.5 sm:w-56">
        <Label htmlFor="p-status">{vi.common.status}</Label>
        <Select id="p-status" value={status} onChange={(e) => onStatus(e.target.value)}>
          <option value="">{vi.common.all}</option>
          {PAYMENT_STATUSES.map((s) => (
            <option key={s} value={s}>
              {vi.status.payment[s] ?? s}
            </option>
          ))}
        </Select>
      </div>
      <DataTable
        caption={vi.finance.tabs.payments}
        columns={columns}
        rows={list.rows}
        rowKey={(p) => p.paymentId ?? ''}
        isLoading={list.isLoading}
        error={list.error}
        onRetry={() => void list.refetch()}
        hasMore={list.hasNextPage}
        onLoadMore={() => void list.fetchNextPage()}
        isLoadingMore={list.isFetchingNextPage}
      />
    </div>
  );
}

function RefundsTab() {
  const [retrying, setRetrying] = useState<FinanceRefund | null>(null);
  const key = useIdempotencyKey();
  const list = useCursorList(
    financeKeys.refunds,
    (cursor, signal) => financeApi.failedRefunds(cursor, signal),
    {
      staleTime: 15_000,
    },
  );
  const retry = useAdminCommand({
    mutationFn: (id: string) => financeApi.retryRefund(id, key.current()),
    invalidate: [financeKeys.refunds, ['finance', 'payments']],
    success: vi.finance.retried,
    onSuccess: () => {
      key.reset();
      setRetrying(null);
    },
  });
  const openRetry = (r: FinanceRefund) => {
    key.reset();
    key.current(); // created when the dialog opens, reused on every retry click
    retry.reset();
    setRetrying(r);
  };
  const columns: Column<FinanceRefund>[] = [
    {
      key: 'buyer',
      header: vi.finance.columns.buyer,
      cell: (r) => <UserChip id={r.buyerId} name={r.buyerName} />,
    },
    {
      key: 'amount',
      header: vi.finance.columns.amount,
      className: 'text-right',
      cell: (r) => <Money amount={r.amount} className="font-medium" />,
    },
    { key: 'reason', header: vi.common.reason, hideOnMobile: true, cell: (r) => r.reason ?? '—' },
    {
      key: 'attempts',
      header: vi.finance.columns.attempts,
      className: 'text-right',
      cell: (r) => r.attemptCount ?? 0,
    },
    {
      key: 'error',
      header: vi.finance.columns.lastError,
      hideOnMobile: true,
      cell: (r) => (
        <span className="line-clamp-2 max-w-xs text-xs text-destructive">{r.lastError ?? '—'}</span>
      ),
    },
    {
      key: 'created',
      header: vi.common.createdAt,
      hideOnMobile: true,
      cell: (r) => <DateTime value={r.createdAt} />,
    },
    {
      key: 'act',
      header: <span className="sr-only">{vi.common.actions}</span>,
      cell: (r) => (
        <Button size="sm" variant="outline" onClick={() => openRetry(r)}>
          {vi.finance.retry}
        </Button>
      ),
    },
  ];
  return (
    <>
      <DataTable
        caption={vi.finance.tabs.refunds}
        columns={columns}
        rows={list.rows}
        rowKey={(r) => r.refundId ?? ''}
        isLoading={list.isLoading}
        error={list.error}
        onRetry={() => void list.refetch()}
        hasMore={list.hasNextPage}
        onLoadMore={() => void list.fetchNextPage()}
        isLoadingMore={list.isFetchingNextPage}
      />
      <ConfirmDialog
        open={!!retrying}
        onOpenChange={(o) => !o && setRetrying(null)}
        title={vi.finance.retry}
        description={vi.finance.retryConfirm(
          formatVnd(retrying?.amount),
          retrying?.buyerName ?? vi.common.unknownUser,
        )}
        confirmLabel={vi.finance.retry}
        pending={retry.isPending}
        error={retry.error}
        onConfirm={() => retrying?.refundId && retry.mutate(retrying.refundId)}
      />
    </>
  );
}

function PayoutsTab() {
  const navigate = useNavigate();
  const [creating, setCreating] = useState(false);
  const key = useIdempotencyKey();
  const list = useCursorList(
    financeKeys.batches,
    (cursor, signal) => financeApi.batches(cursor, signal),
    {
      staleTime: 15_000,
    },
  );
  const create = useAdminCommand({
    mutationFn: () => financeApi.createBatch(key.current()),
    invalidate: [financeKeys.batches],
    success: vi.finance.batchCreated,
    onSuccess: (batch) => {
      key.reset();
      setCreating(false);
      if (batch.batchRef) navigate(`/finance/batches/${encodeURIComponent(batch.batchRef)}`);
    },
  });
  const columns: Column<PayoutBatchSummary>[] = [
    {
      key: 'ref',
      header: vi.finance.columns.batch,
      cell: (b) => <span className="font-mono text-xs">{b.batchRef}</span>,
    },
    { key: 'created', header: vi.common.createdAt, cell: (b) => <DateTime value={b.createdAt} /> },
    {
      key: 'count',
      header: vi.finance.columns.count,
      className: 'text-right',
      cell: (b) => b.payoutCount ?? 0,
    },
    {
      key: 'total',
      header: vi.finance.total,
      className: 'text-right',
      cell: (b) => <Money amount={b.totalAmount} className="font-medium" />,
    },
    {
      key: 'progress',
      header: vi.finance.columns.settled,
      cell: (b) =>
        (b.processingCount ?? 0) === 0 ? (
          <Badge tone="success">{vi.finance.batchSettled}</Badge>
        ) : (
          <span className="text-xs">
            {vi.finance.progress(b.paidCount ?? 0, b.failedCount ?? 0, b.processingCount ?? 0)}
          </span>
        ),
    },
  ];
  return (
    <div className="flex flex-col gap-3">
      <div className="flex items-center justify-between gap-2">
        <h2 className="text-sm font-semibold">{vi.finance.batches}</h2>
        <Button
          onClick={() => {
            key.reset();
            key.current();
            create.reset();
            setCreating(true);
          }}
        >
          {vi.finance.createBatch}
        </Button>
      </div>
      <DataTable
        caption={vi.finance.batches}
        columns={columns}
        rows={list.rows}
        rowKey={(b) => b.batchRef ?? ''}
        isLoading={list.isLoading}
        error={list.error}
        onRetry={() => void list.refetch()}
        onRowClick={(b) =>
          b.batchRef && navigate(`/finance/batches/${encodeURIComponent(b.batchRef)}`)
        }
        hasMore={list.hasNextPage}
        onLoadMore={() => void list.fetchNextPage()}
        isLoadingMore={list.isFetchingNextPage}
      />
      <ConfirmDialog
        open={creating}
        onOpenChange={setCreating}
        title={vi.finance.createBatch}
        description={vi.finance.createBatchConfirm}
        confirmLabel={vi.finance.createBatch}
        pending={create.isPending}
        error={create.error}
        onConfirm={() => create.mutate(undefined)}
      />
    </div>
  );
}
