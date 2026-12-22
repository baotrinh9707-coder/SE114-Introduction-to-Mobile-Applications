import type { Granularity, StatisticsBucket } from '@/api/types';
import { addDaysIso, daysInclusive, vnToday } from '@/lib/format';

export const MAX_RANGE_DAYS = 366;

export type Preset = 'last7' | 'last30' | 'thisMonth' | 'custom';

export function presetRange(
  preset: Exclude<Preset, 'custom'>,
  today = vnToday(),
): { from: string; to: string } {
  if (preset === 'last7') return { from: addDaysIso(today, -6), to: today };
  if (preset === 'thisMonth') return { from: `${today.slice(0, 8)}01`, to: today };
  return { from: addDaysIso(today, -29), to: today };
}

export type RangeError = 'inverted' | 'tooLong' | 'invalid' | null;

export function validateRange(from: string, to: string): RangeError {
  const iso = /^\d{4}-\d{2}-\d{2}$/;
  if (!iso.test(from) || !iso.test(to)) return 'invalid';
  if (from > to) return 'inverted';
  if (daysInclusive(from, to) > MAX_RANGE_DAYS) return 'tooLong';
  return null;
}

export function isGranularity(v: string): v is Granularity {
  return v === 'DAY' || v === 'WEEK' || v === 'MONTH';
}

/** All keys that appear in any bucket's map, in first-seen order. A missing key is 0. */
export function mapKeys(buckets: StatisticsBucket[], field: MapField): string[] {
  const keys: string[] = [];
  for (const b of buckets)
    for (const k of Object.keys(b[field] ?? {})) if (!keys.includes(k)) keys.push(k);
  return keys;
}

export type MapField = 'transactionsByStatus' | 'gmvByPaymentMethod' | 'areaVerificationsByResult';

/** Rows for a stacked chart: one row per bucket with every key filled (0 when missing). */
export function stackedRows(buckets: StatisticsBucket[], field: MapField) {
  const keys = mapKeys(buckets, field);
  return {
    keys,
    rows: buckets.map((b) => {
      const row: Record<string, number | string> = { start: b.start ?? '' };
      for (const k of keys) row[k] = b[field]?.[k] ?? 0;
      return row;
    }),
  };
}

function sum(
  buckets: StatisticsBucket[],
  pick: (b: StatisticsBucket) => number | undefined,
): number {
  return buckets.reduce((acc, b) => acc + (pick(b) ?? 0), 0);
}

function sumMap(m: Record<string, number> | undefined): number {
  return Object.values(m ?? {}).reduce((a, v) => a + (v ?? 0), 0);
}

export interface Kpis {
  activeUsersLast: number;
  lastBucketStart: string | null;
  newUsers: number;
  newListings: number;
  gmv: number;
  verificationRate: number | null;
  reports: number;
}

export function computeKpis(buckets: StatisticsBucket[]): Kpis {
  const last = buckets.at(-1);
  const verifications = sum(buckets, (b) => sumMap(b.areaVerificationsByResult));
  const accepted = sum(buckets, (b) => b.areaVerificationsByResult?.ACCEPTED ?? 0);
  let verificationRate: number | null = null;
  if (verifications > 0) verificationRate = accepted / verifications;
  else {
    const rates = buckets
      .map((b) => b.verificationSuccessRate)
      .filter((r): r is number => r != null);
    if (rates.length) verificationRate = rates.reduce((a, r) => a + r, 0) / rates.length;
  }
  return {
    activeUsersLast: last?.activeUsers ?? 0,
    lastBucketStart: last?.start ?? null,
    newUsers: sum(buckets, (b) => b.newUsers),
    newListings: sum(buckets, (b) => b.newListings),
    gmv: sum(buckets, (b) => sumMap(b.gmvByPaymentMethod)),
    verificationRate,
    reports: sum(buckets, (b) => b.reports),
  };
}
