import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, ExternalLink, Hand, UserRoundCog } from 'lucide-react';
import { useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import type { QueueItem, ReportStatus, ReportTargetType } from '@/api/types';
import { useAuth } from '@/auth/AuthProvider';
import { DataTable, type Column } from '@/components/DataTable';
import { DateTime, Fields, UserChip } from '@/components/Display';
import { EmptyState, LoadingState, PageHeader, ProblemAlert } from '@/components/States';
import { ReportStatusBadge, SanctionStatusBadge } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Checkbox } from '@/components/ui/checkbox';
import { Select } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { vi } from '@/i18n/vi';
import { formatNumber, formatRelative } from '@/lib/format';
import { useCursorList, useUrlFilters } from '@/lib/hooks';
import { useAdminCommand } from '@/lib/mutations';
import { cn } from '@/lib/utils';
import { reportKeys, reportsApi, type ReportFilters } from './api';
import { DecisionDialog } from './DecisionDialog';
import { ReassignDialog } from './ReassignDialog';
import { isDecided, sameTarget } from './reportRules';
import { Snapshot } from './Snapshot';

const STATUSES: ReportStatus[] = ['OPEN', 'IN_REVIEW', 'UPHELD', 'DISMISSED'];
const TYPES: ReportTargetType[] = ['LISTING', 'USER', 'MESSAGE', 'REVIEW'];

function FilterSelect({
  id,
  label,
  value,
  onChange,
  children,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (v: string) => void;
  children: React.ReactNode;
}) {
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id}>{label}</Label>
      <Select id={id} value={value} onChange={(e) => onChange(e.target.value)} className="sm:w-44">
        {children}
      </Select>
    </div>
  );
}

export function ReportsPage() {
  const { reportId } = useParams();
  const navigate = useNavigate();
  const { userId } = useAuth();
  // Default view: OPEN reports, oldest first (server order).
  const [filters, setFilters] = useUrlFilters(['status', 'type', 'reason', 'mine'] as const);
  const status = filters.status === 'ALL' ? '' : filters.status || 'OPEN';
  const query: ReportFilters = {
    status: status || undefined,
    targetType: filters.type || undefined,
    reasonId: filters.reason || undefined,
    assignedTo: filters.mine ? (userId ?? undefined) : undefined,
  };
  const list = useCursorList(
    reportKeys.list(query),
    (cursor, signal) => reportsApi.list({ ...query, cursor }, signal),
    {
      staleTime: 15_000,
    },
  );
  const reasons = useQuery({
    queryKey: ['report-reasons'],
    queryFn: ({ signal }) => reportsApi.reasons(signal),
    staleTime: 60 * 60_000,
    retry: false,
  });

  const [selected, setSelected] = useState<Record<string, QueueItem>>({});
  const [bulkOpen, setBulkOpen] = useState(false);
  const selectedItems = Object.values(selected);
  const rows = useMemo(() => list.rows ?? [], [list.rows]);
  const search = window.location.search;

  const open = (id?: string) => id && navigate(`/reports/${id}${search}`);

  // J / K move through the queue (plan §4.4 W03).
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement;
      if (['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) || target.isContentEditable)
        return;
      if (document.querySelector('[role="dialog"]')) return;
      if (e.key !== 'j' && e.key !== 'k') return;
      const index = rows.findIndex((r) => r.id === reportId);
      const next = e.key === 'j' ? index + 1 : index - 1;
      const row = rows[Math.max(0, Math.min(rows.length - 1, index === -1 ? 0 : next))];
      if (row?.id) navigate(`/reports/${row.id}${window.location.search}`);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [rows, reportId, navigate]);

  const goToNextOpen = () => {
    const index = rows.findIndex((r) => r.id === reportId);
    const next = rows.slice(index + 1).find((r) => r.status === 'OPEN' || r.status === 'IN_REVIEW');
    navigate(
      next?.id
        ? `/reports/${next.id}${window.location.search}`
        : `/reports${window.location.search}`,
    );
  };

  const toggle = (item: QueueItem, checked: boolean) =>
    setSelected((prev) => {
      const nextSel = { ...prev };
      if (checked && item.id) nextSel[item.id] = item;
      else if (item.id) delete nextSel[item.id];
      return nextSel;
    });

  const columns: Column<QueueItem>[] = [
    {
      key: 'select',
      header: <span className="sr-only">Chọn</span>,
      className: 'w-8',
      hideOnMobile: true,
      cell: (r) =>
        isDecided(r) ? null : (
          <span onClick={(e) => e.stopPropagation()}>
            <Checkbox
              checked={!!(r.id && selected[r.id])}
              onCheckedChange={(c) => toggle(r, c === true)}
              aria-label={`Chọn báo cáo ${r.reasonLabel ?? ''}`}
            />
          </span>
        ),
    },
    {
      key: 'age',
      header: vi.reports.columns.age,
      cell: (r) => (
        <span title={r.createdAt} className="whitespace-nowrap">
          {formatRelative(r.createdAt)}
        </span>
      ),
    },
    {
      key: 'type',
      header: vi.reports.columns.type,
      cell: (r) => (r.targetType ? vi.reports.targetTypes[r.targetType] : '—'),
    },
    {
      key: 'reason',
      header: vi.reports.columns.reason,
      cell: (r) => r.reasonLabel ?? r.reasonCode ?? '—',
    },
    {
      key: 'target',
      header: vi.reports.columns.target,
      cell: (r) => <UserChip id={r.targetUserId} name={r.targetUserName} />,
    },
    {
      key: 'reporter',
      header: vi.reports.columns.reporter,
      hideOnMobile: true,
      cell: (r) => <UserChip id={r.reporterId} name={r.reporterName} />,
    },
    {
      key: 'status',
      header: vi.common.status,
      cell: (r) => <ReportStatusBadge status={r.status} />,
    },
  ];

  const bulkValid = sameTarget(selectedItems);

  return (
    <div>
      <PageHeader
        title={vi.reports.title}
        description={vi.reports.nextHint}
        actions={
          selectedItems.length > 1 && (
            <Button
              onClick={() => setBulkOpen(true)}
              disabled={!bulkValid}
              title={bulkValid ? undefined : vi.reports.bulkSameTarget}
            >
              {vi.reports.bulkDecide(selectedItems.length)}
            </Button>
          )
        }
      />
      {selectedItems.length > 1 && !bulkValid && (
        <p className="mb-3 text-sm text-warning" role="status">
          {vi.reports.bulkSameTarget}
        </p>
      )}
      <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:flex-wrap sm:items-end">
        <FilterSelect
          id="r-status"
          label={vi.common.status}
          value={filters.status || 'OPEN'}
          onChange={(v) => setFilters({ status: v === 'OPEN' ? '' : v })}
        >
          <option value="ALL">{vi.common.all}</option>
          {STATUSES.map((s) => (
            <option key={s} value={s}>
              {vi.status.report[s]}
            </option>
          ))}
        </FilterSelect>
        <FilterSelect
          id="r-type"
          label={vi.reports.columns.type}
          value={filters.type}
          onChange={(v) => setFilters({ type: v })}
        >
          <option value="">{vi.common.all}</option>
          {TYPES.map((t) => (
            <option key={t} value={t}>
              {vi.reports.targetTypes[t]}
            </option>
          ))}
        </FilterSelect>
        {!!reasons.data?.length && (
          <FilterSelect
            id="r-reason"
            label={vi.reports.columns.reason}
            value={filters.reason}
            onChange={(v) => setFilters({ reason: v })}
          >
            <option value="">{vi.common.all}</option>
            {reasons.data.map((r) => (
              <option key={r.id} value={String(r.id)}>
                {r.label ?? r.code}
              </option>
            ))}
          </FilterSelect>
        )}
        <FilterSelect
          id="r-mine"
          label={vi.reports.columns.assignee}
          value={filters.mine}
          onChange={(v) => setFilters({ mine: v })}
        >
          <option value="">{vi.reports.assigneeFilter.all}</option>
          <option value="1">{vi.reports.assigneeFilter.mine}</option>
        </FilterSelect>
      </div>

      <div className={cn('grid gap-4', reportId && 'xl:grid-cols-[minmax(0,1fr),minmax(0,1.1fr)]')}>
        <div className={cn(reportId && 'hidden xl:block')}>
          <DataTable
            caption={vi.reports.title}
            columns={columns}
            rows={rows}
            rowKey={(r) => r.id ?? ''}
            isLoading={list.isLoading}
            error={list.error}
            onRetry={() => void list.refetch()}
            onRowClick={(r) => open(r.id)}
            selectedKey={reportId}
            hasMore={list.hasNextPage}
            onLoadMore={() => void list.fetchNextPage()}
            isLoadingMore={list.isFetchingNextPage}
            emptyTitle={vi.common.emptyFiltered}
          />
        </div>
        {reportId && (
          <ReportDetailPanel key={reportId} reportId={reportId} onDecided={goToNextOpen} />
        )}
      </div>

      <DecisionDialog
        open={bulkOpen}
        onOpenChange={setBulkOpen}
        reports={selectedItems}
        onDecided={() => setSelected({})}
      />
    </div>
  );
}

function ReportDetailPanel({ reportId, onDecided }: { reportId: string; onDecided: () => void }) {
  const { userId } = useAuth();
  const [decision, setDecision] = useState<'UPHELD' | 'DISMISSED' | null>(null);
  const [reassignOpen, setReassignOpen] = useState(false);
  const [imageRetried, setImageRetried] = useState(false);

  const detail = useQuery({
    queryKey: reportKeys.detail(reportId),
    queryFn: ({ signal }) => reportsApi.detail(reportId, signal),
    staleTime: 15_000,
  });
  const report = detail.data?.report;
  const invalidate = [['reports'], reportKeys.detail(reportId)];

  const claim = useAdminCommand({
    mutationFn: () => reportsApi.claim(reportId, report?.version ?? 0),
    invalidate,
    success: vi.reports.claimed,
    toastErrors: true,
  });
  const reassign = useAdminCommand({
    mutationFn: (v: { assigneeId: string; reason: string }) =>
      reportsApi.reassign(reportId, {
        version: report?.version ?? 0,
        assigneeId: v.assigneeId,
        reason: v.reason || undefined,
      }),
    invalidate,
    success: vi.reports.reassigned,
    onSuccess: () => setReassignOpen(false),
  });

  if (detail.isLoading) return <LoadingState />;
  if (detail.error)
    return <ProblemAlert error={detail.error} onRetry={() => void detail.refetch()} />;
  if (!detail.data || !report) return <EmptyState />;
  const d = detail.data;
  const decided = isDecided(report);
  const mine = report.assignedTo === userId;

  return (
    <section aria-label={vi.common.details} className="flex min-w-0 flex-col gap-3">
      <Button asChild variant="ghost" size="sm" className="self-start xl:hidden">
        <Link to={`/reports${window.location.search}`}>
          <ArrowLeft aria-hidden />
          {vi.common.back}
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row flex-wrap items-center justify-between gap-2">
          <CardTitle>
            {report.targetType ? vi.reports.targetTypes[report.targetType] : ''} ·{' '}
            {report.reasonLabel ?? report.reasonCode}
          </CardTitle>
          <ReportStatusBadge status={report.status} />
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          <Fields
            items={[
              [
                vi.reports.columns.target,
                <UserChip key="t" id={report.targetUserId} name={report.targetUserName} />,
              ],
              [
                vi.reports.columns.reporter,
                <UserChip key="r" id={report.reporterId} name={report.reporterName} />,
              ],
              [vi.common.createdAt, <DateTime key="c" value={report.createdAt} />],
              [
                vi.reports.columns.assignee,
                report.assignedTo
                  ? mine
                    ? vi.reports.me
                    : report.assignedTo.slice(0, 8)
                  : vi.reports.notAssigned,
              ],
            ]}
          />
          {report.description && (
            <div>
              <h3 className="mb-1 text-xs text-muted-foreground">{vi.reports.description}</h3>
              <p className="whitespace-pre-wrap rounded-md bg-muted p-3 text-sm">
                {report.description}
              </p>
            </div>
          )}
          {report.targetUserId && (
            <Button asChild variant="link" size="sm" className="self-start px-0">
              <Link to={`/users/${report.targetUserId}`}>
                <ExternalLink aria-hidden />
                {vi.users.open360}
              </Link>
            </Button>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle className="text-sm">{vi.reports.snapshot}</CardTitle>
        </CardHeader>
        <CardContent>
          <Snapshot value={d.targetSnapshot} />
        </CardContent>
      </Card>

      {!!d.evidenceUrls?.length && (
        <Card>
          <CardHeader>
            <CardTitle className="text-sm">{vi.reports.evidence}</CardTitle>
          </CardHeader>
          <CardContent className="grid grid-cols-3 gap-2">
            {d.evidenceUrls.map((url, i) => (
              <a
                key={url}
                href={url}
                target="_blank"
                rel="noreferrer noopener"
                className="block overflow-hidden rounded-md border"
              >
                <img
                  src={url}
                  alt={`${vi.reports.evidence} ${i + 1}`}
                  className="aspect-square w-full object-cover"
                  loading="lazy"
                  onError={() => {
                    // Presigned URLs expire after 10 minutes: refetch the detail once.
                    if (!imageRetried) {
                      setImageRetried(true);
                      void detail.refetch();
                    }
                  }}
                />
              </a>
            ))}
          </CardContent>
        </Card>
      )}

      <div className="grid gap-3 md:grid-cols-2">
        <Card>
          <CardHeader>
            <CardTitle className="text-sm">{vi.reports.targetSanctions}</CardTitle>
          </CardHeader>
          <CardContent className="flex flex-col gap-2 text-sm">
            {!d.targetUserSanctions?.length && (
              <p className="text-muted-foreground">{vi.common.none}</p>
            )}
            {d.targetUserSanctions?.map((s) => (
              <div key={s.id} className="flex items-center justify-between gap-2">
                <span>{s.type ? vi.sanctions.types[s.type] : '—'}</span>
                <SanctionStatusBadge status={s.status} />
              </div>
            ))}
          </CardContent>
        </Card>
        <Card>
          <CardHeader>
            <CardTitle className="text-sm">{vi.reports.targetReputation}</CardTitle>
          </CardHeader>
          <CardContent className="text-sm">
            <Fields
              items={[
                [vi.users.score, formatNumber(d.targetUserReputation?.score)],
                [vi.users.tier, d.targetUserReputation?.tier],
              ]}
            />
          </CardContent>
        </Card>
      </div>

      {!!d.otherReportsOnTarget?.length && (
        <Card>
          <CardHeader>
            <CardTitle className="text-sm">
              {vi.reports.otherReports} ({d.otherReportsOnTarget.length})
            </CardTitle>
          </CardHeader>
          <CardContent>
            <ul className="flex flex-col gap-1 text-sm">
              {d.otherReportsOnTarget.map((o) => (
                <li key={o.id} className="flex items-center justify-between gap-2">
                  <Link
                    to={`/reports/${o.id}${window.location.search}`}
                    className="hover:underline"
                  >
                    {o.reasonLabel ?? o.reasonCode} · {formatRelative(o.createdAt)}
                  </Link>
                  <ReportStatusBadge status={o.status} />
                </li>
              ))}
            </ul>
          </CardContent>
        </Card>
      )}

      {decided && (
        <Card>
          <CardHeader>
            <CardTitle className="text-sm">{vi.reports.resolution}</CardTitle>
          </CardHeader>
          <CardContent>
            <Fields
              items={[
                [vi.reports.action, d.actionTaken ? vi.reports.actions[d.actionTaken] : '—'],
                [vi.common.reason, d.resolutionNote],
                ['Xử lý lúc', <DateTime key="h" value={d.handledAt} />],
              ]}
            />
          </CardContent>
        </Card>
      )}

      {!decided && (
        <div className="sticky bottom-0 z-10 flex flex-wrap gap-2 rounded-lg border bg-background/95 p-3 shadow-sm backdrop-blur">
          {!mine && (
            <Button
              variant="secondary"
              onClick={() => claim.mutate(undefined)}
              loading={claim.isPending}
            >
              <Hand aria-hidden />
              {vi.reports.claim}
            </Button>
          )}
          <Button variant="outline" onClick={() => setReassignOpen(true)}>
            <UserRoundCog aria-hidden />
            {vi.reports.reassign}
          </Button>
          <div className="flex flex-1 justify-end gap-2">
            <Button variant="outline" onClick={() => setDecision('DISMISSED')}>
              {vi.reports.dismiss}
            </Button>
            <Button variant="destructive" onClick={() => setDecision('UPHELD')}>
              {vi.reports.uphold}
            </Button>
          </div>
        </div>
      )}

      <DecisionDialog
        open={!!decision}
        onOpenChange={(o) => !o && setDecision(null)}
        reports={[report]}
        initialOutcome={decision ?? 'UPHELD'}
        onDecided={onDecided}
      />
      <ReassignDialog
        open={reassignOpen}
        onOpenChange={setReassignOpen}
        excludeId={report.assignedTo}
        pending={reassign.isPending}
        error={reassign.error}
        onSubmit={(assigneeId, reason) => reassign.mutate({ assigneeId, reason })}
      />
    </section>
  );
}
