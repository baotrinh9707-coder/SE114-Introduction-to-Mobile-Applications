import { FileQuestion, ShieldX } from 'lucide-react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { vi } from '@/i18n/vi';

function ErrorPage({ icon, title, body }: { icon: React.ReactNode; title: string; body: string }) {
  return (
    <div className="flex flex-col items-center justify-center gap-3 py-20 text-center">
      {icon}
      <h1 className="text-xl font-semibold">{title}</h1>
      <p className="max-w-md text-muted-foreground">{body}</p>
      <Button asChild variant="outline">
        <Link to="/">{vi.errors.goHome}</Link>
      </Button>
    </div>
  );
}

export function ForbiddenPage() {
  return (
    <ErrorPage
      icon={<ShieldX className="h-10 w-10 text-destructive" aria-hidden />}
      title={vi.errors.forbiddenPage}
      body={vi.errors.forbiddenBody}
    />
  );
}

export function NotFoundPage() {
  return (
    <ErrorPage
      icon={<FileQuestion className="h-10 w-10 text-muted-foreground" aria-hidden />}
      title={vi.errors.notFoundPage}
      body={vi.errors.notFoundBody}
    />
  );
}
