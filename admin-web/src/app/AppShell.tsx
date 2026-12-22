import * as DialogPrimitive from '@radix-ui/react-dialog';
import { LogOut, MapPin, Menu, Moon, PanelLeftClose, PanelLeftOpen, Sun } from 'lucide-react';
import { Suspense, useEffect, useState } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '@/auth/AuthProvider';
import { msUntilEnd, WARNING_MS } from '@/auth/sessionPolicy';
import { RoleChips } from '@/components/StatusBadge';
import { LoadingState } from '@/components/States';
import { Button } from '@/components/ui/button';
import { Dialog, DialogTitle, SheetContent } from '@/components/ui/dialog';
import { vi } from '@/i18n/vi';
import { env } from '@/lib/env';
import { formatMmSs } from '@/lib/hooks';
import { cn } from '@/lib/utils';
import { NAV_ITEMS } from './nav';
import { useTheme } from './theme';

function NavList({ collapsed, onNavigate }: { collapsed?: boolean; onNavigate?: () => void }) {
  const { can } = useAuth();
  return (
    <ul className="flex flex-col gap-1">
      {NAV_ITEMS.filter((item) => can(...item.anyOf)).map((item) => (
        <li key={item.to}>
          <NavLink
            to={item.to}
            end={item.to === '/'}
            onClick={onNavigate}
            title={collapsed ? item.label : undefined}
            className={({ isActive }) =>
              cn(
                'flex h-9 items-center gap-3 rounded-md px-3 text-sm font-medium transition-colors hover:bg-accent hover:text-accent-foreground',
                isActive ? 'bg-primary/10 text-primary' : 'text-muted-foreground',
                collapsed && 'justify-center px-0',
              )
            }
          >
            <item.icon className="h-4 w-4 shrink-0" aria-hidden />
            <span className={cn(collapsed && 'sr-only')}>{item.label}</span>
          </NavLink>
        </li>
      ))}
    </ul>
  );
}

function Brand({ collapsed }: { collapsed?: boolean }) {
  return (
    <div className={cn('flex h-14 items-center gap-2 px-3', collapsed && 'justify-center px-0')}>
      <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-primary text-primary-foreground">
        <MapPin className="h-4 w-4" aria-hidden />
      </span>
      {!collapsed && <span className="font-semibold">{vi.app.name}</span>}
    </div>
  );
}

/** Countdown 2 minutes before the idle timeout or the 8-hour end. */
function SessionBanner() {
  const { session, status } = useAuth();
  const [, setTick] = useState(0);
  useEffect(() => {
    if (status !== 'authenticated') return;
    const t = setInterval(() => setTick((n) => n + 1), 1000);
    return () => clearInterval(t);
  }, [status]);
  if (status !== 'authenticated') return null;
  const { ms, kind } = msUntilEnd(session.times());
  if (ms > WARNING_MS) return null;
  const time = formatMmSs(Math.ceil(ms / 1000));
  return (
    <div
      role="status"
      aria-live="polite"
      className="bg-warning px-4 py-2 text-center text-sm text-warning-foreground"
    >
      {kind === 'idle' ? vi.shell.idleEndsIn(time) : vi.shell.sessionEndsIn(time)}
    </div>
  );
}

export function AppShell() {
  const { email, roles, logout } = useAuth();
  const { theme, toggle } = useTheme();
  const [collapsed, setCollapsed] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);
  const location = useLocation();

  useEffect(() => setMobileOpen(false), [location.pathname]);

  return (
    <div className="flex min-h-screen flex-col">
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:absolute focus:left-2 focus:top-2 focus:z-50 focus:rounded focus:bg-background focus:p-2"
      >
        {vi.shell.skipToContent}
      </a>
      {env.appEnv !== 'PRODUCTION' && (
        <div
          className={cn(
            'px-4 py-1 text-center text-xs font-medium',
            env.appEnv === 'STAGING'
              ? 'bg-warning text-warning-foreground'
              : 'bg-muted text-muted-foreground',
          )}
        >
          {vi.app.env[env.appEnv]}
        </div>
      )}
      <SessionBanner />
      <div className="flex flex-1">
        <aside
          className={cn(
            'sticky top-0 hidden h-screen shrink-0 flex-col border-r bg-card transition-[width] md:flex',
            collapsed ? 'w-16' : 'w-60',
          )}
          aria-label="Thanh bên"
        >
          <Brand collapsed={collapsed} />
          <nav aria-label="Menu chính" className="flex-1 overflow-y-auto px-2 py-2">
            <NavList collapsed={collapsed} />
          </nav>
          <div className="border-t p-2">
            <Button
              variant="ghost"
              size="sm"
              className={cn('w-full', collapsed ? 'justify-center' : 'justify-start')}
              onClick={() => setCollapsed((c) => !c)}
              aria-label={collapsed ? vi.nav.expand : vi.nav.collapse}
            >
              {collapsed ? <PanelLeftOpen aria-hidden /> : <PanelLeftClose aria-hidden />}
              {!collapsed && vi.nav.collapse}
            </Button>
          </div>
        </aside>

        <Dialog open={mobileOpen} onOpenChange={setMobileOpen}>
          <SheetContent side="left" className="w-64 p-2">
            <DialogTitle className="sr-only">{vi.nav.menu}</DialogTitle>
            <DialogPrimitive.Description className="sr-only">
              {vi.app.fullName}
            </DialogPrimitive.Description>
            <Brand />
            <nav aria-label="Menu chính">
              <NavList onNavigate={() => setMobileOpen(false)} />
            </nav>
          </SheetContent>
        </Dialog>

        <div className="flex min-w-0 flex-1 flex-col">
          <header className="sticky top-0 z-30 flex h-14 items-center gap-2 border-b bg-background/95 px-3 backdrop-blur sm:px-4">
            <Button
              variant="ghost"
              size="icon"
              className="md:hidden"
              onClick={() => setMobileOpen(true)}
              aria-label={vi.nav.menu}
            >
              <Menu aria-hidden />
            </Button>
            <div className="flex min-w-0 flex-1 items-center justify-end gap-3">
              <div className="hidden min-w-0 flex-col items-end sm:flex">
                <span className="truncate text-sm font-medium">{email}</span>
              </div>
              <div className="hidden lg:block">
                <RoleChips roles={roles} />
              </div>
              <Button
                variant="ghost"
                size="icon"
                onClick={toggle}
                aria-label={theme === 'dark' ? vi.shell.themeLight : vi.shell.themeDark}
                title={theme === 'dark' ? vi.shell.themeLight : vi.shell.themeDark}
              >
                {theme === 'dark' ? <Sun aria-hidden /> : <Moon aria-hidden />}
              </Button>
              <Button variant="outline" size="sm" onClick={() => void logout()}>
                <LogOut aria-hidden />
                <span className="hidden sm:inline">{vi.shell.logout}</span>
              </Button>
            </div>
          </header>
          <main id="main" tabIndex={-1} className="flex-1 p-3 focus:outline-none sm:p-6">
            <Suspense fallback={<LoadingState />}>
              <Outlet />
            </Suspense>
          </main>
        </div>
      </div>
    </div>
  );
}
