import { describe, expect, it } from 'vitest';
import type { AdminRole } from '@/api/types';
import { NAV_ITEMS } from '@/app/nav';
import { decodeAdminClaims } from '@/auth/jwt';
import { canAccess, permissionsOf, PERMISSION_MATRIX, type Permission } from '@/auth/permissions';
import { fakeJwt } from '../utils';

// The matrix of admin-api.md "Permission matrix (tab:perm-admin)", copied as data.
const CONTRACT: Record<Permission, AdminRole[]> = {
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

const SCREENS_BY_ROLE: Record<AdminRole, string[]> = {
  MODERATOR: ['/', '/reports', '/users', '/sanctions', '/appeals', '/disputes'],
  FINANCE: ['/', '/disputes', '/finance'],
  SUPPORT: ['/'],
  SUPER_ADMIN: [
    '/',
    '/reports',
    '/users',
    '/sanctions',
    '/appeals',
    '/disputes',
    '/finance',
    '/audit',
    '/staff',
  ],
};

describe('permission matrix', () => {
  it('matches the contract table exactly', () => {
    expect(PERMISSION_MATRIX).toEqual(CONTRACT);
  });

  it.each(Object.entries(SCREENS_BY_ROLE))('%s sees exactly its screens', (role, screens) => {
    const granted = permissionsOf([role as AdminRole]);
    const visible = NAV_ITEMS.filter((n) => canAccess(granted, n.anyOf)).map((n) => n.to);
    expect(visible).toEqual(screens);
  });

  it('gives the union of several roles', () => {
    const granted = permissionsOf(['FINANCE', 'MODERATOR']);
    expect(granted.has('FINANCE_OPERATE')).toBe(true);
    expect(granted.has('REPORTS_MANAGE')).toBe(true);
    expect(granted.has('STAFF_MANAGE')).toBe(false);
  });

  it('gives nothing without roles', () => {
    expect(permissionsOf([]).size).toBe(0);
  });
});

describe('decodeAdminClaims', () => {
  it('reads sub, adminRoles, client and mfa', () => {
    const claims = decodeAdminClaims(fakeJwt(['FINANCE', 'MODERATOR'], { sub: 'abc' }));
    expect(claims).toMatchObject({
      sub: 'abc',
      adminRoles: ['FINANCE', 'MODERATOR'],
      client: 'ADMIN_WEB',
      mfa: true,
    });
  });

  it('drops unknown roles', () => {
    const token = fakeJwt(['SUPPORT']).replace(/\.([^.]+)\./, (_m, p: string) => {
      const json = JSON.parse(atob(p.replace(/-/g, '+').replace(/_/g, '/')));
      json.adminRoles = ['SUPPORT', 'HACKER'];
      return `.${btoa(JSON.stringify(json)).replace(/=+$/, '')}.`;
    });
    expect(decodeAdminClaims(token)?.adminRoles).toEqual(['SUPPORT']);
  });

  it('returns null for garbage', () => {
    expect(decodeAdminClaims('not-a-jwt')).toBeNull();
    expect(decodeAdminClaims('a.b.c')).toBeNull();
  });
});
