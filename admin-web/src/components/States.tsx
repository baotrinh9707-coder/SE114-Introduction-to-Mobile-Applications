import { AlertTriangle, Inbox, Loader2 } from 'lucide-react';
import { errorMessage } from '@/api/problem';
import { isApiError } from '@/api/errors';
import { Button } from '@/components/ui/button';
import { vi } from '@/i18n/vi';
import { cn } from '@/lib/utils';

export function LoadingState({ label = vi.common.loading }: { label?: string }) {
  return (
    <div
      role="status"
      className="flex items-center justify-center gap-2 py-10 text-muted-foreground"
    >
      <Loader2 className="h-4 w-4 animate-spin" aria-hidden />
      {label}
    </div>
  );
}

export function EmptyState({
  title = vi.common.empty,
  children,
}: {
  title?: string;
  children?: React.ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center gap-2 py-10 text-center text-muted-foreground">
      <Inbox className="h-8 w-8" aria-hidden />
      <p className="font-medium">{title}</p>
      {children}
    </div>
  );
}

/** Inline problem alert: the Vietnamese message plus "Mã tra cứu" for support. */
export function ProblemAlert({
  error,
  onRetry,
  className,
  message,
}: {
  error: unknown;
  onRetry?: () => void;
  className?: string;
  message?: string;
}) {
  if (!error) return null;
  const requestId = isApiError(error) ? error.requestId : undefined;
  return (
    <div
      role="alert"
      className={cn(
        'flex flex-col gap-2 rounded-md border border-destructive/40 bg-destructive/10 p-3 text-sm text-destructive sm:flex-row sm:items-center',
        className,
      )}
    >
      <AlertTriangle className="h-4 w-4 shrink-0" aria-hidden />
      <div className="flex-1">
        <p>{message ?? errorMessage(error)}</p>
        {requestId && (
          <p className="text-xs opacity-80">
            {vi.common.requestId}: <span className="font-mono">{requestId}</span>
          </p>
        )}
      </div>
      {onRetry && (
        <Button size="sm" variant="outline" onClick={onRetry}>
          {vi.common.retry}
        </Button>
      )}
    </div>
  );
}

export function PageHeader({
  title,
  description,
  actions,
}: {
  title: string;
  description?: React.ReactNode;
  actions?: React.ReactNode;
}) {
  return (
    <div className="mb-4 flex flex-col gap-2 sm:flex-row sm:items-end sm:justify-between">
      <div>
        <h1 className="text-xl font-semibold tracking-tight">{title}</h1>
        {description && <p className="text-sm text-muted-foreground">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
    </div>
  );
}
