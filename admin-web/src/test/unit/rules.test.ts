import { describe, expect, it } from 'vitest';
import type { AdminDisputeView, QueueItem, StatisticsBucket } from '@/api/types';
import { computeKpis, presetRange, stackedRows, validateRange } from '@/features/dashboard/stats';
import { actionsForType, approvalBlock, validateActions } from '@/features/disputes/disputeRules';
import { allowedReportActions, sameTarget } from '@/features/reports/reportRules';
import { canLift, sanctionAvailability } from '@/features/sanctions/sanctionRules';

describe('W06 action availability per status', () => {
  it.each([
    ['ACTIVE', { warn: true, suspend: true, ban: true }],
    ['PENDING_DELETION', { warn: true, suspend: true, ban: true }],
    ['SUSPENDED', { warn: true, suspend: false, ban: false }],
    ['BANNED', { warn: false, suspend: false, ban: false }],
    ['DELETED', { warn: false, suspend: false, ban: false }],
  ])('%s', (status, expected) => {
    expect(sanctionAvailability({ id: 'u', role: 'USER', status }, 'me')).toMatchObject({
      ...expected,
      forbidden: false,
    });
  });

  it('offers nothing for staff accounts or oneself (BR-15)', () => {
    expect(sanctionAvailability({ id: 'u', role: 'ADMIN', status: 'ACTIVE' }, 'me').forbidden).toBe(
      true,
    );
    expect(sanctionAvailability({ id: 'me', role: 'USER', status: 'ACTIVE' }, 'me').forbidden).toBe(
      true,
    );
  });

  it('lifts only active sanctions', () => {
    expect(canLift({ status: 'ACTIVE' })).toBe(true);
    expect(canLift({ status: 'LIFTED' })).toBe(false);
    expect(canLift({ status: 'EXPIRED' })).toBe(false);
  });
});

describe('W03 report rules (R5)', () => {
  it('limits REMOVE_LISTING to listings and HIDE_REVIEW to reviews', () => {
    expect(allowedReportActions('LISTING')).toEqual([
      'NONE',
      'REMOVE_LISTING',
      'WARN',
      'SUSPEND',
      'BAN',
    ]);
    expect(allowedReportActions('REVIEW')).toEqual([
      'NONE',
      'HIDE_REVIEW',
      'WARN',
      'SUSPEND',
      'BAN',
    ]);
    expect(allowedReportActions('USER')).toEqual(['NONE', 'WARN', 'SUSPEND', 'BAN']);
  });

  it('bulk decisions need several reports of one target', () => {
    const a: QueueItem = { id: '1', targetType: 'LISTING', targetId: 'L1' };
    const b: QueueItem = { id: '2', targetType: 'LISTING', targetId: 'L1' };
    const c: QueueItem = { id: '3', targetType: 'LISTING', targetId: 'L2' };
    expect(sameTarget([a, b])).toBe(true);
    expect(sameTarget([a, c])).toBe(false);
    expect(sameTarget([a])).toBe(false);
  });
});

describe('W07 dispute rules (R19, D7)', () => {
  it('fits actions to the type', () => {
    expect(actionsForType('REVIEW')).toEqual(['RESTORE_SCORE', 'HIDE_REVIEW', 'APPLY_PENALTY']);
    expect(actionsForType('PAYMENT')).toEqual([
      'REFUND',
      'RELEASE',
      'RESTORE_SCORE',
      'APPLY_PENALTY',
    ]);
  });

  it('refuses REFUND with RELEASE and misplaced actions', () => {
    expect(validateActions('PAYMENT', ['REFUND', 'RELEASE'])).toEqual(['exclusive']);
    expect(validateActions('REVIEW', ['REFUND'])).toEqual(['moneyOnly']);
    expect(validateActions('TRANSACTION', ['HIDE_REVIEW'])).toEqual(['reviewOnly']);
    expect(validateActions('NO_SHOW', ['REFUND', 'RESTORE_SCORE'])).toEqual([]);
  });

  it('blocks approval by the proposer or a party', () => {
    const d: AdminDisputeView = {
      raisedBy: 'buyer',
      againstUserId: 'seller',
      proposal: { proposedBy: 'mod' },
    };
    expect(approvalBlock(d, 'mod')).toBe('selfProposed');
    expect(approvalBlock(d, 'buyer')).toBe('party');
    expect(approvalBlock(d, 'finance')).toBe('none');
  });
});

describe('W02 statistics', () => {
  const buckets: StatisticsBucket[] = [
    {
      start: '2026-11-01',
      activeUsers: 10,
      newUsers: 2,
      newListings: 5,
      transactionsByStatus: { OFFERED: 3 },
      gmvByPaymentMethod: { CASH: 100000 },
      areaVerificationsByResult: { ACCEPTED: 3, REJECTED: 1 },
      reports: 1,
    },
    {
      start: '2026-11-02',
      activeUsers: 12,
      newUsers: 1,
      transactionsByStatus: { COMPLETED: 2 },
      gmvByPaymentMethod: { SAFE_PAYMENT: 510000 },
    },
  ];

  it('fills keys missing from a map with 0', () => {
    const { keys, rows } = stackedRows(buckets, 'transactionsByStatus');
    expect(keys).toEqual(['OFFERED', 'COMPLETED']);
    expect(rows).toEqual([
      { start: '2026-11-01', OFFERED: 3, COMPLETED: 0 },
      { start: '2026-11-02', OFFERED: 0, COMPLETED: 2 },
    ]);
  });

  it('computes the KPIs', () => {
    expect(computeKpis(buckets)).toEqual({
      activeUsersLast: 12,
      lastBucketStart: '2026-11-02',
      newUsers: 3,
      newListings: 5,
      gmv: 610000,
      verificationRate: 0.75,
      reports: 1,
    });
    expect(computeKpis([])).toMatchObject({ activeUsersLast: 0, gmv: 0, verificationRate: null });
  });

  it('validates the range (≤ 366 days, from ≤ to)', () => {
    expect(validateRange('2026-01-01', '2026-12-31')).toBeNull();
    expect(validateRange('2025-01-01', '2026-02-04')).toBe('tooLong');
    expect(validateRange('2026-02-01', '2026-01-01')).toBe('inverted');
  });

  it('builds presets in Vietnam days', () => {
    expect(presetRange('last7', '2026-12-10')).toEqual({ from: '2026-12-04', to: '2026-12-10' });
    expect(presetRange('thisMonth', '2026-12-10')).toEqual({
      from: '2026-12-01',
      to: '2026-12-10',
    });
    expect(presetRange('last30', '2026-12-10')).toEqual({ from: '2026-11-11', to: '2026-12-10' });
  });
});
