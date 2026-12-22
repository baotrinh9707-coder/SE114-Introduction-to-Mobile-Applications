import { z } from 'zod';

const schema = z.object({
  VITE_API_BASE_URL: z.string().url(),
  VITE_APP_ENV: z.enum(['LOCAL', 'STAGING', 'PRODUCTION']).default('LOCAL'),
  VITE_IDLE_TIMEOUT_MINUTES: z.coerce.number().int().positive().default(30),
});

const parsed = schema.safeParse(import.meta.env);
if (!parsed.success) {
  throw new Error(
    `Invalid environment: ${parsed.error.issues.map((i) => i.path.join('.')).join(', ')}. See .env.example`,
  );
}

export const env = {
  apiBaseUrl: parsed.data.VITE_API_BASE_URL.replace(/\/+$/, ''),
  appEnv: parsed.data.VITE_APP_ENV,
  idleTimeoutMs: parsed.data.VITE_IDLE_TIMEOUT_MINUTES * 60_000,
};
