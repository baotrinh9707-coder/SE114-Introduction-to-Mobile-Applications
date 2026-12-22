import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { LoadingState } from '@/components/States';
import { ForbiddenPage } from '@/app/ErrorPages';
import { useAuth } from './AuthProvider';
import type { Permission } from './permissions';

export function RequireAuth() {
  const { status, endReason } = useAuth();
  const location = useLocation();
  if (status === 'restoring') {
    return (
      <div className="flex min-h-screen items-center justify-center">
        <LoadingState />
      </div>
    );
  }
  if (status !== 'authenticated') {
    const params = new URLSearchParams();
    if (endReason && endReason !== 'logout') params.set('reason', endReason);
    const next = location.pathname + location.search;
    if (next !== '/') params.set('next', next);
    const qs = params.toString();
    return <Navigate to={`/login${qs ? `?${qs}` : ''}`} replace />;
  }
  return <Outlet />;
}

/** A route the roles do not allow shows the 403 page, never the screen. */
export function RequirePermission({
  anyOf,
  children,
}: {
  anyOf: Permission[];
  children: React.ReactNode;
}) {
  const { can } = useAuth();
  if (!can(...anyOf)) return <ForbiddenPage />;
  return <>{children}</>;
}
