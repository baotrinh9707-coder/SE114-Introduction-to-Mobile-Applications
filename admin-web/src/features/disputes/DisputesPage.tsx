import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Hand, ImagePlus, MessagesSquare, Wallet } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import type {
  AdminDisputeView,
  DisputeAction,
  DisputeStatus,
  DisputeType,
  EvidenceView,
} from '@/api/types';
import { useAuth } from '@/auth/AuthProvider';
import { DataTable, type Column } from '@/components/DataTable';
import { ReasonDialog, REASON_MAX } from '@/components/Dialogs';
import { DateTime, Fields, IdText, Money, UserChip } from '@/components/Display';
import { Field } from '@/components/Field';
import { EmptyState, LoadingState, PageHeader, ProblemAlert } from '@/components/States';
import { DisputeStatusBadge, PaymentStatusBadge } from '@/components/StatusBadge';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  SheetContent,
} from '@/components/ui/dialog';
import { Select, Textarea } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Tabs, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { vi } from '@/i18n/vi';
import { formatDateTime, formatRelative, formatVnd } from '@/lib/format';
import { useCursorList, useUrlFilters } from '@/lib/hooks';
import { useAdminCommand } from '@/lib/mutations';
import { cn } from '@/lib/utils';
import {
  ACCEPTED_IMAGE_TYPES,
  disputeKeys,
  disputesApi,
  MAX_IMAGE_BYTES,
  type DisputeFilters,
} from './api';
import {
  actionsForType,
  approvalBlock,
  hasHeldMoney,
  isClosed,
  isMoneyAction,
  isParty,
  validateActions,
} from './disputeRules';

const STATUSES: DisputeStatus[] = [
  'OPEN',
  'IN_REVIEW',
  'RESOLVED_UPHELD',
  'RESOLVED_REJECTED',
  'WITHDRAWN',
];
const TYPES: DisputeType[] = ['TRANSACTION', 'PAYMENT', 'NO_SHOW', 'REVIEW'];

function amountOf(d: AdminDisputeView): number | undefined {
  return d.payment?.total ?? d.transaction?.price;
}

export function DisputesPage() {
  const { disputeId } = useParams();
  const navigate = useNavigate();
  const { can } = useAuth();
  const canDecide = can('DISPUTES_DECIDE');
  const canApproveMoney = can('DISPUTES_APPROVE_MONEY');
  const [filters, setFilters] = useUrlFilters(['tab', 'status', 'type'] as const);
  // Finance sees "Chờ duyệt" first.
  const tab = filters.tab || (canApproveMoney && !canDecide ? 'awaiting' : 'queue');
  const query: DisputeFilters =
    tab === 'awaiting'
      ? { awaitingApproval: true }
      : { status: filters.status || undefined, type: filters.type || undefined };

  const list = useCursorList(
    disputeKeys.list(query),
    (cursor, signal) => disputesApi.list({ ...query, cursor }, signal),
    {
      staleTime: 15_000,
    },
  );

  const columns: Column<AdminDisputeView>[] = [
    {
      key: 'type',
      header: vi.disputes.columns.type,
      cell: (d) => (
        <span className="flex flex-wrap items-center gap-1">
          {d.type ? vi.disputes.types[d.type] : '—'}
          {hasHeldMoney(d) && (
            <Badge tone="warning">
              <Wallet className="h-3 w-3" aria-hidden />
              {vi.disputes.heldMoney}
            </Badge>
          )}
        </span>
      ),
    },
    {
      key: 'parties',
      header: vi.disputes.columns.parties,
      cell: (d) => (
        <span className="flex flex-col">
          <UserChip id={d.raisedBy} name={d.raisedByName} />
          <span className="text-xs text-muted-foreground">
            ↳ <UserChip id={d.againstUserId} name={d.againstUserName} />
          </span>
        </span>
      ),
    },
    {
      key: 'amount',
      header: vi.disputes.columns.amount,
      cell: (d) => <Money amount={amountOf(d)} />,
    },
    {
      key: 'age',
      header: vi.disputes.columns.age,
      hideOnMobile: true,
      cell: (d) => formatRelative(d.createdAt),
    },
    {
      key: 'status',
      header: vi.common.status,
      cell: (d) => (
        <span className="flex flex-wrap gap-1">
          <DisputeStatusBadge status={d.status} />
          {d.proposal && !isClosed(d) && <Badge tone="info">{vi.disputes.proposal}</Badge>}
        </span>
      ),
    },
  ];

  return (
    <div>
      <PageHeader title={vi.disputes.title} />
      <Tabs value={tab} onValueChange={(v) => setFilters({ tab: v })} className="mb-4">
        <TabsList>
          <TabsTrigger value="queue">{vi.disputes.tabs.queue}</TabsTrigger>
          {canApproveMoney && (
            <TabsTrigger value="awaiting">{vi.disputes.tabs.awaiting}</TabsTrigger>
          )}
        </TabsList>
      </Tabs>
      {tab === 'queue' && (
        <div className="mb-4 flex flex-col gap-3 sm:flex-row">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="d-status">{vi.common.status}</Label>
            <Select
              id="d-status"
              value={filters.status}
              onChange={(e) => setFilters({ status: e.target.value })}
              className="sm:w-44"
            >
              <option value="">{vi.common.all}</option>
              {STATUSES.map((s) => (
                <option key={s} value={s}>
                  {vi.status.dispute[s]}
                </option>
              ))}
            </Select>
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="d-type">{vi.disputes.columns.type}</Label>
            <Select
              id="d-type"
              value={filters.type}
              onChange={(e) => setFilters({ type: e.target.value })}
              className="sm:w-44"
            >
              <option value="">{vi.common.all}</option>
              {TYPES.map((t) => (
                <option key={t} value={t}>
                  {vi.disputes.types[t]}
                </option>
              ))}
            </Select>
          </div>
        </div>
      )}
      <div
        className={cn('grid gap-4', disputeId && 'xl:grid-cols-[minmax(0,0.9fr),minmax(0,1.1fr)]')}
      >
        <div className={cn(disputeId && 'hidden xl:block')}>
          <DataTable
            caption={vi.disputes.title}
            columns={columns}
            rows={list.rows}
            rowKey={(d) => d.id ?? ''}
            isLoading={list.isLoading}
            error={list.error}
            onRetry={() => void list.refetch()}
            onRowClick={(d) => d.id && navigate(`/disputes/${d.id}${window.location.search}`)}
            selectedKey={disputeId}
            hasMore={list.hasNextPage}
            onLoadMore={() => void list.fetchNextPage()}
            isLoadingMore={list.isFetchingNextPage}
          />
        </div>
        {disputeId && <DisputeDetail key={disputeId} disputeId={disputeId} />}
      </div>
    </div>
  );
}

function EvidenceColumn({ title, items }: { title: string; items: EvidenceView[] }) {
  return (
    <div className="flex flex-col gap-2">
      <h4 className="text-xs font-medium text-muted-foreground">{title}</h4>
      {!items.length && <p className="text-sm text-muted-foreground">{vi.common.none}</p>}
      {items.map((e) => (
        <div key={e.id} className="rounded-md border p-2 text-sm">
          {e.text && <p className="whitespace-pre-wrap">{e.text}</p>}
          {e.url && (
            <a
              href={e.url}
              target="_blank"
              rel="noreferrer noopener"
              className="mt-1 block overflow-hidden rounded"
            >
              <img
                src={e.url}
                alt={title}
                className="max-h-40 w-full object-cover"
                loading="lazy"
              />
            </a>
          )}
          <DateTime value={e.createdAt} className="mt-1 block text-xs text-muted-foreground" />
        </div>
      ))}
    </div>
  );
}

function DisputeDetail({ disputeId }: { disputeId: string }) {
  const { userId, can } = useAuth();
  const canDecide = can('DISPUTES_DECIDE');
  const canApproveMoney = can('DISPUTES_APPROVE_MONEY');
  const [transcriptOpen, setTranscriptOpen] = useState(false);
  const [evidenceOpen, setEvidenceOpen] = useState(false);
  const [decideOpen, setDecideOpen] = useState(false);
  const [approveOpen, setApproveOpen] = useState(false);
  const [rejectOpen, setRejectOpen] = useState(false);

  const detail = useQuery({
    queryKey: disputeKeys.detail(disputeId),
    queryFn: ({ signal }) => disputesApi.detail(disputeId, signal),
    staleTime: 15_000,
  });
  const d = detail.data;
  const invalidate = [['disputes'], disputeKeys.detail(disputeId)];

  const claim = useAdminCommand({
    mutationFn: () => disputesApi.claim(disputeId, d?.version ?? 0),
    invalidate,
    success: vi.disputes.claimed,
    toastErrors: true,
  });
  const approve = useAdminCommand({
    mutationFn: () => disputesApi.approve(disputeId, d?.version ?? 0),
    invalidate,
    success: vi.disputes.approved,
    onSuccess: () => setApproveOpen(false),
  });
  const reject = useAdminCommand({
    mutationFn: (reason: string) => disputesApi.rejectProposal(disputeId, d?.version ?? 0, reason),
    invalidate,
    success: vi.disputes.rejected,
    onSuccess: () => setRejectOpen(false),
  });

  if (detail.isLoading) return <LoadingState />;
  if (detail.error)
    return <ProblemAlert error={detail.error} onRetry={() => void detail.refetch()} />;
  if (!d) return <EmptyState />;

  const closed = isClosed(d);
  const mine = d.assignedTo === userId;
  const party = isParty(d, userId);
  const block = approvalBlock(d, userId);
  const evidence = d.evidence ?? [];
  const byRaiser = evidence.filter((e) => e.submittedBy === d.raisedBy);
  const byOther = evidence.filter((e) => e.submittedBy === d.againstUserId);
  const byStaff = evidence.filter(
    (e) => e.submittedBy !== d.raisedBy && e.submittedBy !== d.againstUserId,
  );
  const amount = amountOf(d);
  const moneyActions = (d.proposal?.actions ?? []).filter(isMoneyAction);

  const timeline: [string, string | undefined, string?][] = [
    [vi.disputes.timelineOpened, d.createdAt, d.description],
    ...evidence.map((e): [string, string | undefined, string?] => [
      `${vi.disputes.evidence} (${e.kind ?? ''})`,
      e.createdAt,
    ]),
    ...(d.proposal
      ? [
          [vi.disputes.timelineProposal, d.proposal.proposedAt, d.proposal.note] as [
            string,
            string | undefined,
            string?,
          ],
        ]
      : []),
    ...(d.resolvedAt
      ? [
          [vi.disputes.timelineResolved, d.resolvedAt, d.resolutionNote] as [
            string,
            string | undefined,
            string?,
          ],
        ]
      : []),
    ...(d.withdrawnAt
      ? [[vi.disputes.timelineWithdrawn, d.withdrawnAt] as [string, string | undefined, string?]]
      : []),
  ];
  timeline.sort((a, b) => (a[1] ?? '').localeCompare(b[1] ?? ''));

  return (
    <section className="flex min-w-0 flex-col gap-3" aria-label={vi.common.details}>
      <Button asChild variant="ghost" size="sm" className="self-start xl:hidden">
        <Link to={`/disputes${window.location.search}`}>
          <ArrowLeft aria-hidden />
          {vi.common.back}
        </Link>
      </Button>

      <Card>
        <CardHeader className="flex-row flex-wrap items-center justify-between gap-2">
          <CardTitle>
            {vi.disputes.title} · {d.type ? vi.disputes.types[d.type] : ''}
          </CardTitle>
          <span className="flex gap-1">
            {hasHeldMoney(d) && <Badge tone="warning">{vi.disputes.heldMoney}</Badge>}
            <DisputeStatusBadge status={d.status} />
          </span>
        </CardHeader>
        <CardContent>
          <Fields
            items={[
              [vi.disputes.raisedBy, <UserChip key="r" id={d.raisedBy} name={d.raisedByName} />],
              [
                vi.disputes.against,
                <UserChip key="a" id={d.againstUserId} name={d.againstUserName} />,
              ],
              [vi.disputes.reason, d.reasonCode],
              [vi.disputes.columns.amount, <Money key="m" amount={amount} />],
              [vi.disputes.columns.age, formatRelative(d.createdAt)],
              [
                vi.disputes.columns.assignee,
                d.assignedTo ? (
                  mine ? (
                    vi.reports.me
                  ) : (
                    <IdText key="i" id={d.assignedTo} />
                  )
                ) : (
                  vi.reports.notAssigned
                ),
              ],
            ]}
          />
          {d.description && (
            <p className="mt-3 whitespace-pre-wrap rounded-md bg-muted p-3 text-sm">
              {d.description}
            </p>
          )}
        </CardContent>
      </Card>

      {d.proposal && !closed && (
        <Card className="border-primary/40">
          <CardHeader>
            <CardTitle className="text-sm">{vi.disputes.proposal}</CardTitle>
            <p className="text-xs text-muted-foreground">
              {vi.disputes.proposalBy(
                d.proposal.proposedBy === userId
                  ? vi.staff.you
                  : (d.proposal.proposedBy ?? '').slice(0, 8),
                formatDateTime(d.proposal.proposedAt),
              )}
            </p>
          </CardHeader>
          <CardContent className="flex flex-col gap-3">
            <p className="text-sm">
              <strong>{d.proposal.outcome ? vi.disputes.outcomes[d.proposal.outcome] : ''}</strong>
              {' · '}
              {(d.proposal.actions ?? []).map((a) => vi.disputes.actions[a]).join(', ') ||
                vi.common.none}
            </p>
            {moneyActions.map((a) => (
              <p key={a} className="rounded-md bg-warning/10 p-2 text-sm font-medium text-warning">
                {a === 'REFUND' || a === 'RELEASE'
                  ? vi.disputes.moneyEffect[a](formatVnd(amount))
                  : null}
              </p>
            ))}
            {d.proposal.note && <p className="whitespace-pre-wrap text-sm">{d.proposal.note}</p>}
            {canApproveMoney && (
              <div className="flex flex-wrap items-center gap-2">
                {block !== 'none' ? (
                  <p className="text-sm text-muted-foreground">
                    {block === 'selfProposed'
                      ? vi.disputes.selfProposed
                      : vi.errors.codes.SAME_OPERATOR_FORBIDDEN}
                  </p>
                ) : (
                  <>
                    <Button onClick={() => setApproveOpen(true)}>{vi.disputes.approve}</Button>
                    <Button variant="outline" onClick={() => setRejectOpen(true)}>
                      {vi.disputes.reject}
                    </Button>
                  </>
                )}
              </div>
            )}
          </CardContent>
        </Card>
      )}

      <Card>
        <CardHeader>
          <CardTitle className="text-sm">{vi.disputes.timeline}</CardTitle>
        </CardHeader>
        <CardContent>
          <ol className="relative flex flex-col gap-3 border-l pl-4">
            {timeline.map(([label, at, note], i) => (
              <li key={i} className="text-sm">
                <span
                  className="absolute -left-1.5 mt-1.5 h-3 w-3 rounded-full border bg-background"
                  aria-hidden
                />
                <p className="font-medium">{label}</p>
                <DateTime value={at} className="text-xs text-muted-foreground" />
                {note && <p className="mt-1 whitespace-pre-wrap text-muted-foreground">{note}</p>}
              </li>
            ))}
          </ol>
        </CardContent>
      </Card>

      <Card>
        <CardHeader className="flex-row flex-wrap items-center justify-between gap-2">
          <CardTitle className="text-sm">{vi.disputes.evidence}</CardTitle>
          {canDecide && !closed && (
            <Button size="sm" variant="outline" onClick={() => setEvidenceOpen(true)}>
              <ImagePlus aria-hidden />
              {vi.disputes.addEvidence}
            </Button>
          )}
        </CardHeader>
        <CardContent className="grid gap-4 md:grid-cols-3">
          <EvidenceColumn title={vi.disputes.evidenceRaiser} items={byRaiser} />
          <EvidenceColumn title={vi.disputes.evidenceOther} items={byOther} />
          <EvidenceColumn title={vi.disputes.evidenceStaff} items={byStaff} />
        </CardContent>
      </Card>

      <div className="grid gap-3 md:grid-cols-2">
        <Card>
          <CardHeader>
            <CardTitle className="text-sm">{vi.disputes.trade}</CardTitle>
          </CardHeader>
          <CardContent>
            {d.transaction ? (
              <Fields
                items={[
                  ['Mã', <IdText key="i" id={d.transaction.id} />],
                  [vi.common.status, d.transaction.status],
                  ['Giá', <Money key="p" amount={d.transaction.price} />],
                  [vi.disputes.onHold, d.transaction.onHold ? vi.common.yes : vi.common.no],
                ]}
              />
            ) : (
              <p className="text-sm text-muted-foreground">{vi.common.none}</p>
            )}
          </CardContent>
        </Card>
        <Card>
          <CardHeader>
            <CardTitle className="text-sm">{vi.disputes.payment}</CardTitle>
          </CardHeader>
          <CardContent>
            {d.payment ? (
              <Fields
                items={[
                  [vi.finance.columns.method, d.payment.method],
                  [vi.common.status, <PaymentStatusBadge key="s" status={d.payment.status} />],
                  [vi.finance.columns.amount, <Money key="a" amount={d.payment.amount} />],
                  [vi.finance.columns.total, <Money key="t" amount={d.payment.total} />],
                ]}
              />
            ) : (
              <p className="text-sm text-muted-foreground">{vi.common.none}</p>
            )}
          </CardContent>
        </Card>
      </div>

      {canDecide && !closed && (
        <div className="sticky bottom-0 z-10 flex flex-wrap gap-2 rounded-lg border bg-background/95 p-3 shadow-sm backdrop-blur">
          <Button variant="outline" onClick={() => setTranscriptOpen(true)}>
            <MessagesSquare aria-hidden />
            {vi.disputes.transcript}
          </Button>
          {party ? (
            <p className="self-center text-sm text-muted-foreground">
              {vi.errors.codes.SAME_OPERATOR_FORBIDDEN}
            </p>
          ) : !mine ? (
            <Button
              variant="secondary"
              onClick={() => claim.mutate(undefined)}
              loading={claim.isPending}
            >
              <Hand aria-hidden />
              {vi.disputes.claim}
            </Button>
          ) : (
            !d.proposal && (
              <Button className="ml-auto" onClick={() => setDecideOpen(true)}>
                {vi.disputes.decide}
              </Button>
            )
          )}
        </div>
      )}

      {transcriptOpen && (
        <TranscriptDrawer
          disputeId={disputeId}
          dispute={d}
          onClose={() => setTranscriptOpen(false)}
        />
      )}
      <EvidenceDialog open={evidenceOpen} onOpenChange={setEvidenceOpen} disputeId={disputeId} />
      <ResolutionDialog open={decideOpen} onOpenChange={setDecideOpen} dispute={d} />
      <Dialog
        open={approveOpen}
        onOpenChange={(o) => {
          setApproveOpen(o);
          if (!o) approve.reset();
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{vi.disputes.approve}</DialogTitle>
            <DialogDescription>
              {moneyActions
                .map((a) =>
                  a === 'REFUND' || a === 'RELEASE'
                    ? vi.disputes.moneyEffect[a](formatVnd(amount))
                    : '',
                )
                .join('. ')}
            </DialogDescription>
          </DialogHeader>
          <ProblemAlert error={approve.error} />
          <DialogFooter>
            <Button variant="outline" onClick={() => setApproveOpen(false)}>
              {vi.common.cancel}
            </Button>
            <Button onClick={() => approve.mutate(undefined)} loading={approve.isPending}>
              {vi.disputes.approve}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
      <ReasonDialog
        open={rejectOpen}
        onOpenChange={(o) => {
          setRejectOpen(o);
          if (!o) reject.reset();
        }}
        title={vi.disputes.reject}
        confirmLabel={vi.disputes.reject}
        variant="destructive"
        pending={reject.isPending}
        error={reject.error}
        onSubmit={(reason) => reject.mutate(reason)}
      />
    </section>
  );
}

function TranscriptDrawer({
  disputeId,
  dispute,
  onClose,
}: {
  disputeId: string;
  dispute: AdminDisputeView;
  onClose: () => void;
}) {
  const transcript = useQuery({
    queryKey: ['transcript', disputeId],
    queryFn: ({ signal }) => disputesApi.transcript(disputeId, signal),
    staleTime: Infinity,
    gcTime: 0,
    refetchOnWindowFocus: false,
    retry: false,
  });
  const nameOf = (id?: string) =>
    id === dispute.raisedBy
      ? dispute.raisedByName
      : id === dispute.againstUserId
        ? dispute.againstUserName
        : id?.slice(0, 8);
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <SheetContent>
        <DialogTitle>{vi.disputes.transcriptTitle}</DialogTitle>
        <DialogDescription>{vi.disputes.transcriptAudit}</DialogDescription>
        {transcript.isLoading && <LoadingState />}
        <ProblemAlert error={transcript.error} />
        {transcript.data && !transcript.data.length && (
          <EmptyState title={vi.disputes.noTranscript} />
        )}
        <ol className="flex flex-col gap-2">
          {transcript.data?.map((m) => (
            <li
              key={m.id}
              className={cn(
                'max-w-[85%] rounded-lg p-2 text-sm',
                m.senderId === dispute.raisedBy ? 'self-end bg-primary/10' : 'self-start bg-muted',
              )}
            >
              <p className="text-xs font-medium">{nameOf(m.senderId) ?? vi.common.system}</p>
              {/* User content: rendered as text only. */}
              <p className="whitespace-pre-wrap break-words">{m.summary}</p>
              <DateTime value={m.createdAt} className="text-[11px] text-muted-foreground" />
            </li>
          ))}
        </ol>
      </SheetContent>
    </Dialog>
  );
}

function EvidenceDialog({
  open,
  onOpenChange,
  disputeId,
}: {
  open: boolean;
  onOpenChange: (o: boolean) => void;
  disputeId: string;
}) {
  const [text, setText] = useState('');
  const [files, setFiles] = useState<File[]>([]);
  const [fileError, setFileError] = useState<string | null>(null);
  useEffect(() => {
    if (open) {
      setText('');
      setFiles([]);
      setFileError(null);
    }
  }, [open]);

  const mutation = useAdminCommand({
    mutationFn: async () => {
      const imageIds: string[] = [];
      for (const f of files) imageIds.push(await disputesApi.uploadEvidenceImage(f));
      return disputesApi.addEvidence(disputeId, {
        ...(text.trim() ? { text: text.trim() } : {}),
        ...(imageIds.length ? { imageIds } : {}),
      });
    },
    invalidate: [disputeKeys.detail(disputeId)],
    success: vi.disputes.evidenceAdded,
    onSuccess: () => onOpenChange(false),
  });

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <form
          className="grid gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (!text.trim() && !files.length) return;
            mutation.mutate(undefined);
          }}
        >
          <DialogHeader>
            <DialogTitle>{vi.disputes.addEvidence}</DialogTitle>
          </DialogHeader>
          <Field
            label={vi.disputes.evidenceText}
            hint={vi.common.charsLeft(REASON_MAX - text.length)}
          >
            <Textarea
              value={text}
              maxLength={REASON_MAX}
              onChange={(e) => setText(e.target.value)}
              rows={3}
            />
          </Field>
          <Field label={vi.disputes.evidencePhotos} error={fileError ?? undefined}>
            <input
              type="file"
              accept={ACCEPTED_IMAGE_TYPES.join(',')}
              multiple
              className="text-sm"
              onChange={(e) => {
                const picked = Array.from(e.target.files ?? []);
                const bad = picked.find(
                  (f) => !ACCEPTED_IMAGE_TYPES.includes(f.type) || f.size > MAX_IMAGE_BYTES,
                );
                if (picked.length > 3) setFileError(vi.disputes.evidencePhotos);
                else if (bad) setFileError(vi.errors.codes.INVALID_IMAGE);
                else {
                  setFileError(null);
                  setFiles(picked);
                }
              }}
            />
          </Field>
          {mutation.isPending && files.length > 0 && (
            <p className="text-sm text-muted-foreground">{vi.disputes.uploading}</p>
          )}
          <ProblemAlert error={mutation.error} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              {vi.common.cancel}
            </Button>
            <Button
              type="submit"
              loading={mutation.isPending}
              disabled={!text.trim() && !files.length}
            >
              {vi.disputes.addEvidence}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function ResolutionDialog({
  open,
  onOpenChange,
  dispute,
}: {
  open: boolean;
  onOpenChange: (o: boolean) => void;
  dispute: AdminDisputeView;
}) {
  const [outcome, setOutcome] = useState<'UPHELD' | 'REJECTED'>('UPHELD');
  const [actions, setActions] = useState<DisputeAction[]>([]);
  const [note, setNote] = useState('');
  const [touched, setTouched] = useState(false);
  useEffect(() => {
    if (open) {
      setOutcome('UPHELD');
      setActions([]);
      setNote('');
      setTouched(false);
    }
  }, [open]);

  const available = actionsForType(dispute.type);
  const problems = validateActions(dispute.type, actions);
  const hasMoney = actions.some(isMoneyAction);
  const id = dispute.id ?? '';
  const mutation = useAdminCommand({
    mutationFn: () =>
      disputesApi.resolve(id, {
        version: dispute.version ?? 0,
        outcome,
        actions,
        note: note.trim(),
      }),
    invalidate: [['disputes'], disputeKeys.detail(id)],
    success: () => (hasMoney ? vi.disputes.proposalSent : vi.disputes.resolved),
    onSuccess: () => onOpenChange(false),
  });

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <form
          className="grid gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            setTouched(true);
            if (!note.trim() || problems.length) return;
            mutation.mutate(undefined);
          }}
        >
          <DialogHeader>
            <DialogTitle>{vi.disputes.decide}</DialogTitle>
          </DialogHeader>
          <fieldset>
            <legend className="mb-2 text-sm font-medium">{vi.disputes.outcome}</legend>
            <div className="flex gap-2">
              {(['UPHELD', 'REJECTED'] as const).map((o) => (
                <label
                  key={o}
                  className="flex flex-1 cursor-pointer items-center gap-2 rounded-md border p-2 text-sm has-[:checked]:border-primary has-[:checked]:bg-accent"
                >
                  <input
                    type="radio"
                    name="d-outcome"
                    checked={outcome === o}
                    onChange={() => setOutcome(o)}
                  />
                  {vi.disputes.outcomes[o]}
                </label>
              ))}
            </div>
          </fieldset>
          <fieldset className="flex flex-col gap-2">
            <legend className="mb-1 text-sm font-medium">{vi.reports.action}</legend>
            {available.map((a) => {
              const inputId = `act-${a}`;
              return (
                <div key={a} className="flex items-center gap-2">
                  <Checkbox
                    id={inputId}
                    checked={actions.includes(a)}
                    onCheckedChange={(c) =>
                      setActions((prev) =>
                        c === true ? [...prev, a] : prev.filter((x) => x !== a),
                      )
                    }
                  />
                  <Label htmlFor={inputId} className="font-normal">
                    {vi.disputes.actions[a]}
                    {(a === 'REFUND' || a === 'RELEASE') && ` · ${formatVnd(amountOf(dispute))}`}
                  </Label>
                </div>
              );
            })}
            {problems.map((p) => (
              <p key={p} className="text-xs font-medium text-destructive" role="alert">
                {vi.disputes.actionRules[p]}
              </p>
            ))}
            {hasMoney && !problems.length && (
              <p className="rounded-md bg-warning/10 p-2 text-xs text-warning">
                {vi.disputes.proposalSent}
              </p>
            )}
          </fieldset>
          <Field
            label={vi.common.note}
            required
            error={touched && !note.trim() ? vi.validation.required : undefined}
            hint={vi.common.charsLeft(REASON_MAX - note.length)}
          >
            <Textarea
              value={note}
              maxLength={REASON_MAX}
              onChange={(e) => setNote(e.target.value)}
              rows={3}
            />
          </Field>
          <ProblemAlert error={mutation.error} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              {vi.common.cancel}
            </Button>
            <Button type="submit" loading={mutation.isPending} disabled={problems.length > 0}>
              {vi.disputes.decide}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
