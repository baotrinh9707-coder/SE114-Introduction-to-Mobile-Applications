import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Field } from '@/components/Field';
import { ProblemAlert } from '@/components/States';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Select, Textarea } from '@/components/ui/input';
import { vi } from '@/i18n/vi';
import { reportsApi } from './api';

/** UC-AD-02 A3 hand-over: pick from the active moderators (GET /admin/staff/assignees). */
export function ReassignDialog({
  open,
  onOpenChange,
  excludeId,
  pending,
  error,
  onSubmit,
}: {
  open: boolean;
  onOpenChange: (o: boolean) => void;
  excludeId?: string | null;
  pending?: boolean;
  error?: unknown;
  onSubmit: (assigneeId: string, reason: string) => void;
}) {
  const assignees = useQuery({
    queryKey: ['assignees'],
    queryFn: ({ signal }) => reportsApi.assignees(signal),
    enabled: open,
    staleTime: 5 * 60_000,
  });
  const [assigneeId, setAssigneeId] = useState('');
  const [reason, setReason] = useState('');
  useEffect(() => {
    if (open) {
      setAssigneeId('');
      setReason('');
    }
  }, [open]);

  const options = (assignees.data ?? []).filter((a) => a.id !== excludeId);
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <form
          className="grid gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (assigneeId) onSubmit(assigneeId, reason.trim());
          }}
        >
          <DialogHeader>
            <DialogTitle>{vi.reports.reassign}</DialogTitle>
          </DialogHeader>
          <ProblemAlert error={assignees.error} />
          <Field label={vi.reports.assignee} required>
            <Select value={assigneeId} onChange={(e) => setAssigneeId(e.target.value)} required>
              <option value="">—</option>
              {options.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.displayName}
                </option>
              ))}
            </Select>
          </Field>
          <Field label={vi.common.reason} hint={vi.common.optional}>
            <Textarea
              value={reason}
              maxLength={500}
              onChange={(e) => setReason(e.target.value)}
              rows={2}
            />
          </Field>
          <ProblemAlert error={error} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              {vi.common.cancel}
            </Button>
            <Button type="submit" loading={pending} disabled={!assigneeId}>
              {vi.reports.reassign}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
