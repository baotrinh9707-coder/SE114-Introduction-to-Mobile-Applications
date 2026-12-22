import { api } from '@/api/client';
import type { AdminUser, CursorPage, User360 } from '@/api/types';

export const usersApi = {
  search: (q: { query?: string; status?: string; cursor?: string }, signal?: AbortSignal) =>
    api.get<CursorPage<AdminUser>>('/admin/users', { ...q, limit: 20 }, signal),
  get: (id: string, signal?: AbortSignal) =>
    api.get<AdminUser>(`/admin/users/${id}`, undefined, signal),
  /** Audited (USER_360_VIEWED): load only when the page is opened, never prefetch. */
  get360: (id: string, signal?: AbortSignal) =>
    api.get<User360>(`/admin/users/${id}/360`, undefined, signal),
};
