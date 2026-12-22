import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import type { SanctionType } from '@/api/types';
import { ReasonDialog } from '@/components/Dialogs';
import { Field } from '@/components/Field';
import { toastSuccess } from '@/components/toast';
import { Select } from '@/components/ui/input';
import { vi } from '@/i18n/vi';
import { sanctionsApi } from './api';
import { SUSPENSION_DAYS } from './sanctionRules';

/** W06 "Cảnh cáo" / "Tạm khoá" / "Cấm vĩnh viễn" for one account. */
export function SanctionDialog({
  open,
  onOpenChange,
  type,
  userId,
  userName,
  reportId,
  onDone,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  type: SanctionType;
  userId: string;
  userName: string;
  reportId?: string;
  onDone?: () => void;
}) {
  const queryClient = useQueryClient();
  const [days, setDays] = useState<number>(7);
  const mutation = useMutation({
    mutationFn: (reason: string) =>
      sanctionsApi.issue({
        userId,
        type,
        reason,
        ...(type === 'SUSPENSION' ? { durationDays: days } : {}),
        ...(reportId ? { reportId } : {}),
      }),
    onSuccess: () => {
      toastSuccess(vi.sanctions.issued, `${vi.sanctions.types[type]} · ${userName}`);
      void queryClient.invalidateQueries({ queryKey: ['user360', userId] });
      void queryClient.invalidateQueries({ queryKey: ['users'] });
      void queryClient.invalidateQueries({ queryKey: ['sanctions'] });
      onOpenChange(false);
      onDone?.();
    },
  });

  const label = vi.sanctions.types[type];
  return (
    <ReasonDialog
      open={open}
      onOpenChange={(o) => {
        if (!o) mutation.reset();
        onOpenChange(o);
      }}
      title={`${label}: ${userName}`}
      description={vi.sanctions.issueEffect[type]}
      confirmLabel={type === 'SUSPENSION' ? `${label} ${vi.sanctions.days(days)}` : label}
      variant={type === 'WARNING' ? 'warning' : 'destructive'}
      pending={mutation.isPending}
      error={mutation.error}
      onSubmit={(reason) => mutation.mutate(reason)}
      typedConfirmation={
        type === 'PERMANENT_BAN'
          ? { label: vi.sanctions.banConfirmLabel(userName), value: userName }
          : undefined
      }
    >
      {type === 'SUSPENSION' && (
        <Field label={vi.sanctions.duration} required>
          <Select value={days} onChange={(e) => setDays(Number(e.target.value))}>
            {SUSPENSION_DAYS.map((d) => (
              <option key={d} value={d}>
                {vi.sanctions.days(d)}
              </option>
            ))}
          </Select>
        </Field>
      )}
    </ReasonDialog>
  );
}
