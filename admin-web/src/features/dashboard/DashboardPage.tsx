import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import {
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { api } from '@/api/client';
import { hasCode } from '@/api/errors';
import type { Granularity, StatisticsReport } from '@/api/types';
import { Field } from '@/components/Field';
import { PageHeader, ProblemAlert } from '@/components/States';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Skeleton } from '@/components/ui/skeleton';
import { vi } from '@/i18n/vi';
import { bucketLabel, formatDate, formatNumber, formatPercent, formatVnd } from '@/lib/format';
import { useUrlFilters } from '@/lib/hooks';
import { cn } from '@/lib/utils';
import {
  computeKpis,
  isGranularity,
  presetRange,
  stackedRows,
  validateRange,
  type MapField,
  type Preset,
} from './stats';

const COLORS = ['var(--c1)', 'var(--c2)', 'var(--c3)', 'var(--c4)', 'var(--c5)'];
const chartVars = {
  '--c1': 'hsl(var(--chart-1))',
  '--c2': 'hsl(var(--chart-2))',
  '--c3': 'hsl(var(--chart-3))',
  '--c4': 'hsl(var(--chart-4))',
  '--c5': 'hsl(var(--chart-5))',
} as React.CSSProperties;

const PRESETS: Exclude<Preset, 'custom'>[] = ['last7', 'last30', 'thisMonth'];
const GRANULARITIES: Granularity[] = ['DAY', 'WEEK', 'MONTH'];

function Kpi({ label, value, hint }: { label: string; value: string; hint?: string }) {
  return (
    <Card>
      <CardContent className="p-4">
        <p className="text-xs text-muted-foreground">{label}</p>
        <p className="tabular mt-1 text-2xl font-semibold">{value}</p>
        {hint && <p className="mt-0.5 text-xs text-muted-foreground">{hint}</p>}
      </CardContent>
    </Card>
  );
}

function ChartCard({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-sm">{title}</CardTitle>
      </CardHeader>
      <CardContent className="h-64" style={chartVars}>
        {children}
      </CardContent>
    </Card>
  );
}

const axisProps = { stroke: 'hsl(var(--muted-foreground))', fontSize: 11, tickLine: false };
const tooltipStyle = {
  contentStyle: {
    background: 'hsl(var(--popover))',
    border: '1px solid hsl(var(--border))',
    borderRadius: 8,
    color: 'hsl(var(--popover-foreground))',
    fontSize: 12,
  },
};

function StackedChart({
  report,
  field,
  labels,
  money,
}: {
  report: StatisticsReport;
  field: MapField;
  labels: Record<string, string>;
  money?: boolean;
}) {
  const g = report.granularity ?? 'DAY';
  const { keys, rows } = stackedRows(report.buckets ?? [], field);
  if (!keys.length) {
    return (
      <p className="flex h-full items-center justify-center text-sm text-muted-foreground">
        {vi.common.empty}
      </p>
    );
  }
  return (
    <ResponsiveContainer width="100%" height="100%">
      <BarChart data={rows} margin={{ left: 0, right: 8, top: 4 }}>
        <CartesianGrid strokeDasharray="3 3" stroke="hsl(var(--border))" vertical={false} />
        <XAxis dataKey="start" tickFormatter={(v: string) => bucketLabel(v, g)} {...axisProps} />
        <YAxis
          {...axisProps}
          width={money ? 72 : 40}
          tickFormatter={(v: number) => (money ? `${formatNumber(v / 1000)}k` : formatNumber(v))}
        />
        <Tooltip
          {...tooltipStyle}
          labelFormatter={(v) => formatDate(String(v))}
          formatter={(v, name) => [
            money ? formatVnd(Number(v)) : formatNumber(Number(v)),
            labels[String(name)] ?? name,
          ]}
        />
        <Legend
          formatter={(name: string) => labels[name] ?? name}
          wrapperStyle={{ fontSize: 12 }}
        />
        {keys.map((k, i) => (
          <Bar key={k} dataKey={k} stackId="a" fill={COLORS[i % COLORS.length]} />
        ))}
      </BarChart>
    </ResponsiveContainer>
  );
}

export function DashboardPage() {
  const [filters, setFilters] = useUrlFilters(['from', 'to', 'g', 'preset'] as const);
  const defaultRange = presetRange('last30');
  const from = filters.from || defaultRange.from;
  const to = filters.to || defaultRange.to;
  const granularity: Granularity = isGranularity(filters.g) ? filters.g : 'DAY';
  const preset = (filters.preset || (filters.from ? 'custom' : 'last30')) as Preset;

  const [draftFrom, setDraftFrom] = useState(from);
  const [draftTo, setDraftTo] = useState(to);
  const [showCustom, setShowCustom] = useState(preset === 'custom');
  const draftError = validateRange(draftFrom, draftTo);
  const rangeError = validateRange(from, to);

  const query = useQuery({
    queryKey: ['statistics', from, to, granularity],
    queryFn: ({ signal }) =>
      api.get<StatisticsReport>('/admin/statistics', { from, to, granularity }, signal),
    enabled: !rangeError,
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });

  const buckets = query.data?.buckets ?? [];
  const kpis = computeKpis(buckets);
  const g = query.data?.granularity ?? granularity;

  const rangeMessage =
    draftError === 'tooLong'
      ? vi.dashboard.rangeTooLong
      : draftError === 'inverted'
        ? vi.dashboard.rangeInverted
        : undefined;

  return (
    <div className="flex flex-col gap-4">
      <PageHeader
        title={vi.dashboard.title}
        description={`${formatDate(from)} – ${formatDate(to)}`}
      />

      <div className="flex flex-col gap-3 rounded-lg border bg-card p-3 lg:flex-row lg:items-end">
        <div className="flex flex-wrap gap-1" role="group" aria-label="Khoảng thời gian">
          {PRESETS.map((p) => (
            <Button
              key={p}
              size="sm"
              variant={preset === p ? 'default' : 'outline'}
              aria-pressed={preset === p}
              onClick={() => {
                const r = presetRange(p);
                setShowCustom(false);
                setDraftFrom(r.from);
                setDraftTo(r.to);
                setFilters({ from: r.from, to: r.to, preset: p });
              }}
            >
              {vi.dashboard.presets[p]}
            </Button>
          ))}
          <Button
            size="sm"
            variant={preset === 'custom' ? 'default' : 'outline'}
            aria-pressed={preset === 'custom'}
            onClick={() => setShowCustom(true)}
          >
            {vi.dashboard.presets.custom}
          </Button>
        </div>

        {showCustom && (
          <form
            className="flex flex-wrap items-end gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              if (draftError) return;
              setFilters({ from: draftFrom, to: draftTo, preset: 'custom' });
            }}
          >
            <Field label={vi.common.from} error={rangeMessage}>
              <Input
                type="date"
                value={draftFrom}
                onChange={(e) => setDraftFrom(e.target.value)}
                className="w-40"
              />
            </Field>
            <Field label={vi.common.to}>
              <Input
                type="date"
                value={draftTo}
                onChange={(e) => setDraftTo(e.target.value)}
                className="w-40"
              />
            </Field>
            <Button type="submit" size="sm" disabled={!!draftError}>
              {vi.dashboard.apply}
            </Button>
          </form>
        )}

        <div className="flex gap-1 lg:ml-auto" role="group" aria-label="Đơn vị thời gian">
          {GRANULARITIES.map((x) => (
            <Button
              key={x}
              size="sm"
              variant={granularity === x ? 'secondary' : 'ghost'}
              aria-pressed={granularity === x}
              onClick={() => setFilters({ g: x === 'DAY' ? '' : x })}
            >
              {vi.dashboard.granularity[x]}
            </Button>
          ))}
        </div>
      </div>

      {rangeError === 'tooLong' && (
        <ProblemAlert error={true} message={vi.dashboard.rangeTooLong} />
      )}
      {query.error && (
        <ProblemAlert
          error={query.error}
          onRetry={
            hasCode(query.error, 'INVALID_STATISTICS_RANGE')
              ? undefined
              : () => void query.refetch()
          }
        />
      )}

      {query.isLoading ? (
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-6">
          {Array.from({ length: 6 }, (_, i) => (
            <Skeleton key={i} className="h-24" />
          ))}
        </div>
      ) : (
        query.data && (
          <div className={cn('flex flex-col gap-4', query.isFetching && 'opacity-70')}>
            <div className="grid grid-cols-2 gap-3 lg:grid-cols-3 xl:grid-cols-6">
              <Kpi
                label={vi.dashboard.kpi.activeUsers}
                value={formatNumber(kpis.activeUsersLast)}
                hint={
                  kpis.lastBucketStart
                    ? vi.dashboard.kpi.activeUsersHint(bucketLabel(kpis.lastBucketStart, g))
                    : undefined
                }
              />
              <Kpi label={vi.dashboard.kpi.newUsers} value={formatNumber(kpis.newUsers)} />
              <Kpi label={vi.dashboard.kpi.newListings} value={formatNumber(kpis.newListings)} />
              <Kpi label={vi.dashboard.kpi.gmv} value={formatVnd(kpis.gmv)} />
              <Kpi
                label={vi.dashboard.kpi.verificationRate}
                value={formatPercent(kpis.verificationRate)}
              />
              <Kpi label={vi.dashboard.kpi.reports} value={formatNumber(kpis.reports)} />
            </div>

            <div className="grid gap-4 xl:grid-cols-2">
              <ChartCard title={vi.dashboard.charts.activeUsers}>
                <ResponsiveContainer width="100%" height="100%">
                  <LineChart data={buckets} margin={{ left: 0, right: 8, top: 4 }}>
                    <CartesianGrid
                      strokeDasharray="3 3"
                      stroke="hsl(var(--border))"
                      vertical={false}
                    />
                    <XAxis
                      dataKey="start"
                      tickFormatter={(v: string) => bucketLabel(v, g)}
                      {...axisProps}
                    />
                    <YAxis {...axisProps} width={40} allowDecimals={false} />
                    <Tooltip
                      {...tooltipStyle}
                      labelFormatter={(v) => formatDate(String(v))}
                      formatter={(v) => [formatNumber(Number(v)), vi.dashboard.series.activeUsers]}
                    />
                    <Line
                      type="monotone"
                      dataKey="activeUsers"
                      stroke={COLORS[0]}
                      strokeWidth={2}
                      dot={false}
                    />
                  </LineChart>
                </ResponsiveContainer>
              </ChartCard>
              <ChartCard title={vi.dashboard.charts.newUsersListings}>
                <ResponsiveContainer width="100%" height="100%">
                  <BarChart data={buckets} margin={{ left: 0, right: 8, top: 4 }}>
                    <CartesianGrid
                      strokeDasharray="3 3"
                      stroke="hsl(var(--border))"
                      vertical={false}
                    />
                    <XAxis
                      dataKey="start"
                      tickFormatter={(v: string) => bucketLabel(v, g)}
                      {...axisProps}
                    />
                    <YAxis {...axisProps} width={40} allowDecimals={false} />
                    <Tooltip
                      {...tooltipStyle}
                      labelFormatter={(v) => formatDate(String(v))}
                      formatter={(v, name) => [
                        formatNumber(Number(v)),
                        vi.dashboard.series[name as 'newUsers' | 'newListings'] ?? name,
                      ]}
                    />
                    <Legend
                      formatter={(name: string) =>
                        vi.dashboard.series[name as 'newUsers' | 'newListings'] ?? name
                      }
                      wrapperStyle={{ fontSize: 12 }}
                    />
                    <Bar dataKey="newUsers" fill={COLORS[0]} />
                    <Bar dataKey="newListings" fill={COLORS[1]} />
                  </BarChart>
                </ResponsiveContainer>
              </ChartCard>
              <ChartCard title={vi.dashboard.charts.transactions}>
                <StackedChart
                  report={query.data}
                  field="transactionsByStatus"
                  labels={vi.dashboard.txStatus}
                />
              </ChartCard>
              <ChartCard title={vi.dashboard.charts.gmv}>
                <StackedChart
                  report={query.data}
                  field="gmvByPaymentMethod"
                  labels={vi.dashboard.payMethod}
                  money
                />
              </ChartCard>
              <ChartCard title={vi.dashboard.charts.verifications}>
                <StackedChart
                  report={query.data}
                  field="areaVerificationsByResult"
                  labels={vi.dashboard.verificationResult}
                />
              </ChartCard>
            </div>
          </div>
        )
      )}
    </div>
  );
}
