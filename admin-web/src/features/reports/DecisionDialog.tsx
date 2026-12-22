import { useEffect, useState } from 'react';
import type { QueueItem, ReportAction } from '@/api/types';
import { REASON_MAX } from '@/components/Dialogs';
import { Field } from '@/components/Field';
import { ProblemAlert } from '@/components/States';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Select, Textarea } from '@/components/ui/input';
import { SUSPENSION_DAYS } from '@/features/sanctions/sanctionRules';
import { vi } from '@/i18n/vi';
import { useAdminCommand } from '@/lib/mutations';
import { reportsApi } from './api';
import { allowedReportActions } from './reportRules';

type Outcome = 'UPHELD' | 'DISMISSED';

/** W03 decision for one report or, for UC-AD-02 A1, several reports of the same target. */
export function DecisionDialog({
  open,
  onOpenChange,
  reports,
  initialOutcome = 'UPHELD',
  onDecided,
}: {
  open: boolean;
  onOpenChange: (o: boolean) => void;
  reports: QueueItem[];
  initialOutcome?: Outcome;
  onDecided?: () => void;
}) {
  const targetType = reports[0]?.targetType;
  const actions = allowedReportActions(targetType);
  const [outcome, setOutcome] = useState<Outcome>(initialOutcome);
  const [action, setAction] = useState<ReportAction>('NONE');
  const [days, setDays] = useState(7);
  const [reason, setReason] = useState('');
  const [touched, setTouched] = useState(false);

  useEffect(() => {
    if (open) {
      setOutcome(initialOutcome);
      setAction('NONE');
      setDays(7);
      setReason('');
      setTouched(false);
    }
  }, [open, initialOutcome]);

  const ids = reports.map((r) => r.id ?? '');
  const mutation = useAdminCommand<void, unknown>({
    mutationFn: (): Promise<unknown> => {
      const common = {
        outcome,
        reason: reason.trim(),
        ...(outcome === 'UPHELD' ? { action } : {}),
        ...(outcome === 'UPHELD' && action === 'SUSPEND' ? { durationDays: days } : {}),
      };
      if (reports.length > 1) {
        return reportsApi.bulkDecide({
          ...common,
          reports: reports.map((r) => ({ id: r.id ?? '', version: r.version ?? 0 })),
        });
      }
      return reportsApi.decide(ids[0], { ...common, version: reports[0].version ?? 0 });
    },
    invalidate: [['reports'], ...ids.map((id) => ['report', id]), ['user360']],
    success: vi.reports.decided,
    onSuccess: () => {
      onOpenChange(false);
      onDecided?.();
    },
  });

  const reasonMissing = !reason.trim();
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <form
          className="grid gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            setTouched(true);
            if (reasonMissing) return;
            mutation.mutate(undefined);
          }}
        >
          <DialogHeader>
            <DialogTitle>
              {reports.length > 1 ? vi.reports.bulkDecide(reports.length) : vi.reports.decide}
            </DialogTitle>
            <DialogDescription>
              {targetType ? vi.reports.targetTypes[targetType] : ''} ·{' '}
              {reports[0]?.targetUserName ?? ''}
            </DialogDescription>
          </DialogHeader>
          <fieldset className="flex flex-col gap-2">
            <legend className="mb-1 text-sm font-medium">{vi.reports.outcome}</legend>
            <div className="flex gap-2">
              {(['UPHELD', 'DISMISSED'] as const).map((o) => (
                <label
                  key={o}
                  className="flex flex-1 cursor-pointer items-center gap-2 rounded-md border p-2 text-sm has-[:checked]:border-primary has-[:checked]:bg-accent"
                >
                  <input
                    type="radio"
                    name="outcome"
                    value={o}
                    checked={outcome === o}
                    onChange={() => setOutcome(o)}
                  />
                  {vi.reports.outcomes[o]}
                </label>
              ))}
            </div>
          </fieldset>
          {outcome === 'UPHELD' && (
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label={vi.reports.action} required>
                <Select value={action} onChange={(e) => setAction(e.target.value as ReportAction)}>
                  {actions.map((a) => (
                    <option key={a} value={a}>
                      {vi.reports.actions[a]}
                    </option>
                  ))}
                </Select>
              </Field>
              {action === 'SUSPEND' && (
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
            </div>
          )}
          <Field
            label={vi.common.reason}
            required
            error={touched && reasonMissing ? vi.validation.required : undefined}
            hint={vi.common.charsLeft(REASON_MAX - reason.length)}
          >
            <Textarea
              value={reason}
              maxLength={REASON_MAX}
              onChange={(e) => setReason(e.target.value)}
              onBlur={() => setTouched(true)}
              rows={3}
            />
          </Field>
          <ProblemAlert error={mutation.error} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              {vi.common.cancel}
            </Button>
            <Button
              type="submit"
              loading={mutation.isPending}
              variant={
                outcome === 'UPHELD' && ['SUSPEND', 'BAN'].includes(action)
                  ? 'destructive'
                  : 'default'
              }
            >
              {outcome === 'UPHELD'
                ? `${vi.reports.uphold}${action !== 'NONE' ? ` · ${vi.reports.actions[action]}` : ''}`
                : vi.reports.dismiss}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
