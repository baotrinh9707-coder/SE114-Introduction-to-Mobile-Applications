import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Download } from 'lucide-react';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useIdempotencyKey } from '@/api/idempotency';
import type { PayoutLine } from '@/api/types';
import { DataTable, type Column } from '@/components/DataTable';
import { ConfirmDialog, ReasonDialog } from '@/components/Dialogs';
import { Money, UserChip } from '@/components/Display';
import { PageHeader, ProblemAlert } from '@/components/States';
import { PayoutStatusBadge } from '@/components/StatusBadge';
import { toastError } from '@/components/toast';
import { Button } from '@/components/ui/button';
import { vi } from '@/i18n/vi';
import { formatVnd, maskAccount } from '@/lib/format';
import { useAdminCommand } from '@/lib/mutations';
import { financeApi, financeKeys } from './api';

export function PayoutBatchPage() {
  const { batchRef = '' } = useParams();
  const [paying, setPaying] = useState(false);
  const [failing, setFailing] = useState<PayoutLine | null>(null);
  const [downloading, setDownloading] = useState(false);
  const paidKey = useIdempotencyKey();
  const failKey = useIdempotencyKey();

  const batch = useQuery({
    queryKey: financeKeys.batch(batchRef),
    queryFn: ({ signal }) => financeApi.batch(batchRef, signal),
  });
  const invalidate = [financeKeys.batch(batchRef), financeKeys.batches];

  const markPaid = useAdminCommand({
    mutationFn: () => financeApi.markPaid(batchRef, paidKey.current()),
    invalidate,
    success: vi.finance.markedPaid,
    onSuccess: () => {
      paidKey.reset();
      setPaying(false);
    },
  });
  const markFailed = useAdminCommand({
    mutationFn: (v: { id: string; reason: string }) =>
      financeApi.markFailed(v.id, v.reason, failKey.current()),
    invalidate,
    success: vi.finance.markedFailed,
    onSuccess: () => {
      failKey.reset();
      setFailing(null);
    },
  });

  async function downloadCsv() {
    setDownloading(true);
    try {
      const response = await financeApi.batchCsv(batchRef);
      const blob = await response.blob();
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `payout-${batchRef}.csv`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (e) {
      toastError(e);
    } finally {
      setDownloading(false);
    }
  }

  const lines = batch.data?.lines ?? [];
  const processing = lines.filter((l) => l.status === 'PROCESSING');
  const columns: Column<PayoutLine>[] = [
    {
      key: 'seller',
      header: vi.finance.columns.seller,
      cell: (l) => <UserChip id={l.sellerId} name={l.accountHolderName} />,
    },
    { key: 'bank', header: vi.finance.columns.bank, cell: (l) => l.bankName ?? l.bankBin ?? '—' },
    {
      key: 'holder',
      header: vi.finance.columns.holder,
      hideOnMobile: true,
      cell: (l) => l.accountHolderName ?? '—',
    },
    {
      key: 'account',
      header: vi.finance.columns.account,
      // Never show a full account number: keep only the last 4 digits whatever the server sends.
      cell: (l) => <span className="tabular font-mono">{maskAccount(l.maskedAccountNumber)}</span>,
    },
    {
      key: 'amount',
      header: vi.finance.columns.amount,
      className: 'text-right',
      cell: (l) => <Money amount={l.amount} className="font-medium" />,
    },
    {
      key: 'status',
      header: vi.common.status,
      cell: (l) => <PayoutStatusBadge status={l.status} />,
    },
    {
      key: 'act',
      header: <span className="sr-only">{vi.common.actions}</span>,
      cell: (l) =>
        l.status === 'PROCESSING' ? (
          <Button
            size="sm"
            variant="outline"
            onClick={() => {
              failKey.reset();
              failKey.current();
              markFailed.reset();
              setFailing(l);
            }}
          >
            {vi.finance.markFailed}
          </Button>
        ) : null,
    },
  ];

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="self-start">
        <Link to="/finance?tab=payouts">
          <ArrowLeft aria-hidden />
          {vi.common.back}
        </Link>
      </Button>
      <PageHeader
        title={vi.finance.batchTitle(batchRef)}
        description={
          batch.data && (
            <>
              {vi.finance.total}:{' '}
              <strong className="tabular">{formatVnd(batch.data.totalAmount)}</strong> ·{' '}
              {vi.finance.columns.count}: {batch.data.payoutCount ?? lines.length}
            </>
          )
        }
        actions={
          <>
            <Button variant="outline" onClick={() => void downloadCsv()} loading={downloading}>
              <Download aria-hidden />
              {vi.finance.downloadCsv}
            </Button>
            <Button
              disabled={!processing.length}
              onClick={() => {
                paidKey.reset();
                paidKey.current();
                markPaid.reset();
                setPaying(true);
              }}
            >
              {vi.finance.markPaid}
            </Button>
          </>
        }
      />
      {batch.error && <ProblemAlert error={batch.error} onRetry={() => void batch.refetch()} />}
      <DataTable
        caption={vi.finance.batchTitle(batchRef)}
        columns={columns}
        rows={lines}
        rowKey={(l) => l.payoutId ?? ''}
        isLoading={batch.isLoading}
      />
      <ConfirmDialog
        open={paying}
        onOpenChange={setPaying}
        title={vi.finance.markPaid}
        description={vi.finance.markPaidConfirm(
          formatVnd(processing.reduce((a, l) => a + (l.amount ?? 0), 0)),
          processing.length,
        )}
        confirmLabel={vi.finance.markPaid}
        pending={markPaid.isPending}
        error={markPaid.error}
        onConfirm={() => markPaid.mutate(undefined)}
      />
      <ReasonDialog
        open={!!failing}
        onOpenChange={(o) => !o && setFailing(null)}
        title={vi.finance.markFailedTitle}
        description={
          failing
            ? `${failing.accountHolderName ?? ''} · ${maskAccount(failing.maskedAccountNumber)} · ${formatVnd(failing.amount)}`
            : undefined
        }
        confirmLabel={vi.finance.markFailed}
        variant="destructive"
        pending={markFailed.isPending}
        error={markFailed.error}
        onSubmit={(reason) =>
          failing?.payoutId && markFailed.mutate({ id: failing.payoutId, reason })
        }
      />
    </div>
  );
}
