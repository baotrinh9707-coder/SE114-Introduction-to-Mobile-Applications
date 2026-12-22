import { ChevronDown, ChevronRight } from 'lucide-react';
import { Fragment, useState } from 'react';
import { api } from '@/api/client';
import type { AuditEntry, CursorPage } from '@/api/types';
import { DateTime, IdText } from '@/components/Display';
import { Field } from '@/components/Field';
import { JsonDiff } from '@/components/JsonDiff';
import { EmptyState, LoadingState, PageHeader, ProblemAlert } from '@/components/States';
import { RoleChips } from '@/components/StatusBadge';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { vi } from '@/i18n/vi';
import { TIME_ZONE } from '@/lib/format';
import { useCursorList, useUrlFilters } from '@/lib/hooks';

const KEYS = ['actorId', 'action', 'targetType', 'targetId', 'from', 'to'] as const;
type Key = (typeof KEYS)[number];
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** datetime-local (Vietnam wall clock) → ISO instant. Vietnam has no DST: always +07:00. */
export function vnLocalToInstant(local: string): string {
  if (!local) return '';
  const withSeconds = local.length === 16 ? `${local}:00` : local;
  return new Date(`${withSeconds}+07:00`).toISOString();
}

/** ISO instant → datetime-local value in Vietnam time. */
export function instantToVnLocal(iso: string): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  const parts = new Intl.DateTimeFormat('sv-SE', {
    timeZone: TIME_ZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
  }).format(d);
  return parts.replace(' ', 'T');
}

export function AuditPage() {
  const [filters, setFilters] = useUrlFilters(KEYS);
  const [draft, setDraft] = useState<Record<Key, string>>({
    ...filters,
    from: instantToVnLocal(filters.from),
    to: instantToVnLocal(filters.to),
  });
  const [expanded, setExpanded] = useState<number | null>(null);
  const actorInvalid = !!draft.actorId && !UUID.test(draft.actorId.trim());

  const list = useCursorList(
    ['audit', filters],
    (cursor, signal) =>
      api.get<CursorPage<AuditEntry>>(
        '/admin/audit-log',
        {
          actorId: filters.actorId || undefined,
          action: filters.action || undefined,
          targetType: filters.targetType || undefined,
          targetId: filters.targetId || undefined,
          from: filters.from || undefined,
          to: filters.to || undefined,
          cursor,
          limit: 20,
        },
        signal,
      ),
    { staleTime: 30_000 },
  );

  const rows = list.rows ?? [];

  return (
    <div>
      <PageHeader title={vi.audit.title} description={vi.audit.readOnly} />
      <form
        className="mb-4 grid gap-3 rounded-lg border bg-card p-3 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6"
        onSubmit={(e) => {
          e.preventDefault();
          if (actorInvalid) return;
          setExpanded(null);
          setFilters({
            actorId: draft.actorId.trim(),
            action: draft.action.trim().toUpperCase(),
            targetType: draft.targetType.trim().toUpperCase(),
            targetId: draft.targetId.trim(),
            from: vnLocalToInstant(draft.from),
            to: vnLocalToInstant(draft.to),
          });
        }}
      >
        <Field
          label={vi.audit.filters.actorId}
          error={actorInvalid ? vi.audit.invalidUuid : undefined}
        >
          <Input
            value={draft.actorId}
            onChange={(e) => setDraft({ ...draft, actorId: e.target.value })}
            className="font-mono"
          />
        </Field>
        <Field label={vi.audit.filters.action}>
          <Input
            value={draft.action}
            placeholder="STAFF_CREATED"
            onChange={(e) => setDraft({ ...draft, action: e.target.value })}
          />
        </Field>
        <Field label={vi.audit.filters.targetType}>
          <Input
            value={draft.targetType}
            placeholder="USER"
            onChange={(e) => setDraft({ ...draft, targetType: e.target.value })}
          />
        </Field>
        <Field label={vi.audit.filters.targetId}>
          <Input
            value={draft.targetId}
            onChange={(e) => setDraft({ ...draft, targetId: e.target.value })}
            className="font-mono"
          />
        </Field>
        <Field label={vi.common.from}>
          <Input
            type="datetime-local"
            value={draft.from}
            onChange={(e) => setDraft({ ...draft, from: e.target.value })}
          />
        </Field>
        <Field label={vi.common.to}>
          <Input
            type="datetime-local"
            value={draft.to}
            onChange={(e) => setDraft({ ...draft, to: e.target.value })}
          />
        </Field>
        <div className="flex gap-2 sm:col-span-2 lg:col-span-3 xl:col-span-6">
          <Button type="submit" disabled={actorInvalid}>
            {vi.common.search}
          </Button>
          <Button
            type="button"
            variant="ghost"
            onClick={() => {
              setDraft({ actorId: '', action: '', targetType: '', targetId: '', from: '', to: '' });
              setFilters({
                actorId: '',
                action: '',
                targetType: '',
                targetId: '',
                from: '',
                to: '',
              });
            }}
          >
            {vi.common.clearFilters}
          </Button>
        </div>
      </form>

      {list.isLoading ? (
        <LoadingState />
      ) : list.error && !rows.length ? (
        <ProblemAlert error={list.error} onRetry={() => void list.refetch()} />
      ) : !rows.length ? (
        <EmptyState />
      ) : (
        <div className="flex flex-col gap-3">
          <div className="overflow-x-auto rounded-lg border">
            <table className="w-full text-sm">
              <caption className="sr-only">{vi.audit.title}</caption>
              <thead className="bg-muted/60 text-left text-xs uppercase text-muted-foreground">
                <tr>
                  <th scope="col" className="w-8" />
                  <th scope="col" className="h-10 px-3 font-medium">
                    {vi.audit.columns.time}
                  </th>
                  <th scope="col" className="px-3 font-medium">
                    {vi.audit.columns.actor}
                  </th>
                  <th scope="col" className="px-3 font-medium">
                    {vi.audit.columns.action}
                  </th>
                  <th scope="col" className="px-3 font-medium">
                    {vi.audit.columns.target}
                  </th>
                  <th scope="col" className="hidden px-3 font-medium lg:table-cell">
                    {vi.audit.columns.reason}
                  </th>
                  <th scope="col" className="hidden px-3 font-medium md:table-cell">
                    {vi.audit.columns.ip}
                  </th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => {
                  const open = expanded === r.id;
                  const id = r.id ?? 0;
                  return (
                    <Fragment key={id}>
                      <tr className="border-t align-top">
                        <td className="px-1 py-2">
                          <Button
                            variant="ghost"
                            size="icon"
                            className="h-7 w-7"
                            aria-expanded={open}
                            aria-controls={`audit-${id}`}
                            aria-label={vi.common.details}
                            onClick={() => setExpanded(open ? null : id)}
                          >
                            {open ? <ChevronDown aria-hidden /> : <ChevronRight aria-hidden />}
                          </Button>
                        </td>
                        <td className="px-3 py-2">
                          <DateTime value={r.createdAt} />
                        </td>
                        <td className="px-3 py-2">
                          {r.actorId ? (
                            <span className="flex flex-col gap-0.5">
                              <span title={r.actorId}>
                                {r.actorName ?? <IdText id={r.actorId} />}
                              </span>
                              <RoleChips
                                roles={
                                  r.actorRoles ? r.actorRoles.split(/[,\s]+/).filter(Boolean) : []
                                }
                              />
                            </span>
                          ) : (
                            <span className="text-muted-foreground">{vi.common.system}</span>
                          )}
                        </td>
                        <td className="px-3 py-2 font-mono text-xs">{r.action}</td>
                        <td className="px-3 py-2">
                          <span className="text-xs">{r.targetType}</span> <IdText id={r.targetId} />
                        </td>
                        <td className="hidden max-w-xs px-3 py-2 lg:table-cell">
                          <span className="line-clamp-2">{r.reason ?? '—'}</span>
                        </td>
                        <td className="hidden px-3 py-2 font-mono text-xs md:table-cell">
                          {r.ip ?? '—'}
                        </td>
                      </tr>
                      {open && (
                        <tr id={`audit-${id}`} className="bg-muted/30">
                          <td />
                          <td colSpan={6} className="px-3 py-3">
                            <div className="flex flex-col gap-3">
                              <JsonDiff before={r.before} after={r.after} />
                              <dl className="grid gap-1 text-xs sm:grid-cols-[auto,1fr]">
                                <dt className="text-muted-foreground">{vi.common.requestId}</dt>
                                <dd className="font-mono">{r.requestId ?? '—'}</dd>
                                <dt className="text-muted-foreground">{vi.audit.userAgent}</dt>
                                <dd className="break-all">{r.userAgent ?? '—'}</dd>
                                <dt className="text-muted-foreground">{vi.audit.columns.reason}</dt>
                                <dd>{r.reason ?? '—'}</dd>
                                <dt className="text-muted-foreground">Target ID</dt>
                                <dd className="font-mono">{r.targetId ?? '—'}</dd>
                              </dl>
                            </div>
                          </td>
                        </tr>
                      )}
                    </Fragment>
                  );
                })}
              </tbody>
            </table>
          </div>
          {list.error ? (
            <ProblemAlert error={list.error} onRetry={() => void list.refetch()} />
          ) : null}
          {list.hasNextPage && (
            <div className="flex justify-center">
              <Button
                variant="outline"
                onClick={() => void list.fetchNextPage()}
                loading={list.isFetchingNextPage}
              >
                {vi.common.loadMore}
              </Button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
