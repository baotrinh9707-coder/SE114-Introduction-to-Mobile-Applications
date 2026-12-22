import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { Toaster } from 'sonner';
import { isApiError } from '@/api/errors';
import { AuthProvider } from '@/auth/AuthProvider';
import type { SessionManager } from '@/auth/session';

export function createQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 60_000,
        refetchOnWindowFocus: true,
        // 4xx answers are final: retry only network and server errors, once.
        retry: (count, e) => count < 1 && (!isApiError(e) || e.status === 0 || e.status >= 500),
      },
      mutations: { retry: false },
    },
  });
}

export function AppProviders({
  children,
  queryClient,
  session,
}: {
  children: React.ReactNode;
  queryClient: QueryClient;
  session?: SessionManager;
}) {
  return (
    <QueryClientProvider client={queryClient}>
      <AuthProvider session={session}>
        {children}
        <Toaster richColors closeButton position="top-right" toastOptions={{ duration: 6000 }} />
      </AuthProvider>
    </QueryClientProvider>
  );
}
