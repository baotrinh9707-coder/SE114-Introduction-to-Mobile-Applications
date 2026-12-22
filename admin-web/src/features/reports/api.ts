import { api } from '@/api/client';
import type {
  BulkReportDecisionRequest,
  CursorPage,
  QueueItem,
  ReportDecisionRequest,
  ReportDetail,
  StaffAssignee,
} from '@/api/types';
import type { components } from '@/api/schema';

export type ReportReason = components['schemas']['ReportReasonView'];

export interface ReportFilters {
  status?: string;
  targetType?: string;
  reasonId?: string;
  assignedTo?: string;
}

export const reportKeys = {
  list: (f: ReportFilters) => ['reports', f] as const,
  detail: (id: string) => ['report', id] as const,
};

export const reportsApi = {
  list: (f: ReportFilters & { cursor?: string }, signal?: AbortSignal) =>
    api.get<CursorPage<QueueItem>>('/admin/reports', { ...f, limit: 20 }, signal),
  detail: (id: string, signal?: AbortSignal) =>
    api.get<ReportDetail>(`/admin/reports/${id}`, undefined, signal),
  claim: (id: string, version: number) =>
    api.post<QueueItem>(`/admin/reports/${id}/claim`, { version }),
  reassign: (id: string, body: { version: number; assigneeId: string; reason?: string }) =>
    api.post<QueueItem>(`/admin/reports/${id}/reassign`, body),
  decide: (id: string, body: ReportDecisionRequest) =>
    api.post<QueueItem>(`/admin/reports/${id}/decision`, body),
  bulkDecide: (body: BulkReportDecisionRequest) =>
    api.post<QueueItem[]>('/admin/reports/bulk-decision', body),
  assignees: (signal?: AbortSignal) =>
    api.get<StaffAssignee[]>('/admin/staff/assignees', undefined, signal),
  reasons: (signal?: AbortSignal) => api.get<ReportReason[]>('/report-reasons', undefined, signal),
};
