import type { AdminDisputeView, DisputeAction, DisputeType } from '@/api/types';

export const ALL_DISPUTE_ACTIONS: DisputeAction[] = [
  'REFUND',
  'RELEASE',
  'RESTORE_SCORE',
  'HIDE_REVIEW',
  'APPLY_PENALTY',
];

const MONEY_TYPES: DisputeType[] = ['TRANSACTION', 'PAYMENT', 'NO_SHOW'];

export function isMoneyAction(a: DisputeAction): boolean {
  return a === 'REFUND' || a === 'RELEASE';
}

/** R19: which actions fit the dispute type. */
export function actionsForType(type: DisputeType | undefined): DisputeAction[] {
  return ALL_DISPUTE_ACTIONS.filter((a) => {
    if (isMoneyAction(a)) return !!type && MONEY_TYPES.includes(type);
    if (a === 'HIDE_REVIEW') return type === 'REVIEW';
    return true;
  });
}

export type ActionProblem = 'exclusive' | 'moneyOnly' | 'reviewOnly';

/** Client mirror of INVALID_DISPUTE_ACTION: REFUND ⟂ RELEASE, actions must fit the type. */
export function validateActions(
  type: DisputeType | undefined,
  actions: DisputeAction[],
): ActionProblem[] {
  const problems: ActionProblem[] = [];
  if (actions.includes('REFUND') && actions.includes('RELEASE')) problems.push('exclusive');
  if (actions.some(isMoneyAction) && !(type && MONEY_TYPES.includes(type)))
    problems.push('moneyOnly');
  if (actions.includes('HIDE_REVIEW') && type !== 'REVIEW') problems.push('reviewOnly');
  return problems;
}

export function isParty(
  d: Pick<AdminDisputeView, 'raisedBy' | 'againstUserId'>,
  viewerId: string | null,
): boolean {
  return !!viewerId && (d.raisedBy === viewerId || d.againstUserId === viewerId);
}

/** D7 two-person rule: Finance approves a proposal made by someone else, never as a party. */
export function approvalBlock(
  d: AdminDisputeView,
  viewerId: string | null,
): 'none' | 'selfProposed' | 'party' {
  if (d.proposal?.proposedBy && d.proposal.proposedBy === viewerId) return 'selfProposed';
  if (isParty(d, viewerId)) return 'party';
  return 'none';
}

/** Money still held by the platform (pinned first in the queue, R30). */
export function hasHeldMoney(d: AdminDisputeView): boolean {
  return d.payment?.status === 'SUCCEEDED_HELD' || d.transaction?.onHold === true;
}

export function isClosed(d: Pick<AdminDisputeView, 'status'>): boolean {
  return (
    d.status === 'RESOLVED_UPHELD' || d.status === 'RESOLVED_REJECTED' || d.status === 'WITHDRAWN'
  );
}
