import { api } from '@/api/client';
import { send } from '@/api/http';
import type {
  AdminDisputeView,
  CursorPage,
  DisputeResolutionRequest,
  EvidenceImageView,
  TranscriptLine,
  UploadTicket,
} from '@/api/types';

export interface DisputeFilters {
  status?: string;
  type?: string;
  awaitingApproval?: boolean;
}

export const disputeKeys = {
  list: (f: DisputeFilters) => ['disputes', f] as const,
  detail: (id: string) => ['dispute', id] as const,
};

export const ACCEPTED_IMAGE_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
export const MAX_IMAGE_BYTES = 5_242_880;

export const disputesApi = {
  list: (f: DisputeFilters & { cursor?: string }, signal?: AbortSignal) =>
    api.get<CursorPage<AdminDisputeView>>('/admin/disputes', { ...f, limit: 20 }, signal),
  detail: (id: string, signal?: AbortSignal) =>
    api.get<AdminDisputeView>(`/admin/disputes/${id}`, undefined, signal),
  /** Audited (DISPUTE_TRANSCRIPT_VIEWED): only on explicit "Mở hội thoại". */
  transcript: (id: string, signal?: AbortSignal) =>
    api.get<TranscriptLine[]>(`/admin/disputes/${id}/transcript`, undefined, signal),
  claim: (id: string, version: number) =>
    api.post<AdminDisputeView>(`/admin/disputes/${id}/claim`, { version }),
  addEvidence: (id: string, body: { text?: string; imageIds?: string[] }) =>
    api.post<AdminDisputeView>(`/admin/disputes/${id}/evidence`, body),
  resolve: (id: string, body: DisputeResolutionRequest) =>
    api.post<AdminDisputeView>(`/admin/disputes/${id}/resolution`, body),
  approve: (id: string, version: number) =>
    api.post<AdminDisputeView>(`/admin/disputes/${id}/approve`, { version }),
  rejectProposal: (id: string, version: number, reason: string) =>
    api.post<AdminDisputeView>(`/admin/disputes/${id}/reject-proposal`, { version, reason }),

  /** Two-step evidence upload (D9): presigned PUT, then complete. */
  async uploadEvidenceImage(file: File): Promise<string> {
    const ticket = await api.post<UploadTicket>('/evidence-images/upload-url', {
      contentType: file.type,
      sizeBytes: file.size,
    });
    if (!ticket.uploadUrl || !ticket.imageId) throw new Error('Upload ticket incomplete');
    await send(ticket.uploadUrl, {
      method: ticket.uploadMethod ?? 'PUT',
      headers: { 'Content-Type': ticket.contentType ?? file.type },
      body: file,
    });
    const done = await api.post<EvidenceImageView>(`/evidence-images/${ticket.imageId}/complete`);
    return done.imageId ?? ticket.imageId;
  },
};
