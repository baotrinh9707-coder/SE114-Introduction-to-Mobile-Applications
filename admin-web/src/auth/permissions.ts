import type { AdminRole } from '@/api/types';

/** `tab:perm-admin` (admin-api.md "Permission matrix"). The server checks every call anyway. */
export type Permission =
  | 'STATISTICS_READ'
  | 'REPORTS_MANAGE'
  | 'USER_360_VIEW'
  | 'SANCTIONS_MANAGE'
  | 'DISPUTES_DECIDE'
  | 'DISPUTES_APPROVE_MONEY'
  | 'FINANCE_OPERATE'
  | 'AUDIT_READ'
  | 'STAFF_MANAGE';

export const ALL_ROLES: readonly AdminRole[] = ['MODERATOR', 'FINANCE', 'SUPPORT', 'SUPER_ADMIN'];

export const PERMISSION_MATRIX: Record<Permission, readonly AdminRole[]> = {
  STATISTICS_READ: ['MODERATOR', 'FINANCE', 'SUPPORT', 'SUPER_ADMIN'],
  REPORTS_MANAGE: ['MODERATOR', 'SUPER_ADMIN'],
  USER_360_VIEW: ['MODERATOR', 'SUPER_ADMIN'],
  SANCTIONS_MANAGE: ['MODERATOR', 'SUPER_ADMIN'],
  DISPUTES_DECIDE: ['MODERATOR', 'SUPER_ADMIN'],
  DISPUTES_APPROVE_MONEY: ['FINANCE', 'SUPER_ADMIN'],
  FINANCE_OPERATE: ['FINANCE', 'SUPER_ADMIN'],
  AUDIT_READ: ['SUPER_ADMIN'],
  STAFF_MANAGE: ['SUPER_ADMIN'],
};

/** Several roles give the union of their permissions. */
export function permissionsOf(roles: readonly AdminRole[]): Set<Permission> {
  const result = new Set<Permission>();
  for (const [permission, allowed] of Object.entries(PERMISSION_MATRIX) as [
    Permission,
    readonly AdminRole[],
  ][]) {
    if (roles.some((r) => allowed.includes(r))) result.add(permission);
  }
  return result;
}

/** A route is open when the user holds at least one of the listed permissions. */
export function canAccess(granted: Set<Permission>, anyOf: readonly Permission[]): boolean {
  return anyOf.length === 0 || anyOf.some((p) => granted.has(p));
}
