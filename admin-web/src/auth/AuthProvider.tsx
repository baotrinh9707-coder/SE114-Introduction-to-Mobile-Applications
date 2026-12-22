import { useQueryClient } from '@tanstack/react-query';
import { createContext, useContext, useEffect, useMemo, useRef, useSyncExternalStore } from 'react';
import type { AdminRole } from '@/api/types';
import { canAccess, permissionsOf, type Permission } from './permissions';
import { session as defaultSession, type EndReason, type SessionManager } from './session';

export interface AuthValue {
  status: 'restoring' | 'anonymous' | 'authenticated';
  userId: string | null;
  email: string | null;
  roles: AdminRole[];
  permissions: Set<Permission>;
  can: (...anyOf: Permission[]) => boolean;
  endReason: EndReason | null;
  sessionEndsAt: number | null;
  logout: () => Promise<void>;
  session: SessionManager;
}

const AuthContext = createContext<AuthValue | null>(null);

const ACTIVITY_EVENTS = [
  'pointerdown',
  'keydown',
  'wheel',
  'touchstart',
  'mousemove',
  'focus',
] as const;
const TICK_MS = 10_000;

export function AuthProvider({
  children,
  session = defaultSession,
}: {
  children: React.ReactNode;
  session?: SessionManager;
}) {
  const state = useSyncExternalStore(session.subscribe, session.getState);
  const queryClient = useQueryClient();
  const restoring = useRef(false);

  // Bring the session back after a reload (refresh token in sessionStorage).
  useEffect(() => {
    if (state.status === 'restoring' && !restoring.current) {
      restoring.current = true;
      void session.restore().finally(() => {
        restoring.current = false;
      });
    }
  }, [state.status, session]);

  // Track mouse and keyboard activity; refresh only after activity (FR-AD-01 idle rule).
  useEffect(() => {
    if (state.status !== 'authenticated') return;
    let last = 0;
    const onActivity = () => {
      const now = Date.now();
      if (now - last < 1000) return; // throttle mousemove
      last = now;
      session.markActivity();
    };
    const onVisible = () => {
      if (document.visibilityState === 'visible') onActivity();
    };
    ACTIVITY_EVENTS.forEach((e) => window.addEventListener(e, onActivity, { passive: true }));
    document.addEventListener('visibilitychange', onVisible);
    const tick = setInterval(() => {
      session.ensureFresh().catch(() => undefined);
    }, TICK_MS);
    return () => {
      ACTIVITY_EVENTS.forEach((e) => window.removeEventListener(e, onActivity));
      document.removeEventListener('visibilitychange', onVisible);
      clearInterval(tick);
    };
  }, [state.status, session]);

  // Nothing of the previous session stays in the cache.
  useEffect(() => {
    if (state.status === 'anonymous') queryClient.clear();
  }, [state.status, queryClient]);

  const value = useMemo<AuthValue>(() => {
    const roles = state.claims?.adminRoles ?? [];
    const permissions = permissionsOf(roles);
    return {
      status: state.status,
      userId: state.claims?.sub ?? null,
      email: state.email,
      roles,
      permissions,
      can: (...anyOf) => canAccess(permissions, anyOf),
      endReason: state.endReason,
      sessionEndsAt: state.sessionEndsAt,
      logout: () => session.logout(),
      session,
    };
  }, [state, session]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth outside AuthProvider');
  return ctx;
}
