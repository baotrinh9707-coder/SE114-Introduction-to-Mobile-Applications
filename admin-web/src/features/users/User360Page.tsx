import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Ban, Eye, MapPin, PauseCircle, TriangleAlert } from 'lucide-react';
import { useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import type { SanctionType, User360 } from '@/api/types';
import { useAuth } from '@/auth/AuthProvider';
import { DateTime, Fields, IdText, Money } from '@/components/Display';
import { EmptyState, LoadingState, ProblemAlert } from '@/components/States';
import {
  AccountStatusBadge,
  DisputeStatusBadge,
  ReportStatusBadge,
  SanctionStatusBadge,
} from '@/components/StatusBadge';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { SanctionDialog } from '@/features/sanctions/SanctionDialog';
import { sanctionAvailability } from '@/features/sanctions/sanctionRules';
import { vi } from '@/i18n/vi';
import { formatNumber, formatPhone } from '@/lib/format';
import { usersApi } from './api';

function SimpleTable({ head, rows }: { head: string[]; rows: React.ReactNode[][] }) {
  if (!rows.length) return <EmptyState />;
  return (
    <div className="overflow-x-auto rounded-lg border">
      <table className="w-full text-sm">
        <thead className="bg-muted/60 text-left text-xs uppercase text-muted-foreground">
          <tr>
            {head.map((h) => (
              <th key={h} scope="col" className="h-9 px-3 font-medium">
                {h}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => (
            <tr key={i} className="border-t">
              {r.map((c, j) => (
                <td key={j} className="px-3 py-2">
                  {c}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function ReportsTable({ rows }: { rows: User360['reportsFiled'] }) {
  return (
    <SimpleTable
      head={[vi.reports.columns.type, vi.common.status, vi.reports.action, vi.common.createdAt]}
      rows={(rows ?? []).map((r) => [
        vi.reports.targetTypes[r.targetType ?? 'USER'],
        <ReportStatusBadge key="s" status={r.status} />,
        r.actionTaken
          ? (vi.reports.actions[r.actionTaken as keyof typeof vi.reports.actions] ?? r.actionTaken)
          : '—',
        <DateTime key="d" value={r.createdAt} />,
      ])}
    />
  );
}

export function User360Page() {
  const { userId = '' } = useParams();
  const { userId: viewerId, can } = useAuth();
  const [dialog, setDialog] = useState<SanctionType | null>(null);

  const query = useQuery({
    queryKey: ['user360', userId],
    queryFn: ({ signal }) => usersApi.get360(userId, signal),
    // Every load writes USER_360_VIEWED: no background refetch.
    staleTime: 5 * 60_000,
    refetchOnWindowFocus: false,
    retry: false,
  });

  if (query.isLoading) return <LoadingState />;
  if (query.error) return <ProblemAlert error={query.error} onRetry={() => void query.refetch()} />;
  const data = query.data;
  const p = data?.profile;
  if (!data || !p) return <EmptyState />;

  const availability = sanctionAvailability({ id: p.id, role: p.role, status: p.status }, viewerId);
  const name = p.displayName || vi.common.unknownUser;

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="self-start">
        <Link to="/users">
          <ArrowLeft aria-hidden />
          {vi.common.back}
        </Link>
      </Button>

      <div
        role="note"
        className="flex items-center gap-2 rounded-md border border-primary/30 bg-accent px-3 py-2 text-sm text-accent-foreground"
      >
        <Eye className="h-4 w-4" aria-hidden />
        {vi.users.auditBanner}
      </div>

      <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <h1 className="text-xl font-semibold">{name}</h1>
          <div className="mt-1 flex flex-wrap items-center gap-2 text-sm text-muted-foreground">
            <AccountStatusBadge status={p.status} suspendedUntil={p.suspendedUntil} />
            {p.role === 'ADMIN' && <Badge tone="info">Staff</Badge>}
            <IdText id={p.id} />
          </div>
        </div>
        {can('SANCTIONS_MANAGE') && (
          <div className="flex flex-wrap gap-2">
            {availability.forbidden ? (
              <p className="text-sm text-muted-foreground">{vi.users.staffNoActions}</p>
            ) : (
              <>
                <Button
                  variant="outline"
                  disabled={!availability.warn}
                  onClick={() => setDialog('WARNING')}
                >
                  <TriangleAlert aria-hidden />
                  {vi.sanctions.warn}
                </Button>
                <Button
                  variant="warning"
                  disabled={!availability.suspend}
                  onClick={() => setDialog('SUSPENSION')}
                >
                  <PauseCircle aria-hidden />
                  {vi.sanctions.suspend}
                </Button>
                <Button
                  variant="destructive"
                  disabled={!availability.ban}
                  onClick={() => setDialog('PERMANENT_BAN')}
                >
                  <Ban aria-hidden />
                  {vi.sanctions.ban}
                </Button>
              </>
            )}
          </div>
        )}
      </div>

      <Tabs defaultValue="profile">
        <TabsList>
          <TabsTrigger value="profile">{vi.users.tabs.profile}</TabsTrigger>
          <TabsTrigger value="reputation">{vi.users.tabs.reputation}</TabsTrigger>
          <TabsTrigger value="sanctions">
            {vi.users.tabs.sanctions} ({data.sanctions?.length ?? 0})
          </TabsTrigger>
          <TabsTrigger value="reports">{vi.users.tabs.reports}</TabsTrigger>
          <TabsTrigger value="transactions">
            {vi.users.tabs.transactions} ({data.transactions?.length ?? 0})
          </TabsTrigger>
          <TabsTrigger value="disputes">
            {vi.users.tabs.disputes} ({data.disputes?.length ?? 0})
          </TabsTrigger>
          <TabsTrigger value="verifications">{vi.users.tabs.verifications}</TabsTrigger>
        </TabsList>

        <TabsContent value="profile">
          <Card>
            <CardContent className="pt-4">
              <Fields
                items={[
                  [vi.users.columns.name, p.displayName],
                  [
                    vi.users.columns.phone,
                    <span key="p" className="tabular">
                      {formatPhone(p.phone)}
                    </span>,
                  ],
                  [vi.users.columns.email, p.email],
                  [vi.users.role, p.role],
                  [vi.users.phoneVerified, p.phoneVerified ? vi.common.yes : vi.common.no],
                  [vi.users.emailVerified, p.emailVerified ? vi.common.yes : vi.common.no],
                  [vi.users.columns.createdAt, <DateTime key="c" value={p.createdAt} />],
                  ['Yêu cầu xoá lúc', <DateTime key="d" value={p.deletionRequestedAt} />],
                ]}
              />
            </CardContent>
          </Card>
        </TabsContent>

        <TabsContent value="reputation">
          <Card>
            <CardContent className="pt-4">
              <Fields
                items={[
                  [vi.users.score, formatNumber(data.reputation?.score)],
                  [vi.users.tier, data.reputation?.tier],
                  [vi.users.reviews, formatNumber(data.reputation?.publishedReviewCount)],
                  [vi.users.completedTrades, formatNumber(data.reputation?.completedTradeCount)],
                ]}
              />
            </CardContent>
          </Card>
        </TabsContent>

        <TabsContent value="sanctions">
          <SimpleTable
            head={[
              vi.sanctions.columns.type,
              vi.common.status,
              vi.sanctions.columns.reason,
              vi.sanctions.columns.period,
            ]}
            rows={(data.sanctions ?? []).map((s) => [
              s.type ? vi.sanctions.types[s.type] : '—',
              <SanctionStatusBadge key="s" status={s.status} />,
              s.reason ?? '—',
              <span key="p" className="text-xs">
                <DateTime value={s.startsAt} /> →{' '}
                {s.endsAt ? <DateTime value={s.endsAt} /> : vi.sanctions.forever}
              </span>,
            ])}
          />
        </TabsContent>

        <TabsContent value="reports" className="grid gap-4 lg:grid-cols-2">
          <div>
            <h2 className="mb-2 text-sm font-semibold">{vi.users.reportsAbout}</h2>
            <ReportsTable rows={data.reportsAbout} />
          </div>
          <div>
            <h2 className="mb-2 text-sm font-semibold">{vi.users.reportsFiled}</h2>
            <ReportsTable rows={data.reportsFiled} />
          </div>
        </TabsContent>

        <TabsContent value="transactions">
          <SimpleTable
            head={['Mã', vi.common.status, 'Giá', 'Thanh toán', 'Hoàn tất']}
            rows={(data.transactions ?? []).map((t) => [
              <IdText key="i" id={t.id} />,
              <span key="s">
                {t.status}
                {t.onHold && (
                  <Badge tone="warning" className="ml-1">
                    {vi.disputes.onHold}
                  </Badge>
                )}
              </span>,
              <Money key="m" amount={t.price} />,
              `${t.paymentMethod ?? '—'} · ${t.paymentStatus ?? '—'}`,
              <DateTime key="c" value={t.completedAt} />,
            ])}
          />
        </TabsContent>

        <TabsContent value="disputes">
          <SimpleTable
            head={[
              vi.disputes.columns.type,
              vi.common.status,
              vi.disputes.raisedBy,
              vi.common.createdAt,
            ]}
            rows={(data.disputes ?? []).map((d) => [
              <Link key="l" to={`/disputes/${d.id}`} className="text-primary hover:underline">
                {d.type ? vi.disputes.types[d.type] : '—'}
              </Link>,
              <DisputeStatusBadge key="s" status={d.status} />,
              d.raisedBy === p.id ? name : <IdText key="r" id={d.raisedBy} />,
              <DateTime key="c" value={d.createdAt} />,
            ])}
          />
        </TabsContent>

        <TabsContent value="verifications" className="flex flex-col gap-3">
          {(data.areaVerifications ?? []).length === 0 && <EmptyState />}
          {(data.areaVerifications ?? []).map((v) => (
            <Card key={v.id}>
              <CardHeader className="flex-row items-center justify-between gap-2">
                <CardTitle className="text-sm">
                  {v.kind} · {v.result}
                </CardTitle>
                <DateTime value={v.createdAt} className="text-xs text-muted-foreground" />
              </CardHeader>
              <CardContent className="flex flex-col gap-3">
                <Fields
                  items={[
                    ['Ô lưới', v.gridCell],
                    [
                      vi.users.accuracy,
                      v.accuracyM != null ? `${formatNumber(v.accuracyM)} m` : '—',
                    ],
                    [
                      vi.users.distance,
                      v.distanceM != null ? `${formatNumber(v.distanceM)} m` : '—',
                    ],
                    [vi.users.mock, v.mockFlag || v.mockSuspected ? vi.common.yes : vi.common.no],
                    ['Mã lý do', v.reasonCodes?.join(', ') || '—'],
                    [
                      'Toạ độ',
                      v.latitude != null && v.longitude != null ? (
                        <a
                          key="m"
                          className="inline-flex items-center gap-1 text-primary hover:underline"
                          href={`https://www.openstreetmap.org/?mlat=${v.latitude}&mlon=${v.longitude}#map=17/${v.latitude}/${v.longitude}`}
                          target="_blank"
                          rel="noreferrer noopener"
                        >
                          <MapPin className="h-3.5 w-3.5" aria-hidden />
                          {v.latitude.toFixed(5)}, {v.longitude.toFixed(5)} — {vi.users.openMap}
                        </a>
                      ) : (
                        vi.users.locationPurged
                      ),
                    ],
                  ]}
                />
                {!!v.signals?.length && (
                  <div>
                    <p className="mb-1 text-xs text-muted-foreground">{vi.users.signals}</p>
                    <ul className="flex flex-wrap gap-1">
                      {v.signals.map((s, i) => (
                        <li key={i}>
                          <Badge
                            tone={s.severity === 'HIGH' ? 'danger' : 'neutral'}
                            title={s.rawValue}
                          >
                            {s.code} · {s.severity}
                          </Badge>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
              </CardContent>
            </Card>
          ))}
        </TabsContent>
      </Tabs>

      {dialog && p.id && (
        <SanctionDialog
          open
          onOpenChange={(o) => !o && setDialog(null)}
          type={dialog}
          userId={p.id}
          userName={name}
        />
      )}
    </div>
  );
}
