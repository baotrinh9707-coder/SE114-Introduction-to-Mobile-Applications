import { lazy } from 'react';
import { createBrowserRouter, type RouteObject } from 'react-router-dom';
import { RequireAuth, RequirePermission } from '@/auth/guards';
import type { Permission } from '@/auth/permissions';
import { LoginPage } from '@/features/login/LoginPage';
import { AppShell } from './AppShell';
import { NotFoundPage } from './ErrorPages';

// One chunk per screen group keeps the first load small (bundle budget, plan UI-10).
const DashboardPage = lazy(() =>
  import('@/features/dashboard/DashboardPage').then((m) => ({ default: m.DashboardPage })),
);
const ReportsPage = lazy(() =>
  import('@/features/reports/ReportsPage').then((m) => ({ default: m.ReportsPage })),
);
const UsersPage = lazy(() =>
  import('@/features/users/UsersPage').then((m) => ({ default: m.UsersPage })),
);
const User360Page = lazy(() =>
  import('@/features/users/User360Page').then((m) => ({ default: m.User360Page })),
);
const SanctionsPage = lazy(() =>
  import('@/features/sanctions/SanctionsPage').then((m) => ({ default: m.SanctionsPage })),
);
const AppealsPage = lazy(() =>
  import('@/features/sanctions/AppealsPage').then((m) => ({ default: m.AppealsPage })),
);
const DisputesPage = lazy(() =>
  import('@/features/disputes/DisputesPage').then((m) => ({ default: m.DisputesPage })),
);
const FinancePage = lazy(() =>
  import('@/features/finance/FinancePage').then((m) => ({ default: m.FinancePage })),
);
const PayoutBatchPage = lazy(() =>
  import('@/features/finance/PayoutBatchPage').then((m) => ({ default: m.PayoutBatchPage })),
);
const AuditPage = lazy(() =>
  import('@/features/audit/AuditPage').then((m) => ({ default: m.AuditPage })),
);
const StaffPage = lazy(() =>
  import('@/features/staff/StaffPage').then((m) => ({ default: m.StaffPage })),
);

function guarded(
  path: string | undefined,
  anyOf: Permission[],
  element: React.ReactNode,
  index = false,
): RouteObject {
  const wrapped = <RequirePermission anyOf={anyOf}>{element}</RequirePermission>;
  return index ? { index: true, element: wrapped } : { path, element: wrapped };
}

const DISPUTES: Permission[] = ['DISPUTES_DECIDE', 'DISPUTES_APPROVE_MONEY'];

export const routes: RouteObject[] = [
  { path: '/login', element: <LoginPage /> },
  {
    element: <RequireAuth />,
    children: [
      {
        element: <AppShell />,
        children: [
          guarded(undefined, ['STATISTICS_READ'], <DashboardPage />, true),
          guarded('reports', ['REPORTS_MANAGE'], <ReportsPage />),
          guarded('reports/:reportId', ['REPORTS_MANAGE'], <ReportsPage />),
          guarded('users', ['USER_360_VIEW'], <UsersPage />),
          guarded('users/:userId', ['USER_360_VIEW'], <User360Page />),
          guarded('sanctions', ['SANCTIONS_MANAGE'], <SanctionsPage />),
          guarded('appeals', ['SANCTIONS_MANAGE'], <AppealsPage />),
          guarded('appeals/:appealId', ['SANCTIONS_MANAGE'], <AppealsPage />),
          guarded('disputes', DISPUTES, <DisputesPage />),
          guarded('disputes/:disputeId', DISPUTES, <DisputesPage />),
          guarded('finance', ['FINANCE_OPERATE'], <FinancePage />),
          guarded('finance/batches/:batchRef', ['FINANCE_OPERATE'], <PayoutBatchPage />),
          guarded('audit', ['AUDIT_READ'], <AuditPage />),
          guarded('staff', ['STAFF_MANAGE'], <StaffPage />),
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
];

export function createAppRouter() {
  return createBrowserRouter(routes);
}
