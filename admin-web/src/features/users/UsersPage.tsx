import { Search } from 'lucide-react';
import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import type { AccountStatus, AdminUser } from '@/api/types';
import { DataTable, type Column } from '@/components/DataTable';
import { DateTime } from '@/components/Display';
import { PageHeader } from '@/components/States';
import { AccountStatusBadge } from '@/components/StatusBadge';
import { Input, Select } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { vi } from '@/i18n/vi';
import { formatPhone } from '@/lib/format';
import { useCursorList, useDebounced, useUrlFilters } from '@/lib/hooks';
import { usersApi } from './api';

const STATUSES: AccountStatus[] = ['ACTIVE', 'SUSPENDED', 'BANNED', 'PENDING_DELETION', 'DELETED'];

export function UsersPage() {
  const navigate = useNavigate();
  const [filters, setFilters] = useUrlFilters(['q', 'status'] as const);
  const [text, setText] = useState(filters.q);
  const debounced = useDebounced(text.trim(), 350);

  useEffect(() => {
    if (debounced !== filters.q) setFilters({ q: debounced });
  }, [debounced, filters.q, setFilters]);

  const list = useCursorList(
    ['users', filters.q, filters.status],
    (cursor, signal) =>
      usersApi.search(
        { query: filters.q || undefined, status: filters.status || undefined, cursor },
        signal,
      ),
    { staleTime: 30_000 },
  );

  const columns: Column<AdminUser>[] = [
    {
      key: 'name',
      header: vi.users.columns.name,
      cell: (u) => <span className="font-medium">{u.displayName || '—'}</span>,
    },
    {
      key: 'phone',
      header: vi.users.columns.phone,
      cell: (u) => <span className="tabular">{formatPhone(u.phone)}</span>,
    },
    { key: 'email', header: vi.users.columns.email, cell: (u) => u.email || '—' },
    {
      key: 'status',
      header: vi.users.columns.status,
      cell: (u) => <AccountStatusBadge status={u.status} suspendedUntil={u.suspendedUntil} />,
    },
    {
      key: 'created',
      header: vi.users.columns.createdAt,
      cell: (u) => <DateTime value={u.createdAt} />,
      hideOnMobile: true,
    },
  ];

  return (
    <div>
      <PageHeader title={vi.users.title} />
      <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:items-end">
        <div className="flex flex-1 flex-col gap-1.5">
          <Label htmlFor="user-search">{vi.common.search}</Label>
          <div className="relative">
            <Search
              className="pointer-events-none absolute left-2.5 top-2.5 h-4 w-4 text-muted-foreground"
              aria-hidden
            />
            <Input
              id="user-search"
              type="search"
              placeholder={vi.users.searchPlaceholder}
              value={text}
              onChange={(e) => setText(e.target.value)}
              className="pl-8"
            />
          </div>
        </div>
        <div className="flex flex-col gap-1.5 sm:w-52">
          <Label htmlFor="user-status">{vi.common.status}</Label>
          <Select
            id="user-status"
            value={filters.status}
            onChange={(e) => setFilters({ status: e.target.value })}
          >
            <option value="">{vi.common.all}</option>
            {STATUSES.map((s) => (
              <option key={s} value={s}>
                {vi.status.account[s]}
              </option>
            ))}
          </Select>
        </div>
      </div>
      <DataTable
        caption={vi.users.title}
        columns={columns}
        rows={list.rows}
        rowKey={(u) => u.id ?? ''}
        isLoading={list.isLoading}
        error={list.error}
        onRetry={() => void list.refetch()}
        onRowClick={(u) => u.id && navigate(`/users/${u.id}`)}
        emptyTitle={filters.q || filters.status ? vi.common.emptyFiltered : vi.common.empty}
        hasMore={list.hasNextPage}
        onLoadMore={() => void list.fetchNextPage()}
        isLoadingMore={list.isFetchingNextPage}
      />
    </div>
  );
}
