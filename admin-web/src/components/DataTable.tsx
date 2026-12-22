import { Button } from '@/components/ui/button';
import { vi } from '@/i18n/vi';
import { cn } from '@/lib/utils';
import { EmptyState, LoadingState, ProblemAlert } from './States';

export interface Column<T> {
  key: string;
  header: React.ReactNode;
  cell: (row: T) => React.ReactNode;
  className?: string;
  /** Hidden in the stacked card layout below md. */
  hideOnMobile?: boolean;
}

interface DataTableProps<T> {
  columns: Column<T>[];
  rows: T[] | undefined;
  rowKey: (row: T) => string;
  caption: string;
  isLoading?: boolean;
  error?: unknown;
  onRetry?: () => void;
  onRowClick?: (row: T) => void;
  selectedKey?: string | null;
  emptyTitle?: string;
  hasMore?: boolean;
  onLoadMore?: () => void;
  isLoadingMore?: boolean;
  rowClassName?: (row: T) => string | undefined;
}

/** Table at md and up, stacked cards below. Cursor paging with "Tải thêm" (no page numbers). */
export function DataTable<T>({
  columns,
  rows,
  rowKey,
  caption,
  isLoading,
  error,
  onRetry,
  onRowClick,
  selectedKey,
  emptyTitle,
  hasMore,
  onLoadMore,
  isLoadingMore,
  rowClassName,
}: DataTableProps<T>) {
  if (isLoading) return <LoadingState />;
  if (error && !rows?.length) return <ProblemAlert error={error} onRetry={onRetry} />;
  if (!rows?.length) return <EmptyState title={emptyTitle} />;

  const clickable = !!onRowClick;
  const onKey = (e: React.KeyboardEvent, row: T) => {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      onRowClick?.(row);
    }
  };

  return (
    <div className="flex flex-col gap-3">
      <div className="hidden overflow-x-auto rounded-lg border md:block">
        <table className="w-full caption-bottom text-sm">
          <caption className="sr-only">{caption}</caption>
          <thead className="sticky top-0 bg-muted/60 text-left text-xs uppercase tracking-wide text-muted-foreground">
            <tr>
              {columns.map((c) => (
                <th key={c.key} scope="col" className={cn('h-10 px-3 font-medium', c.className)}>
                  {c.header}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => {
              const key = rowKey(row);
              return (
                <tr
                  key={key}
                  className={cn(
                    'h-11 border-t transition-colors',
                    clickable && 'cursor-pointer hover:bg-muted/50 focus-visible:bg-muted/50',
                    selectedKey === key && 'bg-accent/60',
                    rowClassName?.(row),
                  )}
                  onClick={clickable ? () => onRowClick?.(row) : undefined}
                  onKeyDown={clickable ? (e) => onKey(e, row) : undefined}
                  tabIndex={clickable ? 0 : undefined}
                  aria-selected={selectedKey ? selectedKey === key : undefined}
                >
                  {columns.map((c) => (
                    <td key={c.key} className={cn('px-3 py-2 align-middle', c.className)}>
                      {c.cell(row)}
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>

      <ul className="flex flex-col gap-2 md:hidden" aria-label={caption}>
        {rows.map((row) => {
          const key = rowKey(row);
          return (
            <li
              key={key}
              className={cn(
                'rounded-lg border p-3',
                clickable && 'cursor-pointer hover:bg-muted/50',
                selectedKey === key && 'bg-accent/60',
              )}
              onClick={clickable ? () => onRowClick?.(row) : undefined}
              onKeyDown={clickable ? (e) => onKey(e, row) : undefined}
              tabIndex={clickable ? 0 : undefined}
            >
              <dl className="grid grid-cols-[auto,1fr] gap-x-3 gap-y-1 text-sm">
                {columns
                  .filter((c) => !c.hideOnMobile && c.header)
                  .map((c) => (
                    <div key={c.key} className="contents">
                      <dt className="text-xs text-muted-foreground">{c.header}</dt>
                      <dd className="min-w-0 break-words">{c.cell(row)}</dd>
                    </div>
                  ))}
              </dl>
            </li>
          );
        })}
      </ul>

      {error ? <ProblemAlert error={error} onRetry={onRetry} /> : null}
      {hasMore && onLoadMore && (
        <div className="flex justify-center">
          <Button variant="outline" onClick={onLoadMore} loading={isLoadingMore}>
            {vi.common.loadMore}
          </Button>
        </div>
      )}
    </div>
  );
}
