import type { QueueItem, ReportAction, ReportTargetType } from '@/api/types';

/** R5: REMOVE_LISTING only on listings, HIDE_REVIEW only on reviews. */
export function allowedReportActions(targetType: ReportTargetType | undefined): ReportAction[] {
  const actions: ReportAction[] = ['NONE'];
  if (targetType === 'LISTING') actions.push('REMOVE_LISTING');
  if (targetType === 'REVIEW') actions.push('HIDE_REVIEW');
  actions.push('WARN', 'SUSPEND', 'BAN');
  return actions;
}

/** UC-AD-02 A1: one decision for several reports of the same target. */
export function sameTarget(items: QueueItem[]): boolean {
  if (items.length < 2) return false;
  const [first] = items;
  return items.every((i) => i.targetType === first.targetType && i.targetId === first.targetId);
}

export function isDecided(item: Pick<QueueItem, 'status'>): boolean {
  return item.status === 'UPHELD' || item.status === 'DISMISSED';
}
