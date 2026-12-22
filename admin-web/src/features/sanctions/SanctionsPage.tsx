import { useState } from 'react';
import type { AdminSanctionView, SanctionStatus } from '@/api/types';
import { DataTable, type Column } from '@/components/DataTable';
import { ReasonDialog } from '@/components/Dialogs';
import { DateTime, UserChip } from '@/components/Display';
import { PageHeader } from '@/components/States';
import { SanctionStatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Input, Select } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { vi } from '@/i18n/vi';
import { formatDate } from '@/lib/format';
import { useCursorList, useUrlFilters } from '@/lib/hooks';
import { useAdminCommand } from '@/lib/mutations';
import { sanctionKeys, sanctionsApi } from './api';
import { canLift } from './sanctionRules';

const STATUSES: SanctionStatus[] = ['ACTIVE', 'EXPIRED', 'LIFTED'];
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function SanctionsPage() {
  const [filters, setFilters] = useUrlFilters(['status', 'userId'] as const);
  const [userText, setUserText] = useState(filters.userId);
  const [lifting, setLifting] = useState<AdminSanctionView | null>(null);
  const userFilterInvalid = !!userText && !UUID.test(userText.trim());

  const list = useCursorList(
    sanctionKeys.list(filters),
    (cursor, signal) =>
      sanctionsApi.list(
        { status: filters.status || undefined, userId: filters.userId || undefined, cursor },
        signal,
      ),
    { staleTime: 30_000 },
  );

  const lift = useAdminCommand({
    mutationFn: (v: { id: string; reason: string }) => sanctionsApi.lift(v.id, v.reason),
    invalidate: [['sanctions'], ['user360'], ['users']],
    success: vi.sanctions.lifted,
    onSuccess: () => setLifting(null),
  });

  const columns: Column<AdminSanctionView>[] = [
    {
      key: 'user',
      header: vi.sanctions.columns.user,
      cell: (s) => <UserChip id={s.userId} name={s.userName} />,
    },
    {
      key: 'type',
      header: vi.sanctions.columns.type,
      cell: (s) =>
        s.type ? (
          <span>
            {vi.sanctions.types[s.type]}
            {s.type === 'SUSPENSION' && s.durationDays
              ? ` · ${vi.sanctions.days(s.durationDays)}`
              : ''}
          </span>
        ) : (
          '—'
        ),
    },
    {
      key: 'status',
      header: vi.common.status,
      cell: (s) => <SanctionStatusBadge status={s.status} />,
    },
    {
      key: 'reason',
      header: vi.sanctions.columns.reason,
      hideOnMobile: true,
      cell: (s) => <span className="line-clamp-2 max-w-xs">{s.reason ?? '—'}</span>,
    },
    {
      key: 'issuedBy',
      header: vi.sanctions.columns.issuedBy,
      hideOnMobile: true,
      cell: (s) => s.issuedByName ?? '—',
    },
    {
      key: 'period',
      header: vi.sanctions.columns.period,
      cell: (s) => (
        <span className="text-xs">
          <DateTime value={s.startsAt} /> →{' '}
          {s.endsAt ? <DateTime value={s.endsAt} /> : vi.sanctions.forever}
        </span>
      ),
    },
    {
      key: 'appeal',
      header: vi.sanctions.columns.appeal,
      hideOnMobile: true,
      cell: (s) =>
        s.appealStatus
          ? (vi.status.appeal[s.appealStatus as keyof typeof vi.status.appeal] ?? s.appealStatus)
          : s.appealDeadline
            ? vi.sanctions.appealDeadline(formatDate(s.appealDeadline))
            : '—',
    },
    {
      key: 'actions',
      header: <span className="sr-only">{vi.common.actions}</span>,
      cell: (s) =>
        canLift(s) ? (
          <Button size="sm" variant="outline" onClick={() => setLifting(s)}>
            {vi.sanctions.lift}
          </Button>
        ) : null,
    },
  ];

  return (
    <div>
      <PageHeader title={vi.sanctions.title} />
      <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:items-end">
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="s-status">{vi.common.status}</Label>
          <Select
            id="s-status"
            value={filters.status}
            onChange={(e) => setFilters({ status: e.target.value })}
            className="sm:w-44"
          >
            <option value="">{vi.common.all}</option>
            {STATUSES.map((s) => (
              <option key={s} value={s}>
                {vi.status.sanction[s]}
              </option>
            ))}
          </Select>
        </div>
        <form
          className="flex flex-1 items-end gap-2"
          onSubmit={(e) => {
            e.preventDefault();
            if (!userFilterInvalid) setFilters({ userId: userText.trim() });
          }}
        >
          <div className="flex flex-1 flex-col gap-1.5">
            <Label htmlFor="s-user">Mã người dùng (UUID)</Label>
            <Input
              id="s-user"
              value={userText}
              onChange={(e) => setUserText(e.target.value)}
              aria-invalid={userFilterInvalid || undefined}
              className="font-mono"
            />
          </div>
          <Button type="submit" variant="outline" disabled={userFilterInvalid}>
            {vi.common.search}
          </Button>
        </form>
      </div>
      <DataTable
        caption={vi.sanctions.title}
        columns={columns}
        rows={list.rows}
        rowKey={(s) => s.id ?? ''}
        isLoading={list.isLoading}
        error={list.error}
        onRetry={() => void list.refetch()}
        hasMore={list.hasNextPage}
        onLoadMore={() => void list.fetchNextPage()}
        isLoadingMore={list.isFetchingNextPage}
      />
      <ReasonDialog
        open={!!lifting}
        onOpenChange={(o) => {
          if (!o) {
            setLifting(null);
            lift.reset();
          }
        }}
        title={`${vi.sanctions.lift}: ${lifting?.userName ?? ''}`}
        description={lifting?.type ? vi.sanctions.types[lifting.type] : undefined}
        confirmLabel={vi.sanctions.lift}
        pending={lift.isPending}
        error={lift.error}
        onSubmit={(reason) => lifting?.id && lift.mutate({ id: lifting.id, reason })}
      />
    </div>
  );
}
