import { vi } from '@/i18n/vi';
import { cn } from '@/lib/utils';

type Json = Record<string, unknown> | null | undefined;

export interface DiffRow {
  key: string;
  before: unknown;
  after: unknown;
  changed: boolean;
}

/** Field-level diff of two flat-ish JSON objects (nested values compared as JSON). */
export function diffFields(before: Json, after: Json): DiffRow[] {
  const keys = Array.from(
    new Set([...Object.keys(before ?? {}), ...Object.keys(after ?? {})]),
  ).sort();
  return keys.map((key) => {
    const b = before?.[key];
    const a = after?.[key];
    return { key, before: b, after: a, changed: JSON.stringify(b) !== JSON.stringify(a) };
  });
}

function show(value: unknown): string {
  if (value === undefined) return '—';
  if (typeof value === 'string') return value;
  return JSON.stringify(value);
}

export function JsonDiff({ before, after }: { before: Json; after: Json }) {
  const rows = diffFields(before, after);
  if (!rows.length) return <p className="text-sm text-muted-foreground">{vi.audit.noChanges}</p>;
  return (
    <table className="w-full table-fixed text-xs">
      <thead className="text-left text-muted-foreground">
        <tr>
          <th scope="col" className="w-1/4 py-1 pr-2 font-medium">
            &nbsp;
          </th>
          <th scope="col" className="py-1 pr-2 font-medium">
            {vi.audit.before}
          </th>
          <th scope="col" className="py-1 font-medium">
            {vi.audit.after}
          </th>
        </tr>
      </thead>
      <tbody className="font-mono">
        {rows.map((r) => (
          <tr key={r.key} className={cn('border-t align-top', r.changed && 'bg-warning/10')}>
            <th scope="row" className="py-1 pr-2 text-left font-medium">
              {r.key}
              {r.changed && <span className="sr-only"> (đã đổi)</span>}
            </th>
            <td
              className={cn(
                'break-all py-1 pr-2',
                r.changed && 'text-destructive line-through decoration-destructive/40',
              )}
            >
              {show(r.before)}
            </td>
            <td className={cn('break-all py-1', r.changed && 'font-semibold text-success')}>
              {show(r.after)}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
