import { toast } from 'sonner';
import { errorMessage } from '@/api/problem';
import { isApiError } from '@/api/errors';
import { vi } from '@/i18n/vi';

export function toastError(e: unknown, message?: string) {
  const requestId = isApiError(e) ? e.requestId : undefined;
  toast.error(message ?? errorMessage(e), {
    description: requestId ? `${vi.common.requestId}: ${requestId}` : undefined,
  });
}

export function toastSuccess(message: string, description?: string) {
  toast.success(message, { description });
}
