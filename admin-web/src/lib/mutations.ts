import { useMutation, useQueryClient, type QueryKey } from '@tanstack/react-query';
import { isStale } from '@/api/problem';
import { toastError, toastSuccess } from '@/components/toast';
import { vi } from '@/i18n/vi';

/**
 * An admin command: no optimistic update (the server decides), invalidate the item and its queue
 * afterwards. A stale `version` or a status race reloads the data and keeps the form open.
 */
export function useAdminCommand<TVars, TResult>({
  mutationFn,
  invalidate,
  success,
  onSuccess,
  toastErrors = false,
}: {
  mutationFn: (vars: TVars) => Promise<TResult>;
  invalidate: QueryKey[];
  success?: string | ((r: TResult, v: TVars) => string);
  onSuccess?: (r: TResult, v: TVars) => void;
  /** Toast instead of letting the dialog show the error inline. */
  toastErrors?: boolean;
}) {
  const queryClient = useQueryClient();
  const refresh = () =>
    Promise.all([
      ...invalidate.map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      queryClient.invalidateQueries({ queryKey: ['statistics'] }),
    ]);
  return useMutation({
    mutationFn,
    onSuccess: (result, vars) => {
      void refresh();
      if (success) toastSuccess(typeof success === 'function' ? success(result, vars) : success);
      onSuccess?.(result, vars);
    },
    onError: (e) => {
      if (isStale(e)) {
        void refresh();
        toastError(e, vi.common.staleReloaded);
      } else if (toastErrors) toastError(e);
    },
  });
}
