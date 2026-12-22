import type {
  AccountStatus,
  AdminRole,
  AppealStatus,
  DisputeStatus,
  ReportStatus,
  SanctionStatus,
} from '@/api/types';
import { Badge, type BadgeProps } from '@/components/ui/badge';
import { vi } from '@/i18n/vi';
import { formatDate } from '@/lib/format';

type Tone = NonNullable<BadgeProps['tone']>;

/** Status is always shown as text; the colour only repeats it. */
function StatusPill({ tone, label }: { tone: Tone; label: string }) {
  return (
    <Badge tone={tone}>
      <span className="h-1.5 w-1.5 rounded-full bg-current" aria-hidden />
      {label}
    </Badge>
  );
}

const ACCOUNT_TONE: Record<AccountStatus, Tone> = {
  ACTIVE: 'success',
  SUSPENDED: 'warning',
  BANNED: 'danger',
  PENDING_DELETION: 'neutral',
  DELETED: 'outline',
};

export function AccountStatusBadge({
  status,
  suspendedUntil,
}: {
  status?: AccountStatus | string;
  suspendedUntil?: string | null;
}) {
  if (!status) return null;
  const s = status as AccountStatus;
  const label =
    s === 'SUSPENDED' && suspendedUntil
      ? vi.users.suspendedUntil(formatDate(suspendedUntil))
      : (vi.status.account[s] ?? status);
  return <StatusPill tone={ACCOUNT_TONE[s] ?? 'neutral'} label={label} />;
}

export function StaffStatusBadge({ status }: { status?: AccountStatus }) {
  if (!status) return null;
  return <StatusPill tone={ACCOUNT_TONE[status]} label={vi.status.staff[status]} />;
}

const REPORT_TONE: Record<ReportStatus, Tone> = {
  OPEN: 'info',
  IN_REVIEW: 'warning',
  UPHELD: 'danger',
  DISMISSED: 'neutral',
};

export function ReportStatusBadge({ status }: { status?: ReportStatus | string }) {
  if (!status) return null;
  const s = status as ReportStatus;
  return <StatusPill tone={REPORT_TONE[s] ?? 'neutral'} label={vi.status.report[s] ?? status} />;
}

const SANCTION_TONE: Record<SanctionStatus, Tone> = {
  ACTIVE: 'danger',
  EXPIRED: 'neutral',
  LIFTED: 'success',
};

export function SanctionStatusBadge({ status }: { status?: SanctionStatus }) {
  if (!status) return null;
  return <StatusPill tone={SANCTION_TONE[status]} label={vi.status.sanction[status]} />;
}

const APPEAL_TONE: Record<AppealStatus, Tone> = {
  SUBMITTED: 'info',
  IN_REVIEW: 'warning',
  SANCTION_UPHELD: 'neutral',
  SANCTION_LIFTED: 'success',
};

export function AppealStatusBadge({ status }: { status?: AppealStatus | string }) {
  if (!status) return null;
  const s = status as AppealStatus;
  return <StatusPill tone={APPEAL_TONE[s] ?? 'neutral'} label={vi.status.appeal[s] ?? status} />;
}

const DISPUTE_TONE: Record<DisputeStatus, Tone> = {
  OPEN: 'info',
  IN_REVIEW: 'warning',
  RESOLVED_UPHELD: 'success',
  RESOLVED_REJECTED: 'neutral',
  WITHDRAWN: 'outline',
};

export function DisputeStatusBadge({ status }: { status?: DisputeStatus }) {
  if (!status) return null;
  return <StatusPill tone={DISPUTE_TONE[status]} label={vi.status.dispute[status]} />;
}

const PAYMENT_TONE: Record<string, Tone> = {
  SUCCEEDED_HELD: 'warning',
  RELEASED: 'success',
  REFUNDED: 'success',
  CONFIRMED_BY_SELLER: 'success',
  REFUND_PENDING: 'warning',
  REFUND_FAILED: 'danger',
  FAILED: 'danger',
  PENDING: 'info',
  QR_ISSUED: 'info',
};

export function PaymentStatusBadge({ status }: { status?: string }) {
  if (!status) return null;
  return (
    <StatusPill
      tone={PAYMENT_TONE[status] ?? 'neutral'}
      label={vi.status.payment[status] ?? status}
    />
  );
}

const PAYOUT_TONE: Record<string, Tone> = {
  PENDING: 'info',
  PROCESSING: 'warning',
  PAID: 'success',
  FAILED: 'danger',
};

export function PayoutStatusBadge({ status }: { status?: string }) {
  if (!status) return null;
  return (
    <StatusPill
      tone={PAYOUT_TONE[status] ?? 'neutral'}
      label={vi.status.payout[status] ?? status}
    />
  );
}

export function RoleChips({ roles }: { roles?: readonly (AdminRole | string)[] }) {
  if (!roles?.length) return <span className="text-muted-foreground">—</span>;
  return (
    <span className="flex flex-wrap gap-1">
      {roles.map((r) => (
        <Badge key={r} tone={r === 'SUPER_ADMIN' ? 'info' : 'outline'}>
          {vi.roles[r as AdminRole] ?? r}
        </Badge>
      ))}
    </span>
  );
}
