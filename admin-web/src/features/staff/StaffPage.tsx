import { zodResolver } from '@hookform/resolvers/zod';
import { useQuery } from '@tanstack/react-query';
import { KeyRound, Pencil, RefreshCw, UserX } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Controller, useForm } from 'react-hook-form';
import { z } from 'zod';
import { api } from '@/api/client';
import { hasCode } from '@/api/errors';
import type { AdminRole, CreateStaffRequest, StaffView } from '@/api/types';
import { useAuth } from '@/auth/AuthProvider';
import { ALL_ROLES } from '@/auth/permissions';
import { DataTable, type Column } from '@/components/DataTable';
import { ReasonDialog } from '@/components/Dialogs';
import { DateTime } from '@/components/Display';
import { Field } from '@/components/Field';
import { PageHeader, ProblemAlert } from '@/components/States';
import { RoleChips, StaffStatusBadge } from '@/components/StatusBadge';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { vi } from '@/i18n/vi';
import { useAdminCommand } from '@/lib/mutations';

const staffApi = {
  list: (signal?: AbortSignal) => api.get<StaffView[]>('/admin/staff', undefined, signal),
  create: (body: CreateStaffRequest) => api.post<StaffView>('/admin/staff', body),
  setRoles: (id: string, roles: AdminRole[]) =>
    api.put<StaffView>(`/admin/staff/${id}/roles`, { roles }),
  disable: (id: string, reason: string) =>
    api.post<StaffView>(`/admin/staff/${id}/disable`, { reason }),
  resetTotp: (id: string, reason?: string) =>
    api.post<StaffView>(`/admin/staff/${id}/reset-totp`, reason ? { reason } : {}),
};

const STAFF_KEY = ['staff'];

/** A temporary password that meets FR-ID-01 (letters and digits, ≥ 8). */
export function generatePassword(length = 14): string {
  const letters = 'abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ';
  const digits = '23456789';
  const all = letters + digits;
  const bytes = crypto.getRandomValues(new Uint32Array(length));
  const chars = Array.from(bytes, (b) => all[b % all.length]);
  chars[0] = letters[bytes[0] % letters.length];
  chars[1] = digits[bytes[1] % digits.length];
  return chars.join('');
}

function RoleCheckboxes({
  value,
  onChange,
  idPrefix,
}: {
  value: AdminRole[];
  onChange: (roles: AdminRole[]) => void;
  idPrefix: string;
}) {
  return (
    <div className="grid grid-cols-2 gap-2">
      {ALL_ROLES.map((role) => {
        const id = `${idPrefix}-${role}`;
        return (
          <div key={role} className="flex items-center gap-2">
            <Checkbox
              id={id}
              checked={value.includes(role)}
              onCheckedChange={(c) =>
                onChange(c === true ? [...value, role] : value.filter((r) => r !== role))
              }
            />
            <Label htmlFor={id} className="font-normal">
              {vi.roles[role]}
            </Label>
          </div>
        );
      })}
    </div>
  );
}

const createSchema = z.object({
  email: z.string().trim().min(1, vi.validation.required).email(vi.validation.email).max(254),
  displayName: z.string().trim().min(2, vi.staff.displayNameRule).max(30, vi.staff.displayNameRule),
  temporaryPassword: z
    .string()
    .min(8, vi.login.passwordRules.length)
    .regex(/\p{L}/u, vi.login.passwordRules.letter)
    .regex(/\d/, vi.login.passwordRules.digit),
  roles: z
    .array(z.enum(['MODERATOR', 'FINANCE', 'SUPPORT', 'SUPER_ADMIN']))
    .min(1, vi.staff.rolesRequired),
});
type CreateForm = z.infer<typeof createSchema>;

function CreateStaffDialog({
  open,
  onOpenChange,
}: {
  open: boolean;
  onOpenChange: (o: boolean) => void;
}) {
  const [created, setCreated] = useState<StaffView | null>(null);
  const form = useForm<CreateForm>({
    resolver: zodResolver(createSchema),
    defaultValues: { email: '', displayName: '', temporaryPassword: '', roles: [] },
  });
  const create = useAdminCommand({
    mutationFn: (v: CreateForm) => staffApi.create(v),
    invalidate: [STAFF_KEY],
    success: vi.staff.created,
    onSuccess: (s) => setCreated(s),
  });

  useEffect(() => {
    if (open) {
      form.reset({ email: '', displayName: '', temporaryPassword: generatePassword(), roles: [] });
      setCreated(null);
      create.reset();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  // Server field errors go under their fields.
  useEffect(() => {
    const e = create.error;
    if (hasCode(e, 'EMAIL_UNAVAILABLE'))
      form.setError('email', { message: vi.errors.codes.EMAIL_UNAVAILABLE });
    if (hasCode(e, 'WEAK_PASSWORD'))
      form.setError('temporaryPassword', {
        message: e.violations.join('. ') || vi.errors.codes.WEAK_PASSWORD,
      });
    if (hasCode(e, 'VALIDATION_FAILED'))
      e.fieldErrors.forEach((f) => {
        if (f.field in createSchema.shape)
          form.setError(f.field as keyof CreateForm, { message: f.message });
      });
  }, [create.error, form]);

  const errors = form.formState.errors;
  const fieldError = hasCode(
    create.error,
    'EMAIL_UNAVAILABLE',
    'WEAK_PASSWORD',
    'VALIDATION_FAILED',
  );

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        {created ? (
          <>
            <DialogHeader>
              <DialogTitle>{vi.staff.created}</DialogTitle>
              <DialogDescription>{vi.staff.createdHint}</DialogDescription>
            </DialogHeader>
            <dl className="grid grid-cols-[auto,1fr] gap-x-3 gap-y-1 text-sm">
              <dt className="text-muted-foreground">{vi.staff.columns.email}</dt>
              <dd>{created.email}</dd>
              <dt className="text-muted-foreground">{vi.staff.temporaryPassword}</dt>
              <dd className="font-mono">{form.getValues('temporaryPassword')}</dd>
            </dl>
            <DialogFooter>
              <Button onClick={() => onOpenChange(false)}>{vi.common.close}</Button>
            </DialogFooter>
          </>
        ) : (
          <form
            className="grid gap-4"
            onSubmit={form.handleSubmit((v) => create.mutate(v))}
            noValidate
          >
            <DialogHeader>
              <DialogTitle>{vi.staff.add}</DialogTitle>
            </DialogHeader>
            <Field label={vi.staff.columns.email} required error={errors.email?.message}>
              <Input type="email" autoComplete="off" {...form.register('email')} />
            </Field>
            <Field
              label={vi.staff.displayName}
              required
              error={errors.displayName?.message}
              hint={vi.staff.displayNameRule}
            >
              <Input {...form.register('displayName')} />
            </Field>
            <Field
              label={vi.staff.temporaryPassword}
              required
              error={errors.temporaryPassword?.message}
            >
              <div className="flex gap-2">
                <Input
                  autoComplete="new-password"
                  className="font-mono"
                  {...form.register('temporaryPassword')}
                />
                <Button
                  type="button"
                  variant="outline"
                  onClick={() =>
                    form.setValue('temporaryPassword', generatePassword(), { shouldValidate: true })
                  }
                >
                  <RefreshCw aria-hidden />
                  {vi.staff.generate}
                </Button>
              </div>
            </Field>
            <fieldset className="flex flex-col gap-2">
              <legend className="mb-1 text-sm font-medium">{vi.staff.rolesLabel}</legend>
              <Controller
                control={form.control}
                name="roles"
                render={({ field }) => (
                  <RoleCheckboxes idPrefix="new" value={field.value} onChange={field.onChange} />
                )}
              />
              {errors.roles && (
                <p className="text-xs font-medium text-destructive">{errors.roles.message}</p>
              )}
            </fieldset>
            {!fieldError && <ProblemAlert error={create.error} />}
            <DialogFooter>
              <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
                {vi.common.cancel}
              </Button>
              <Button type="submit" loading={create.isPending}>
                {vi.staff.add}
              </Button>
            </DialogFooter>
          </form>
        )}
      </DialogContent>
    </Dialog>
  );
}

function EditRolesDialog({ staff, onClose }: { staff: StaffView | null; onClose: () => void }) {
  const { userId, session } = useAuth();
  const [roles, setRoles] = useState<AdminRole[]>([]);
  useEffect(() => setRoles(staff?.roles ?? []), [staff]);
  const self = staff?.id === userId;
  const save = useAdminCommand({
    mutationFn: () => staffApi.setRoles(staff?.id ?? '', roles),
    invalidate: [STAFF_KEY],
    success: vi.staff.rolesSaved,
    onSuccess: () => {
      onClose();
      // Changing one's own roles ends one's own admin-web sessions.
      if (self) session.end('revoked');
    },
  });
  return (
    <Dialog
      open={!!staff}
      onOpenChange={(o) => {
        if (!o) {
          save.reset();
          onClose();
        }
      }}
    >
      <DialogContent>
        <form
          className="grid gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (roles.length) save.mutate(undefined);
          }}
        >
          <DialogHeader>
            <DialogTitle>
              {vi.staff.editRoles}: {staff?.displayName}
            </DialogTitle>
            <DialogDescription>
              {self ? vi.staff.selfRolesWarning : vi.staff.signedOutNote}
            </DialogDescription>
          </DialogHeader>
          <RoleCheckboxes idPrefix="edit" value={roles} onChange={setRoles} />
          {!roles.length && (
            <p className="text-xs font-medium text-destructive">{vi.staff.rolesRequired}</p>
          )}
          <ProblemAlert error={save.error} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              {vi.common.cancel}
            </Button>
            <Button
              type="submit"
              variant={self ? 'warning' : 'default'}
              loading={save.isPending}
              disabled={!roles.length}
            >
              {vi.common.save}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

export function StaffPage() {
  const { userId } = useAuth();
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<StaffView | null>(null);
  const [disabling, setDisabling] = useState<StaffView | null>(null);
  const [resetting, setResetting] = useState<StaffView | null>(null);

  const list = useQuery({
    queryKey: STAFF_KEY,
    queryFn: ({ signal }) => staffApi.list(signal),
    staleTime: 30_000,
  });

  const disable = useAdminCommand({
    mutationFn: (v: { id: string; reason: string }) => staffApi.disable(v.id, v.reason),
    invalidate: [STAFF_KEY],
    success: vi.staff.disabled,
    onSuccess: () => setDisabling(null),
  });
  const reset = useAdminCommand({
    mutationFn: (v: { id: string; reason: string }) =>
      staffApi.resetTotp(v.id, v.reason || undefined),
    invalidate: [STAFF_KEY],
    success: vi.staff.totpReset,
    onSuccess: () => setResetting(null),
  });

  const columns: Column<StaffView>[] = [
    {
      key: 'name',
      header: vi.staff.columns.name,
      cell: (s) => (
        <span className="font-medium">
          {s.displayName}
          {s.id === userId && (
            <Badge tone="info" className="ml-1">
              {vi.staff.you}
            </Badge>
          )}
        </span>
      ),
    },
    { key: 'email', header: vi.staff.columns.email, cell: (s) => s.email },
    { key: 'roles', header: vi.staff.columns.roles, cell: (s) => <RoleChips roles={s.roles} /> },
    {
      key: 'status',
      header: vi.staff.columns.status,
      cell: (s) => <StaffStatusBadge status={s.status} />,
    },
    {
      key: 'totp',
      header: vi.staff.columns.totp,
      hideOnMobile: true,
      cell: (s) => (s.totpEnrolled ? vi.common.yes : vi.common.no),
    },
    {
      key: 'mustChange',
      header: vi.staff.columns.mustChange,
      hideOnMobile: true,
      cell: (s) => (s.passwordChangeRequired ? vi.common.yes : vi.common.no),
    },
    {
      key: 'created',
      header: vi.staff.columns.createdAt,
      hideOnMobile: true,
      cell: (s) => <DateTime value={s.createdAt} />,
    },
    {
      key: 'actions',
      header: <span className="sr-only">{vi.common.actions}</span>,
      cell: (s) =>
        s.status === 'ACTIVE' ? (
          <div className="flex flex-wrap gap-1">
            <Button
              size="sm"
              variant="ghost"
              onClick={() => setEditing(s)}
              aria-label={`${vi.staff.editRoles} ${s.displayName}`}
            >
              <Pencil aria-hidden />
              <span className="hidden xl:inline">{vi.staff.editRoles}</span>
            </Button>
            <Button
              size="sm"
              variant="ghost"
              onClick={() => setResetting(s)}
              aria-label={`${vi.staff.resetTotp} ${s.displayName}`}
            >
              <KeyRound aria-hidden />
              <span className="hidden xl:inline">{vi.staff.resetTotp}</span>
            </Button>
            {s.id !== userId && (
              <Button
                size="sm"
                variant="ghost"
                className="text-destructive"
                onClick={() => setDisabling(s)}
                aria-label={`${vi.staff.disable} ${s.displayName}`}
              >
                <UserX aria-hidden />
                <span className="hidden xl:inline">{vi.staff.disable}</span>
              </Button>
            )}
          </div>
        ) : null,
    },
  ];

  return (
    <div>
      <PageHeader
        title={vi.staff.title}
        actions={<Button onClick={() => setAdding(true)}>{vi.staff.add}</Button>}
      />
      <DataTable
        caption={vi.staff.title}
        columns={columns}
        rows={list.data}
        rowKey={(s) => s.id ?? ''}
        isLoading={list.isLoading}
        error={list.error}
        onRetry={() => void list.refetch()}
      />
      <CreateStaffDialog open={adding} onOpenChange={setAdding} />
      <EditRolesDialog staff={editing} onClose={() => setEditing(null)} />
      <ReasonDialog
        open={!!disabling}
        onOpenChange={(o) => {
          if (!o) {
            setDisabling(null);
            disable.reset();
          }
        }}
        title={`${vi.staff.disable}: ${disabling?.displayName ?? ''}`}
        description={vi.staff.disableHint}
        confirmLabel={vi.staff.disable}
        variant="destructive"
        pending={disable.isPending}
        error={disable.error}
        onSubmit={(reason) => disabling?.id && disable.mutate({ id: disabling.id, reason })}
      />
      <ReasonDialog
        open={!!resetting}
        onOpenChange={(o) => {
          if (!o) {
            setResetting(null);
            reset.reset();
          }
        }}
        title={`${vi.staff.resetTotp}: ${resetting?.displayName ?? ''}`}
        description={`${vi.staff.resetTotpHint} ${vi.staff.signedOutNote}`}
        confirmLabel={vi.staff.resetTotp}
        required={false}
        pending={reset.isPending}
        error={reset.error}
        onSubmit={(reason) => resetting?.id && reset.mutate({ id: resetting.id, reason })}
      />
    </div>
  );
}
