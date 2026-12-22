import {
  BarChart3,
  FileWarning,
  Gavel,
  History,
  Landmark,
  Scale,
  ShieldAlert,
  UserCog,
  Users,
  type LucideIcon,
} from 'lucide-react';
import type { Permission } from '@/auth/permissions';
import { vi } from '@/i18n/vi';

export interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  anyOf: Permission[];
}

export const NAV_ITEMS: NavItem[] = [
  { to: '/', label: vi.nav.dashboard, icon: BarChart3, anyOf: ['STATISTICS_READ'] },
  { to: '/reports', label: vi.nav.reports, icon: FileWarning, anyOf: ['REPORTS_MANAGE'] },
  { to: '/users', label: vi.nav.users, icon: Users, anyOf: ['USER_360_VIEW'] },
  { to: '/sanctions', label: vi.nav.sanctions, icon: Gavel, anyOf: ['SANCTIONS_MANAGE'] },
  { to: '/appeals', label: vi.nav.appeals, icon: ShieldAlert, anyOf: ['SANCTIONS_MANAGE'] },
  {
    to: '/disputes',
    label: vi.nav.disputes,
    icon: Scale,
    anyOf: ['DISPUTES_DECIDE', 'DISPUTES_APPROVE_MONEY'],
  },
  { to: '/finance', label: vi.nav.finance, icon: Landmark, anyOf: ['FINANCE_OPERATE'] },
  { to: '/audit', label: vi.nav.audit, icon: History, anyOf: ['AUDIT_READ'] },
  { to: '/staff', label: vi.nav.staff, icon: UserCog, anyOf: ['STAFF_MANAGE'] },
];
