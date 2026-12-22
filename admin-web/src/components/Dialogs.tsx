import { useEffect, useState } from 'react';
import { Field } from '@/components/Field';
import { ProblemAlert } from '@/components/States';
import { Button, type ButtonProps } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input, Textarea } from '@/components/ui/input';
import { vi } from '@/i18n/vi';

export const REASON_MAX = 500;

interface ReasonDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: string;
  description?: React.ReactNode;
  label?: string;
  confirmLabel: string;
  variant?: ButtonProps['variant'];
  required?: boolean;
  pending?: boolean;
  error?: unknown;
  onSubmit: (reason: string) => void;
  /** Ask the user to type this text before the action is allowed (ban, payouts). */
  typedConfirmation?: { label: string; value: string };
  children?: React.ReactNode;
}

/** A reason textarea (≤ 500, counter) in a dialog; destructive actions repeat their effect. */
export function ReasonDialog({
  open,
  onOpenChange,
  title,
  description,
  label = vi.common.reason,
  confirmLabel,
  variant = 'default',
  required = true,
  pending,
  error,
  onSubmit,
  typedConfirmation,
  children,
}: ReasonDialogProps) {
  const [reason, setReason] = useState('');
  const [typed, setTyped] = useState('');
  const [touched, setTouched] = useState(false);

  useEffect(() => {
    if (open) {
      setReason('');
      setTyped('');
      setTouched(false);
    }
  }, [open]);

  const trimmed = reason.trim();
  const reasonError = touched && required && !trimmed ? vi.validation.required : undefined;
  const typedOk = !typedConfirmation || typed.trim() === typedConfirmation.value.trim();

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <form
          className="grid gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            setTouched(true);
            if ((required && !trimmed) || !typedOk) return;
            onSubmit(trimmed);
          }}
        >
          <DialogHeader>
            <DialogTitle>{title}</DialogTitle>
            {description && <DialogDescription>{description}</DialogDescription>}
          </DialogHeader>
          {children}
          <Field
            label={label}
            required={required}
            error={reasonError}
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
          {typedConfirmation && (
            <Field label={typedConfirmation.label} required>
              <Input value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" />
            </Field>
          )}
          <ProblemAlert error={error} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              {vi.common.cancel}
            </Button>
            <Button type="submit" variant={variant} loading={pending} disabled={!typedOk}>
              {confirmLabel}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

interface ConfirmDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: string;
  description: React.ReactNode;
  confirmLabel: string;
  variant?: ButtonProps['variant'];
  pending?: boolean;
  error?: unknown;
  onConfirm: () => void;
  children?: React.ReactNode;
}

export function ConfirmDialog({
  open,
  onOpenChange,
  title,
  description,
  confirmLabel,
  variant = 'default',
  pending,
  error,
  onConfirm,
  children,
}: ConfirmDialogProps) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>
        {children}
        <ProblemAlert error={error} />
        <DialogFooter>
          <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
            {vi.common.cancel}
          </Button>
          <Button type="button" variant={variant} loading={pending} onClick={onConfirm}>
            {confirmLabel}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
