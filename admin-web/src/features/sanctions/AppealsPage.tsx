import { useQuery } from '@tanstack/react-query';
import { ArrowLeft } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import type { AppealStatus, AppealView } from '@/api/types';
import { useAuth } from '@/auth/AuthProvider';
import { DataTable, type Column } from '@/components/DataTable';
import { ReasonDialog } from '@/components/Dialogs';
import { DateTime, Fields, UserChip } from '@/components/Display';
import { EmptyState, LoadingState, PageHeader, ProblemAlert } from '@/components/States';
import { AppealStatusBadge, SanctionStatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Select } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { vi } from '@/i18n/vi';
import { formatRelative } from '@/lib/format';
import { useCursorList, useUrlFilters } from '@/lib/hooks';
import { useAdminCommand } from '@/lib/mutations';
import { cn } from '@/lib/utils';
import { sanctionKeys, sanctionsApi } from './api';

const STATUSES: AppealStatus[] = ['SUBMITTED', 'IN_REVIEW', 'SANCTION_UPHELD', 'SANCTION_LIFTED'];

export function AppealsPage() {
  const { appealId } = useParams();
  const navigate = useNavigate();
  const [filters, setFilters] = useUrlFilters(['status'] as const);
  const status = filters.status === 'ALL' ? '' : filters.status || 'SUBMITTED';
  const list = useCursorList(
    sanctionKeys.appeals({ status }),
    (cursor, signal) => sanctionsApi.appeals({ status: status || undefined, cursor }, signal),
    { staleTime: 15_000 },
  );

  const columns: Column<AppealView>[] = [
    { key: 'age', header: vi.reports.columns.age, cell: (a) => formatRelative(a.createdAt) },
    {
      key: 'user',
      header: vi.sanctions.appeal.appellant,
      cell: (a) => <UserChip id={a.userId} name={a.userName} />,
    },
    {
      key: 'statement',
      header: vi.sanctions.appeal.statement,
      hideOnMobile: true,
      cell: (a) => <span className="line-clamp-1 max-w-sm">{a.statement}</span>,
    },
    {
      key: 'status',
      header: vi.common.status,
      cell: (a) => <AppealStatusBadge status={a.status} />,
    },
  ];

  return (
    <div>
      <PageHeader title={vi.sanctions.appealsTitle} />
      <div className="mb-4 flex flex-col gap-1.5 sm:w-52">
        <Label htmlFor="a-status">{vi.common.status}</Label>
        <Select
          id="a-status"
          value={filters.status || 'SUBMITTED'}
          onChange={(e) =>
            setFilters({ status: e.target.value === 'SUBMITTED' ? '' : e.target.value })
          }
        >
          <option value="ALL">{vi.common.all}</option>
          {STATUSES.map((s) => (
            <option key={s} value={s}>
              {vi.status.appeal[s]}
            </option>
          ))}
        </Select>
      </div>
      <div className={cn('grid gap-4', appealId && 'xl:grid-cols-2')}>
        <div className={cn(appealId && 'hidden xl:block')}>
          <DataTable
            caption={vi.sanctions.appealsTitle}
            columns={columns}
            rows={list.rows}
            rowKey={(a) => a.id ?? ''}
            isLoading={list.isLoading}
            error={list.error}
            onRetry={() => void list.refetch()}
            onRowClick={(a) => a.id && navigate(`/appeals/${a.id}${window.location.search}`)}
            selectedKey={appealId}
            hasMore={list.hasNextPage}
            onLoadMore={() => void list.fetchNextPage()}
            isLoadingMore={list.isFetchingNextPage}
          />
        </div>
        {appealId && <AppealDetailPanel key={appealId} appealId={appealId} />}
      </div>
    </div>
  );
}

function AppealDetailPanel({ appealId }: { appealId: string }) {
  const { userId } = useAuth();
  const [decision, setDecision] = useState<'SANCTION_UPHELD' | 'SANCTION_LIFTED' | null>(null);
  const detail = useQuery({
    queryKey: sanctionKeys.appeal(appealId),
    queryFn: ({ signal }) => sanctionsApi.appeal(appealId, signal),
  });
  const appeal = detail.data?.appeal;
  const sanction = detail.data?.sanction;
  const invalidate = [['appeals'], sanctionKeys.appeal(appealId), ['sanctions'], ['user360']];

  const claim = useAdminCommand({
    mutationFn: () => sanctionsApi.claimAppeal(appealId, appeal?.version ?? 0),
    invalidate,
    success: vi.sanctions.appeal.claimed,
    toastErrors: true,
  });
  const decide = useAdminCommand({
    mutationFn: (v: { outcome: 'SANCTION_UPHELD' | 'SANCTION_LIFTED'; note: string }) =>
      sanctionsApi.decideAppeal(appealId, { version: appeal?.version ?? 0, ...v }),
    invalidate,
    success: vi.sanctions.appeal.decided,
    onSuccess: () => setDecision(null),
  });

  if (detail.isLoading) return <LoadingState />;
  if (detail.error)
    return <ProblemAlert error={detail.error} onRetry={() => void detail.refetch()} />;
  if (!appeal) return <EmptyState />;

  // UC-AD-05: the issuer of the sanction cannot review its appeal (server: SAME_OPERATOR_FORBIDDEN).
  const selfIssued = !!sanction?.issuedBy && sanction.issuedBy === userId;
  const mine = appeal.reviewedBy === userId;
  const open = appeal.status === 'SUBMITTED' || appeal.status === 'IN_REVIEW';

  return (
    <section className="flex flex-col gap-3" aria-label={vi.common.details}>
      <Button asChild variant="ghost" size="sm" className="self-start xl:hidden">
        <Link to={`/appeals${window.location.search}`}>
          <ArrowLeft aria-hidden />
          {vi.common.back}
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-center justify-between gap-2">
          <CardTitle>{vi.sanctions.appealsTitle}</CardTitle>
          <AppealStatusBadge status={appeal.status} />
        </CardHeader>
        <CardContent className="flex flex-col gap-3">
          <Fields
            items={[
              [
                vi.sanctions.appeal.appellant,
                <UserChip key="u" id={appeal.userId} name={appeal.userName} />,
              ],
              [vi.common.createdAt, <DateTime key="c" value={appeal.createdAt} />],
            ]}
          />
          <div>
            <h3 className="mb-1 text-xs text-muted-foreground">{vi.sanctions.appeal.statement}</h3>
            <p className="whitespace-pre-wrap rounded-md bg-muted p-3 text-sm">
              {appeal.statement}
            </p>
          </div>
          {appeal.decisionNote && (
            <Fields
              items={[
                [vi.common.note, appeal.decisionNote],
                ['Quyết định lúc', <DateTime key="d" value={appeal.decidedAt} />],
              ]}
            />
          )}
        </CardContent>
      </Card>
      {sanction && (
        <Card>
          <CardHeader className="flex-row items-center justify-between gap-2">
            <CardTitle className="text-sm">{vi.sanctions.appeal.sanction}</CardTitle>
            <SanctionStatusBadge status={sanction.status} />
          </CardHeader>
          <CardContent>
            <Fields
              items={[
                [
                  vi.sanctions.columns.type,
                  sanction.type ? vi.sanctions.types[sanction.type] : '—',
                ],
                [vi.sanctions.columns.reason, sanction.reason],
                [
                  vi.sanctions.columns.issuedBy,
                  selfIssued ? vi.staff.you : sanction.issuedBy?.slice(0, 8),
                ],
                [
                  vi.sanctions.columns.period,
                  <span key="p">
                    <DateTime value={sanction.startsAt} /> →{' '}
                    {sanction.endsAt ? <DateTime value={sanction.endsAt} /> : vi.sanctions.forever}
                  </span>,
                ],
              ]}
            />
          </CardContent>
        </Card>
      )}
      {open && (
        <div className="sticky bottom-0 flex flex-wrap items-center gap-2 rounded-lg border bg-background/95 p-3 shadow-sm">
          {selfIssued ? (
            <p className="text-sm text-muted-foreground">{vi.sanctions.appeal.claimSelfIssued}</p>
          ) : appeal.status === 'SUBMITTED' ? (
            <Button onClick={() => claim.mutate(undefined)} loading={claim.isPending}>
              {vi.sanctions.appeal.claim}
            </Button>
          ) : mine ? (
            <>
              <Button variant="outline" onClick={() => setDecision('SANCTION_UPHELD')}>
                {vi.sanctions.appeal.uphold}
              </Button>
              <Button onClick={() => setDecision('SANCTION_LIFTED')}>
                {vi.sanctions.appeal.liftIt}
              </Button>
            </>
          ) : (
            <p className="text-sm text-muted-foreground">{vi.sanctions.appeal.notMine}</p>
          )}
        </div>
      )}
      <ReasonDialog
        open={!!decision}
        onOpenChange={(o) => {
          if (!o) {
            setDecision(null);
            decide.reset();
          }
        }}
        title={
          decision === 'SANCTION_LIFTED' ? vi.sanctions.appeal.liftIt : vi.sanctions.appeal.uphold
        }
        label={vi.common.note}
        confirmLabel={vi.common.confirm}
        pending={decide.isPending}
        error={decide.error}
        onSubmit={(note) => decision && decide.mutate({ outcome: decision, note })}
      />
    </section>
  );
}
