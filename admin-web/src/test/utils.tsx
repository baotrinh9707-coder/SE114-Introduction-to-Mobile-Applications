import { render } from '@testing-library/react';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import type { AdminRole, TokenResponse } from '@/api/types';
import { AppProviders, createQueryClient } from '@/app/providers';
import { routes } from '@/app/router';
import { session } from '@/auth/session';

function b64url(value: unknown): string {
  return btoa(JSON.stringify(value)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_');
}

export const ME = '00000000-0000-4000-8000-000000000001';

export function fakeJwt(
  roles: AdminRole[],
  opts: { sub?: string; expSeconds?: number } = {},
): string {
  const exp = Math.floor(Date.now() / 1000) + (opts.expSeconds ?? 900);
  return `${b64url({ alg: 'none' })}.${b64url({
    sub: opts.sub ?? ME,
    roles: ['ADMIN'],
    adminRoles: roles,
    client: 'ADMIN_WEB',
    mfa: true,
    sid: 'sid-1',
    exp,
  })}.sig`;
}

export function tokenResponse(
  roles: AdminRole[],
  opts: { accessInMs?: number; refreshToken?: string; sub?: string } = {},
): TokenResponse {
  const accessIn = opts.accessInMs ?? 15 * 60_000;
  return {
    tokenType: 'Bearer',
    accessToken: fakeJwt(roles, { sub: opts.sub, expSeconds: Math.floor(accessIn / 1000) }),
    accessTokenExpiresAt: new Date(Date.now() + accessIn).toISOString(),
    refreshToken: opts.refreshToken ?? 'refresh-1',
    refreshTokenExpiresAt: new Date(Date.now() + 8 * 3600_000).toISOString(),
  };
}

/** Signs in the shared session as the given roles. */
export function signIn(roles: AdminRole[], opts?: Parameters<typeof tokenResponse>[1]) {
  session.start(tokenResponse(roles, opts), 'admin@example.com');
}

export function signOut() {
  session.end('logout');
}

export function renderApp(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  const queryClient = createQueryClient();
  const utils = render(
    <AppProviders queryClient={queryClient}>
      <RouterProvider router={router} />
    </AppProviders>,
  );
  return { ...utils, router, queryClient };
}

export function page<T>(items: T[], nextCursor?: string) {
  return { items, nextCursor: nextCursor ?? null, hasMore: !!nextCursor };
}
