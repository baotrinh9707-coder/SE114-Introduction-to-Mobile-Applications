# Nearby Admin Console (admin-web)

The web console for Nearby staff (R1, `UC-21`…`UC-27`, FR-AD-01…03): sign-in with TOTP, statistics,
report queue, User 360, sanctions and appeals, disputes with two-person money approval, finance
operations, audit log and staff accounts.

The design is in `docs/plans/admin-web-ui-plan.md`, the API contract in `docs/api/admin-api.md`,
`docs/api/moderation-api.md`, `docs/api/payment-api.md` (FP10) and `docs/api/openapi.yml`.

## Stack

React 18 · TypeScript (strict) · Vite · React Router 6 · TanStack Query 5 · Tailwind + shadcn-style
components (Radix) · react-hook-form + zod · recharts · date-fns (`vi`) · Vitest + Testing Library + MSW.

## Run locally

Requirements: Node 20+ and the backend of this repository (the Spring Boot app at the repository root, `.\gradlew.bat bootRun`; see `docs/setup-local.md`) on `http://localhost:8080`.

```powershell
cd admin-web
npm install
Copy-Item .env.example .env
npm run dev
```

The console opens on <http://localhost:5173> (the port is fixed: it is the backend's default CORS origin).

### Backend settings the console needs

| Variable                                           | Why                                                                                                                         |
| -------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| `ADMIN_TOTP_AES_KEY`                               | Base64 of 32 bytes (`openssl rand -base64 32`). Without it every admin sign-in answers `503 TOTP_UNAVAILABLE`.              |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`                    | Create the first Super Admin on startup. The first sign-in then walks through TOTP enrollment and a forced password change. |
| `CORS_ALLOWED_ORIGINS`                             | Defaults to `http://localhost:5173`. Set it to the console's origin in other environments.                                  |
| `ADMIN_IDLE_TIMEOUT`, `ADMIN_SESSION_MAX_DURATION` | 30 min and 8 h by default. Keep `VITE_IDLE_TIMEOUT_MINUTES` equal to the idle timeout.                                      |

### Console environment (`.env`)

| Variable                    | Example                      | Meaning                                                                                  |
| --------------------------- | ---------------------------- | ---------------------------------------------------------------------------------------- |
| `VITE_API_BASE_URL`         | `http://localhost:8080`      | Backend origin, without `/api/v1`. Every call goes to `${VITE_API_BASE_URL}/api/v1/...`. |
| `VITE_APP_ENV`              | `LOCAL` / `STAGING` / `PROD` | Shows a coloured banner outside PROD.                                                    |
| `VITE_IDLE_TIMEOUT_MINUTES` | `30`                         | Idle time before the console signs out.                                                  |

Types are generated from the contract: `npm run api:types` rewrites `src/api/schema.ts` from
`../docs/api/openapi.yml`. Run it after every contract change.

## Scripts

| Command             | What it does                                              |
| ------------------- | --------------------------------------------------------- |
| `npm run dev`       | Dev server on port 5173                                   |
| `npm run build`     | Type-check, then production build into `dist/`            |
| `npm run typecheck` | TypeScript only                                           |
| `npm run lint`      | ESLint                                                    |
| `npm test`          | Vitest: unit tests and MSW flow tests (no backend needed) |
| `npm run format`    | Prettier                                                  |

## Layout

```
src/
  api/        HTTP client, problem+json errors, idempotency keys, generated schema
  auth/       session manager (tokens, refresh, idle), JWT claims, permission matrix, guards
  app/        router, shell, navigation, providers
  components/ UI primitives and shared pieces (DataTable, dialogs, status badges, JSON diff)
  features/   one folder per screen: login (W01), dashboard (W02), reports (W03), users (W05),
              sanctions + appeals (W06), disputes (W07), finance (W08), audit (W15), staff (W16)
  i18n/vi.ts  every Vietnamese string, including the message for each error code
  lib/        formatting (VND, phone, Asia/Ho_Chi_Minh times), env, hooks
  test/       MSW server, helpers, unit/ and flows/ tests
```

## Security rules the code follows

- The access token lives in memory only; the refresh token in `sessionStorage` (per tab, gone on close).
  Nothing goes to `localStorage` except the theme. Tokens never appear in URLs or logs.
- One refresh at a time (single flight), and only when the user was active: an idle console is signed
  out after 30 minutes, any console after 8 hours, with a warning 2 minutes before.
- Every screen and button is gated by the permission matrix of `admin-api.md`; the server stays the
  authority (403 shows the forbidden page).
- Commands send `version` (optimistic locking). A conflict reloads the item and keeps the dialog input.
- Finance commands send one `Idempotency-Key` per dialog, reused on retry.
- User 360 and dispute transcripts are audited reads: they load only on an explicit action and are never
  refetched in the background.
- User content is rendered as text only. Bank account numbers are always masked (`•••• 6789`).

## Deploy

`npm run build` produces a static site in `dist/`. Serve it with any static server that falls back to
`index.html`, for example Nginx:

```nginx
server {
  listen 443 ssl;
  server_name admin.example.com;
  root /usr/share/nginx/html;

  location / {
    try_files $uri /index.html;
  }
  location /assets/ {
    add_header Cache-Control "public, max-age=31536000, immutable";
  }

  add_header Content-Security-Policy "default-src 'self'; script-src 'self' 'sha256-<hash of the theme script in index.html>'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob: https:; connect-src 'self' https://api.example.com https://<upload bucket host>; frame-ancestors 'none'; base-uri 'none'; form-action 'self'" always;
  add_header X-Content-Type-Options nosniff always;
  add_header Referrer-Policy no-referrer always;
}
```

Build with `VITE_API_BASE_URL` set to the backend origin, and add the console's origin to the backend's
`CORS_ALLOWED_ORIGINS`. The backend can also restrict `/api/v1/admin/**` to an IP allowlist.
