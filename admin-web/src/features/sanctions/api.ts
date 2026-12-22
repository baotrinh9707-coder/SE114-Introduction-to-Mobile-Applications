import { api } from '@/api/client';
import type {
  AdminSanctionView,
  AppealDetail,
  AppealView,
  CursorPage,
  IssueSanctionRequest,
  SanctionView,
} from '@/api/types';

export const sanctionKeys = {
  list: (f: Record<string, string>) => ['sanctions', f] as const,
  appeals: (f: Record<string, string>) => ['appeals', f] as const,
  appeal: (id: string) => ['appeal', id] as const,
};

export const sanctionsApi = {
  issue: (body: IssueSanctionRequest) => api.post<SanctionView>('/admin/sanctions', body),
  list: (q: { status?: string; userId?: string; cursor?: string }, signal?: AbortSignal) =>
    api.get<CursorPage<AdminSanctionView>>('/admin/sanctions', { ...q, limit: 20 }, signal),
  lift: (id: string, reason: string) =>
    api.post<SanctionView>(`/admin/sanctions/${id}/lift`, { reason }),
  appeals: (q: { status?: string; cursor?: string }, signal?: AbortSignal) =>
    api.get<CursorPage<AppealView>>('/admin/appeals', { ...q, limit: 20 }, signal),
  appeal: (id: string, signal?: AbortSignal) =>
    api.get<AppealDetail>(`/admin/appeals/${id}`, undefined, signal),
  claimAppeal: (id: string, version: number) =>
    api.post<AppealView>(`/admin/appeals/${id}/claim`, { version }),
  decideAppeal: (
    id: string,
    body: { version: number; outcome: 'SANCTION_UPHELD' | 'SANCTION_LIFTED'; note: string },
  ) => api.post<AppealView>(`/admin/appeals/${id}/decision`, body),
};
