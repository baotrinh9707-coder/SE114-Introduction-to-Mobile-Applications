import { Link } from 'react-router-dom';
import { useAuth } from '@/auth/AuthProvider';
import { vi } from '@/i18n/vi';
import { formatDateTime, formatRelative, formatVnd } from '@/lib/format';
import { cn, shortId } from '@/lib/utils';

export function Money({ amount, className }: { amount?: number | null; className?: string }) {
  return <span className={cn('tabular whitespace-nowrap', className)}>{formatVnd(amount)}</span>;
}

/** Relative time with the absolute Vietnam time in the tooltip, or the reverse. */
export function DateTime({
  value,
  relative = false,
  className,
}: {
  value?: string | null;
  relative?: boolean;
  className?: string;
}) {
  if (!value) return <span className="text-muted-foreground">—</span>;
  const absolute = formatDateTime(value);
  return (
    <time
      dateTime={value}
      title={relative ? absolute : formatRelative(value)}
      className={cn('tabular whitespace-nowrap', className)}
    >
      {relative ? formatRelative(value) : absolute}
    </time>
  );
}

/** A user's name with a short id; links to W05 when the viewer may open User 360. */
export function UserChip({
  id,
  name,
  className,
}: {
  id?: string | null;
  name?: string | null;
  className?: string;
}) {
  const { can } = useAuth();
  if (!id) return <span className="text-muted-foreground">—</span>;
  const label = (
    <>
      <span className="font-medium">{name || vi.common.unknownUser}</span>{' '}
      <span className="font-mono text-xs text-muted-foreground">{shortId(id)}</span>
    </>
  );
  if (can('USER_360_VIEW')) {
    return (
      <Link
        to={`/users/${id}`}
        className={cn('hover:underline', className)}
        onClick={(e) => e.stopPropagation()}
      >
        {label}
      </Link>
    );
  }
  return (
    <span className={className} title={id}>
      {label}
    </span>
  );
}

export function IdText({ id }: { id?: string | null }) {
  if (!id) return <span className="text-muted-foreground">—</span>;
  return (
    <span className="font-mono text-xs" title={id}>
      {shortId(id)}
    </span>
  );
}

/** Definition list used by the detail pages. */
export function Fields({ items }: { items: [string, React.ReactNode][] }) {
  return (
    <dl className="grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-2">
      {items.map(([label, value]) => (
        <div key={label} className="min-w-0">
          <dt className="text-xs text-muted-foreground">{label}</dt>
          <dd className="mt-0.5 break-words">{value ?? '—'}</dd>
        </div>
      ))}
    </dl>
  );
}
