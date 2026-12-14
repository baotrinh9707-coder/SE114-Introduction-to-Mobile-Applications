# Environment configuration guide

Every setting the backend, the deployment and the Admin Console read from the environment, where it goes, its default, and how to fill it safely. Source of truth for names and defaults: `src/main/resources/application.yml` (the `${NAME:default}` placeholders), `compose.yaml`, `deploy/docker-compose.yml`. Templates: [`.env.example`](../.env.example) (local) and [`deploy/.env.example`](../deploy/.env.example) (production). How to set up and test each technology: [`setup-local.md`](setup-local.md).

## 1. Where the values come from

| Run | File | Read by |
|---|---|---|
| Local `./gradlew bootRun` | `.env` in the repository root (copy of `.env.example`, gitignored) | The app itself (`spring.config.import: optional:file:.env[.properties]`); `compose.yaml` (containers started by Spring Boot's Docker Compose support) |
| Local `java -jar` | Same `.env`, read from the working folder; or real environment variables | The app |
| Tests (`./gradlew build`) | Nothing: `@IntegrationTest` sets test-only keys and Testcontainers supplies the services | — |
| Production | `deploy/.env` (copy of `deploy/.env.example`, gitignored, mode 600) | `docker compose` substitutes it into `deploy/docker-compose.yml`, which passes each value to the containers by name |
| Admin Console (web) | `.env.local` of the web project | Vite at build time (`VITE_*` only) |

Precedence (Spring Boot): command-line `--key=value` > real environment variables > `.env` > `application.yml` defaults. A real environment variable therefore overrides a line of `.env`, which is how a one-off run can use throwaway keys without editing `.env`.

Rules:

- **Never commit** `.env`, `deploy/.env`, `deploy/secrets/*`. Never paste a production secret into an issue, a chat, a log or a Postman environment that is shared.
- **Different secrets per environment.** The defaults in `application.yml` are for local use only; production fails fast on the ones that matter (table column "Prod").
- Generate secrets with the commands of section 4, not by hand.
- After changing `deploy/.env`: `docker compose up -d app-1 app-2 worker` (containers read the environment only at start).

## 2. Backend variables

"Prod" column: **req** = the stack does not work or does not start without it; **set** = has a default that is wrong for production; **opt** = optional; **local** = local or sandbox only, never in production.

### 2.1 Runtime and server

| Variable | Default | Prod | Meaning |
|---|---|---|---|
| `SERVER_PORT` | `8080` | opt | HTTP port inside the container |
| `APP_RUNTIME_ROLES` | `api,realtime,worker` | set per service | ADR-12; scheduled jobs only with `worker` ([setup §13](setup-local.md)). Set in `deploy/docker-compose.yml` per container, not in `deploy/.env` |
| `SCHEDULER_LOCK_AT_LEAST_FOR` | `PT20S` | opt | ShedLock minimum hold of a finished job ([setup §12](setup-local.md)); never 0 with several instances |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | **set** | Comma-separated origins of the Admin Console. Production: `https://admin.<domain>`; empty = no cross-origin access |
| `IDEMPOTENCY_TTL` | `24h` | opt | How long `Idempotency-Key` responses are replayed |

### 2.2 Database (PostgreSQL + PostGIS)

| Variable | Default | Prod | Meaning |
|---|---|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | `nearby` / `nearby` / `nearby` | **req** (password) | Container credentials; the app derives its connection from them |
| `POSTGRES_PORT` | `5433` | local | Host port of the local container |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | built from the above | opt | Override the connection (production compose sets them) |
| `DB_POOL_SIZE` | `10` | opt | Hikari pool per instance; 3 instances × 10 must stay under `max_connections` |
| `DB_READ_URL`, `DB_READ_USERNAME`, `DB_READ_PASSWORD`, `DB_READ_POOL_SIZE`, `DB_READ_CONNECTION_TIMEOUT` | empty (= primary), primary's user/password, `10`, `2s` | opt | Read replica for read-only transactions (FR-DC-12) |

### 2.3 Redis, RabbitMQ, MinIO

| Variable | Default | Prod | Meaning |
|---|---|---|---|
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | set by compose | — |
| `REDIS_PASSWORD` | empty | **req** | `requirepass` of the production Redis |
| `WS_RELAY_ENABLED` | `true` | `true` | STOMP relay through RabbitMQ (chat across replicas, ADR-13). `false` = in-memory broker, single instance only |
| `RABBITMQ_HOST`, `RABBITMQ_STOMP_PORT`, `RABBITMQ_VHOST` | `localhost`, `61613`, `/` | set by compose | — |
| `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | `nearby` / `nearby-secret` | **req** | Broker account |
| `MINIO_ENDPOINT` | `http://localhost:9000` | set by compose | Internal S3 endpoint |
| `MINIO_PUBLIC_ENDPOINT` | = `MINIO_ENDPOINT` | **req** | Host the phone and the browser reach (`https://<STORAGE_DOMAIN>`); part of every presigned URL signature. Android emulator locally: `http://10.0.2.2:9000` |
| `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY` (`MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` in deploy) | `nearby` / `nearby-secret` | **req** | S3 credentials |
| `MINIO_BUCKET`, `MINIO_REGION`, `MINIO_PRESIGN_TTL` | `nearby-images`, `us-east-1`, `10m` | opt | SRS: presigned URLs expire after 10 minutes |

### 2.4 Security and identity

| Variable | Default | Prod | Meaning |
|---|---|---|---|
| `JWT_SECRET` | dev value | **req** | HS256 key, ≥ 32 bytes, start fails otherwise. Rotating it signs everyone out |
| `JWT_ISSUER`, `JWT_ACCESS_TTL`, `JWT_REFRESH_TTL` | `nearby-backend`, `15m`, `30d` | opt | Token claims and lifetimes (SRS values) |
| `OTP_HASH_SECRET` | dev value | **req** | HMAC key for stored OTP hashes, ≥ 32 bytes |
| `SMS_OTP_TEMPLATE` | `{code}` text | **req** (eSMS) | Must contain `{code}` and match the template registered with eSMS |
| `EMAIL_VERIFICATION_URL`, `PASSWORD_RESET_URL` | `nearby://verify-email`, `nearby://reset-password` | set | Links in e-mails |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_DISPLAY_NAME` | empty, empty, `Nearby Admin` | first start | Bootstrap SUPER_ADMIN, created once when no account has the email (worker container only in production). Remove the password from `deploy/.env` after the first sign-in |
| `ADMIN_TOTP_AES_KEY` | empty | **req** | base64 of 32 bytes; encrypts staff TOTP seeds. Empty = admin sign-in answers `503 TOTP_UNAVAILABLE`; malformed = start fails. **Losing it locks every staff account out** ([setup §11](setup-local.md)) |
| `ADMIN_TOTP_ISSUER` | `Nearby Admin` | opt | Name shown in the authenticator app |
| `ADMIN_SESSION_MAX_DURATION`, `ADMIN_IDLE_TIMEOUT` | `8h`, `30m` | keep | FR-AD-01 values; shorten only for a manual test |
| `ADMIN_ALLOWED_CIDRS` | empty (all) | recommended | Comma-separated CIDRs allowed on `/api/v1/admin/**` (office or VPN) |

### 2.5 SMS, e-mail, push

| Variable | Default | Prod | Meaning |
|---|---|---|---|
| `SMS_PROVIDER` | `log` | **`esms`** | `log` writes OTP codes to the log (local only, never production) |
| `ESMS_API_KEY`, `ESMS_SECRET_KEY`, `ESMS_BRANDNAME` | empty | **req** with `esms` | Start fails when `esms` is chosen without them |
| `ESMS_SMS_TYPE`, `ESMS_SANDBOX`, `ESMS_BASE_URL`, `ESMS_TIMEOUT` | `2`, `false`, eSMS URL, `10s` | opt | `ESMS_SANDBOX=true` to test without sending |
| `MAIL_ENABLED` | `false` | opt | `false` = e-mails are logged only |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_SMTP_AUTH`, `MAIL_STARTTLS`, `MAIL_FROM` | Mailpit-friendly local values | req if enabled | SMTP with STARTTLS in production |
| `FCM_CREDENTIALS` | empty | opt | Path of the Firebase service-account JSON (`/run/secrets/fcm.json`); empty = no push, in-app notifications still work |
| `FCM_BASE_URL`, `FCM_TIMEOUT` | Google URL, `5s` | opt | — |

### 2.6 Payment

| Variable | Default | Prod | Meaning |
|---|---|---|---|
| `PAYMENT_AES_KEY` | empty | **req** | base64 of 32 bytes; encrypts payout account numbers. Losing it makes stored account numbers unreadable |
| `PAYMENT_ENABLED_PROVIDERS`, `PAYMENT_DEFAULT_PROVIDER` | `SANDBOX`, `SANDBOX` | **`VNPAY`** | The default must be enabled, otherwise the start fails. `SANDBOX` is never enabled in production |
| `PAYMENT_SANDBOX_SECRET`, `PAYMENT_SANDBOX_PAY_URL` | local values | local | In-process sandbox provider |
| `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET` | empty | **req** with VNPAY | Start fails when VNPAY is enabled without them |
| `VNPAY_PAY_URL`, `VNPAY_API_URL` | sandbox URLs | set | Switch to the production URLs VNPAY gives at go-live |
| `VNPAY_RETURN_URL` | `nearby://payment-result` | opt | Deep link back to the app |
| `VNPAY_SERVER_IP` | `127.0.0.1` | **set** | Public IP of the server, sent to VNPAY |
| `VNPAY_ALLOWED_IPS` | empty (all) | recommended | IPN source IPs VNPAY publishes |
| `VNPAY_TIMEOUT`, `VNPAY_ACCEPT_NEW_PAYMENTS` | `10s`, `true` | opt | `false` stops new Safe Payments (kill switch) while IPNs and refunds keep working |

### 2.7 Deployment only (`deploy/.env`)

| Variable | Meaning |
|---|---|
| `API_DOMAIN`, `STORAGE_DOMAIN` | Nginx server names (REST + `/ws`; MinIO) and certificate names |
| `APP_IMAGE` | Image tag to run (`ghcr.io/...:<git sha>`); pin a tag, not `latest` |
| `GRAFANA_ADMIN_USER`, `GRAFANA_ADMIN_PASSWORD` | Grafana login (`https://API_DOMAIN/grafana/`); locally `admin`/`admin` with `GRAFANA_PORT=3000` (monitoring profile, setup §6.2) |

## 3. Admin Console (web) variables

The console is a static SPA ([`plans/admin-web-ui-plan.md`](plans/admin-web-ui-plan.md)). Vite inlines `VITE_*` values at build time, so **never put a secret in them**: everything in the bundle is public.

| Variable | Local | Production | Meaning |
|---|---|---|---|
| `VITE_API_BASE_URL` | `http://localhost:8080` | `https://<API_DOMAIN>` | Backend origin; paths add `/api/v1` |
| `VITE_APP_ENV` | `local` | `production` | Banner colour and label ("LOCAL", "STAGING"), so staff never confuse environments |
| `VITE_IDLE_TIMEOUT_MINUTES` | `30` | `30` | Must equal `ADMIN_IDLE_TIMEOUT` (client-side warning only; the server enforces it) |
| `VITE_SENTRY_DSN` (optional) | empty | optional | Error reporting; scrub tokens and TOTP codes |

The backend must list the console origin in `CORS_ALLOWED_ORIGINS`, and `ADMIN_ALLOWED_CIDRS` must include the staff's network.

## 4. Generating secrets

```sh
openssl rand -base64 32        # ADMIN_TOTP_AES_KEY, PAYMENT_AES_KEY (exactly 32 bytes once decoded)
openssl rand -base64 48        # JWT_SECRET, OTP_HASH_SECRET (≥ 32 bytes)
openssl rand -hex 24           # POSTGRES_PASSWORD, REDIS_PASSWORD, RABBITMQ_PASSWORD, MINIO_ROOT_PASSWORD, GRAFANA_ADMIN_PASSWORD
```

Without OpenSSL: `python -c "import os,base64;print(base64.b64encode(os.urandom(32)).decode())"`.

Keep the two AES keys and `JWT_SECRET` in the team's secret store as well as in `deploy/.env`: the AES keys cannot be recovered from the database.

## 5. Checklists

### First local run

1. `cp .env.example .env`.
2. Fill `ADMIN_TOTP_AES_KEY` and `PAYMENT_AES_KEY` (section 4) and keep `PAYMENT_ENABLED_PROVIDERS=SANDBOX`, `PAYMENT_DEFAULT_PROVIDER=SANDBOX`, `PAYMENT_SANDBOX_SECRET=local-sandbox-callback-secret`. Without them the admin sign-in answers 503 and payment account numbers cannot be saved.
3. Optional: `ADMIN_EMAIL` / `ADMIN_PASSWORD` for the first staff account; `FCM_CREDENTIALS` for real push; `SMS_PROVIDER=esms` with sandbox credentials.
4. `./gradlew bootRun`. Docker Desktop must run (PostGIS on 5433, Redis, MinIO, RabbitMQ come from `compose.yaml`).

A `.env` copied before 2026-12-02 lacks the Admin Console and Payment blocks: compare it with `.env.example` (`diff <(grep -o '^[A-Z_]*=' .env | sort) <(grep -o '^[A-Z_]*=' .env.example | sort)` in Git Bash) and add the missing lines.

### Production go-live

- [ ] Every **req** row of section 2 set; all secrets generated with section 4 and different from staging.
- [ ] `SMS_PROVIDER=esms`, `ESMS_SANDBOX=false`, template registered.
- [ ] `PAYMENT_ENABLED_PROVIDERS=VNPAY`, production VNPAY URLs, `VNPAY_SERVER_IP`, `VNPAY_ALLOWED_IPS`.
- [ ] `CORS_ALLOWED_ORIGINS` = the console origin only; `ADMIN_ALLOWED_CIDRS` = staff networks.
- [ ] `MINIO_PUBLIC_ENDPOINT=https://<STORAGE_DOMAIN>`; TLS certificates issued (deploy/README "TLS").
- [ ] `APP_IMAGE` pinned to a tag; `docker compose config --quiet` exits 0.
- [ ] After the first admin sign-in: remove `ADMIN_PASSWORD` from `deploy/.env`.
- [ ] Secrets copied to the team's secret store; `deploy/.env` is mode 600 and owned by the deploy user.

## 6. Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Start fails: `app.security.jwt.secret must be at least 32 bytes` | `JWT_SECRET` empty or short | Section 4 |
| Start fails: `PAYMENT_AES_KEY must be base64 of 32 bytes` | Wrong length or not base64 | `openssl rand -base64 32` |
| Start fails mentioning the default payment provider | `PAYMENT_DEFAULT_PROVIDER` not in `PAYMENT_ENABLED_PROVIDERS` | Make them agree |
| Start fails: `Unknown runtime role` | Typo in `APP_RUNTIME_ROLES` | `api`, `realtime`, `worker` |
| `503 TOTP_UNAVAILABLE` on admin sign-in | `ADMIN_TOTP_AES_KEY` empty | Set it and restart |
| Every staff code rejected after a deploy | `ADMIN_TOTP_AES_KEY` changed | Restore the old key ([setup §11](setup-local.md)) |
| Images upload but the phone cannot load them (`SignatureDoesNotMatch`) | `MINIO_PUBLIC_ENDPOINT` differs from the host the client uses | Use the exact public host |
| Browser: CORS error from the console | Origin missing from `CORS_ALLOWED_ORIGINS` | Add it (scheme + host + port, no trailing slash) |
| Admin calls `403 ACCESS_DENIED` for everyone | Caller IP outside `ADMIN_ALLOWED_CIDRS` | Fix the list; behind Nginx the real IP comes from `X-Forwarded-For` |
| A `.env` line seems ignored | A real environment variable with the same name wins | `env | grep NAME`; unset it |
