import type { AdminRole } from '@/api/types';

export interface AdminClaims {
  sub: string;
  adminRoles: AdminRole[];
  client?: string;
  mfa?: boolean;
  sid?: string;
  /** Seconds since epoch. */
  exp?: number;
}

const KNOWN_ROLES: readonly AdminRole[] = ['MODERATOR', 'FINANCE', 'SUPPORT', 'SUPER_ADMIN'];

function base64UrlDecode(segment: string): string {
  const base64 = segment.replace(/-/g, '+').replace(/_/g, '/');
  const padded = base64 + '='.repeat((4 - (base64.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = Uint8Array.from(binary, (c) => c.charCodeAt(0));
  return new TextDecoder().decode(bytes);
}

/** Reads the payload of the admin access token. No signature check: the server is the guard. */
export function decodeAdminClaims(token: string): AdminClaims | null {
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  try {
    const payload: unknown = JSON.parse(base64UrlDecode(parts[1]));
    if (!payload || typeof payload !== 'object') return null;
    const p = payload as Record<string, unknown>;
    if (typeof p.sub !== 'string') return null;
    const roles = Array.isArray(p.adminRoles)
      ? p.adminRoles.filter((r): r is AdminRole => KNOWN_ROLES.includes(r as AdminRole))
      : [];
    return {
      sub: p.sub,
      adminRoles: roles,
      client: typeof p.client === 'string' ? p.client : undefined,
      mfa: typeof p.mfa === 'boolean' ? p.mfa : undefined,
      sid: typeof p.sid === 'string' ? p.sid : undefined,
      exp: typeof p.exp === 'number' ? p.exp : undefined,
    };
  } catch {
    return null;
  }
}
