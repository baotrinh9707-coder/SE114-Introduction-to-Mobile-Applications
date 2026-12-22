import type { AccountStatus, SanctionView } from '@/api/types';

export interface SanctionTarget {
  id?: string;
  role?: string;
  status?: AccountStatus | string;
}

export interface SanctionAvailability {
  warn: boolean;
  suspend: boolean;
  ban: boolean;
  /** Why nothing is offered: a staff account or oneself (BR-15). */
  forbidden: boolean;
}

/**
 * W06 actions offered for an account. The server is the guard (ADMIN_TARGET_FORBIDDEN,
 * SANCTION_ALREADY_ACTIVE); the UI only hides what would certainly fail.
 */
export function sanctionAvailability(
  target: SanctionTarget,
  viewerId: string | null,
): SanctionAvailability {
  const none = { warn: false, suspend: false, ban: false };
  if (target.role === 'ADMIN' || (viewerId && target.id === viewerId))
    return { ...none, forbidden: true };
  switch (target.status) {
    case 'ACTIVE':
    case 'PENDING_DELETION':
      return { warn: true, suspend: true, ban: true, forbidden: false };
    case 'SUSPENDED':
      // An active suspension must be lifted before another suspension or a ban (R8).
      return { warn: true, suspend: false, ban: false, forbidden: false };
    default:
      return { ...none, forbidden: false };
  }
}

export function canLift(s: Pick<SanctionView, 'status'>): boolean {
  return s.status === 'ACTIVE';
}

export const SUSPENSION_DAYS = [1, 7, 30] as const;
