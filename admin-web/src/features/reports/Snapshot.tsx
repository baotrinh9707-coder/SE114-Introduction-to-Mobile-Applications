import { cn } from '@/lib/utils';

function isRecord(v: unknown): v is Record<string, unknown> {
  return !!v && typeof v === 'object' && !Array.isArray(v);
}

/** Renders the immutable target snapshot as text only (never HTML: it is user content). */
export function Snapshot({ value, depth = 0 }: { value: unknown; depth?: number }) {
  if (value == null || value === '') return <span className="text-muted-foreground">—</span>;
  if (Array.isArray(value)) {
    if (!value.length) return <span className="text-muted-foreground">—</span>;
    return (
      <ol className="flex flex-col gap-1">
        {value.map((item, i) => {
          const highlighted =
            isRecord(item) && (item.reported === true || item.highlighted === true);
          return (
            <li
              key={i}
              className={cn(
                'rounded border p-2',
                highlighted && 'border-destructive bg-destructive/10',
              )}
            >
              <Snapshot value={item} depth={depth + 1} />
            </li>
          );
        })}
      </ol>
    );
  }
  if (isRecord(value)) {
    return (
      <dl
        className={cn(
          'grid grid-cols-[minmax(6rem,auto),1fr] gap-x-3 gap-y-1 text-sm',
          depth > 0 && 'text-xs',
        )}
      >
        {Object.entries(value).map(([k, v]) => (
          <div key={k} className="contents">
            <dt className="text-muted-foreground">{k}</dt>
            <dd className="min-w-0 whitespace-pre-wrap break-words">
              <Snapshot value={v} depth={depth + 1} />
            </dd>
          </div>
        ))}
      </dl>
    );
  }
  return <>{String(value)}</>;
}
