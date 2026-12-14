# Local development setup

This guide takes you from a fresh clone to a running backend that the Android app can call.

## 1. Prerequisites

| Tool | Version | Notes |
|---|---|---|
| JDK | 25 | The Gradle toolchain picks up JDK 25 (IntelliJ: *File → Project Structure → SDK*). |
| Docker Desktop | 4.x or later | Must be **running** before you start the app or run tests. |
| Git | any | |
| IntelliJ IDEA | recommended | Enable *Annotation Processing* for Lombok. |

You do not need to install PostgreSQL, Redis or MinIO. They all run in Docker.

## 2. Environment variables

```sh
cp .env.example .env
```

Both Docker Compose (`compose.yaml`) and Spring Boot (`spring.config.import`) read `.env`, so you configure everything in one place. `.env` is gitignored, so **never commit it**. When you add a new variable, add it to `.env.example` too.

Key variables:

| Variable | Default | Purpose |
|---|---|---|
| `POSTGRES_PORT` | `5433` | Host port of the PostGIS container. It is not `5432`, to avoid clashing with a PostgreSQL installed directly on the machine. |
| `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | `nearby` | Database credentials inside the container. |
| `REDIS_PORT` | `6379` | Redis (cache, rate limiting, idempotency). |
| `JWT_SECRET` | dev value | HS256 signing key, at least 32 bytes. Generate one with `openssl rand -base64 48`. |
| `MINIO_ENDPOINT` | `http://localhost:9000` | Address the backend uses to reach MinIO. |
| `MINIO_PUBLIC_ENDPOINT` | `http://10.0.2.2:9000` | Host the Android app uses for presigned image URLs (see section 6). |
| `SERVER_PORT` | `8080` | API port. |
| `SMS_PROVIDER` | `log` | `log` writes the one-time code to the backend log (search for `[sms disabled]`); `esms` sends it through eSMS.vn (section 2.1). |
| `ESMS_API_KEY` / `ESMS_SECRET_KEY` / `ESMS_BRANDNAME` | empty | eSMS credentials and the registered brandname. Required when `SMS_PROVIDER=esms`; the app refuses to start without them. |
| `ESMS_SANDBOX` | `true` | `true`: eSMS checks the request but neither delivers nor charges. Set `false` to send real SMS. |
| `SMS_OTP_TEMPLATE` | Vietnamese text with `{code}` | SMS body. Must match the template registered with eSMS character for character. |
| `OTP_HASH_SECRET` | dev value | HMAC key for code hashes stored in Redis, at least 32 bytes. |
| `MAIL_ENABLED` | `false` | When `false`, verification and password reset links are written to the backend log (search for `[mail disabled]`) instead of being emailed. |
| `MAIL_HOST` / `MAIL_PORT` / `MAIL_USERNAME` / `MAIL_PASSWORD` | Gmail / `587` / empty | SMTP server and login (section 2.2). |
| `MAIL_SMTP_AUTH` / `MAIL_STARTTLS` | `true` | Required by Gmail and most providers. |
| `MAIL_FROM` | `Nearby <no-reply@nearby.local>` | Sender. With Gmail use the same address as `MAIL_USERNAME`. |
| `EMAIL_VERIFICATION_URL` / `PASSWORD_RESET_URL` | `nearby://...` | Links in account emails. The token is appended as `?token=...`. |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` | `admin@nearby.local` / `Nearby2026` | First admin account, created on startup if no account uses the email yet. |
| `WS_RELAY_ENABLED` | `true` | `true`: chat goes through the RabbitMQ STOMP relay, so two backend instances can reach each other's users. `false`: an in-memory broker, correct for one instance only (section 9.1). |
| `RABBITMQ_HOST` / `RABBITMQ_STOMP_PORT` / `RABBITMQ_USER` / `RABBITMQ_PASSWORD` / `RABBITMQ_VHOST` | `localhost` / `61613` / `nearby` / `nearby-secret` / `/` | Where the backend finds the STOMP port of RabbitMQ. |
| `RABBITMQ_AMQP_PORT` / `RABBITMQ_MANAGEMENT_PORT` | `5672` / `15672` | Host ports of the RabbitMQ container (management UI at `http://localhost:15672`). |
| `FCM_CREDENTIALS` | empty | Path of the Firebase service account JSON file. Empty: pushes are only logged and marked `SKIPPED` (section 9.2). |
| `FCM_BASE_URL` / `FCM_TIMEOUT` | `https://fcm.googleapis.com` / `5s` | FCM host (changed only by tests) and the longest one push may take. |

OTP limits (`otp.ttl_s`, `otp.max_attempts`, `otp.resend_s`, `otp.max_per_day`) and policy versions (`consent.terms_version`, `consent.privacy_version`) are runtime parameters in the `app_parameters` table, seeded by Flyway, not environment variables.

Real OS environment variables, and IntelliJ *Run Configuration* variables, always override values in `.env`.

### 2.1 Real SMS codes with eSMS.vn

Vietnamese carriers only deliver application SMS from a **registered brandname**, so every provider needs one.

1. Create an account at https://account.esms.vn and open **Quản lý API** to copy the `ApiKey` and `SecretKey`.
2. Get a brandname: register your own (for example `NEARBY`, needs legal documents and takes days to weeks), or ask eSMS support for their shared test brandname for developers.
3. Register a **customer care (CSKH) template** for that brandname, for example `{code} la ma xac minh Nearby cua ban, het han sau 5 phut. Khong chia se ma nay.` Put the same text in `SMS_OTP_TEMPLATE`. A mismatch makes eSMS answer code `146`.
4. Top up the account balance.
5. Set `SMS_PROVIDER=esms`, the three credentials and keep `ESMS_SANDBOX=true`. Call `POST /api/v1/auth/register/otp`; the log line `SMS to *********678 accepted by eSMS` means the key, brandname and template are right.
6. Set `ESMS_SANDBOX=false` and send to your own phone.

Common eSMS codes: `100` accepted, `101` wrong key, `104` brandname not found, `146` template mismatch. Any failure is answered `503 SMS_UNAVAILABLE` and does not use up the daily quota.

### 2.2 Real emails with Gmail

1. Turn on **2-Step Verification** for the Google account that sends the mail.
2. Open https://myaccount.google.com/apppasswords, create an app password named `Nearby backend` and copy the 16 characters.
3. In `.env`: `MAIL_ENABLED=true`, `MAIL_HOST=smtp.gmail.com`, `MAIL_PORT=587`, `MAIL_USERNAME=<address>@gmail.com`, `MAIL_PASSWORD=<app password>`, `MAIL_SMTP_AUTH=true`, `MAIL_STARTTLS=true`, `MAIL_FROM=Nearby <<address>@gmail.com>`.
4. Gmail allows about 500 emails per day; the backend also limits each address to 5 account emails per hour.

## 3. Run the app

### Option 1: IntelliJ

Open `NearbyBackendApplication` and click *Run*. On first start, `spring-boot-docker-compose` runs `docker compose up` for PostGIS, Redis and MinIO.

### Option 2: Terminal

```sh
./gradlew bootRun          # Windows: gradlew.bat bootRun
```

On first start, Flyway creates the schema and seeds the reference data.

### Load sample listings for database tests

Use a fresh development database for the demo. Flyway V14 rebuilds the listing tables, so back up
any existing listing data before applying that migration to a database that already contains listings.

After Flyway has run, import the optional [demo seed](../src/test/resources/db/demo/seed_demo.sql)
from the repository root. With the default Compose settings on Linux or macOS, run:

```sh
docker compose exec -T postgres psql -U nearby -d nearby -v ON_ERROR_STOP=1 --single-transaction -f - < src/test/resources/db/demo/seed_demo.sql
```

On PowerShell, pipe the file as UTF-8:

```powershell
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
Get-Content -Raw -Encoding utf8 src/test/resources/db/demo/seed_demo.sql | docker compose exec -T postgres psql -U nearby -d nearby -v ON_ERROR_STOP=1 --single-transaction -f -
```

The seed uses the `ELECTRONICS` reference category and creates two sample users, two verified areas,
and 20 listings with one image record each. Ten listings are within 1 km of latitude `10.8700`,
longitude `106.8000`. Use a registered account for login tests. The image keys are placeholders for SQL tests.

Run `./gradlew test --tests '*ListingDemoIntegrationTests'` with Docker running to verify the seed.
The test also places two demo listings on either side of 1 km and checks that the search API uses
their public locations for filtering and returns no coordinates.

### Check that the app is running

| URL | Expected result |
|---|---|
| http://localhost:8080/actuator/health | `{"status":"UP"}` |
| http://localhost:8080/swagger-ui.html | Swagger UI |
| http://localhost:8080/api/test | `{"status":"ok", ...}` |
| http://localhost:9001 | MinIO Console. Log in with `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY`. |

To browse the database with DBeaver or DataGrip, use host `localhost`, port `5433`, and `nearby` as the database, user and password.

## 4. Run the tests

```sh
./gradlew build            # tests + format check + module boundaries + coverage
./gradlew test             # tests only
./gradlew test --tests '*TokenServiceTests'
./gradlew test --tests '*ListingDemoIntegrationTests'
./gradlew format           # format code before committing
```

- Integration tests use Testcontainers with real PostGIS and Redis, so Docker must be running. Tests do not use `.env` or the `compose.yaml` containers.
- The coverage report is at `build/reports/jacoco/test/html/index.html`. The build fails if overall line coverage is under 60%, or under 80% for `domain` / `application` packages.
- The module report is at `build/spring-modulith-docs/`.
- Unformatted code fails the build. Run `./gradlew format` and build again.

## 5. Code structure

```
src/main/java/vn/edu/uit/nearby/nearby_backend/
├── identity/          Identity + Admin
├── listing/           Listing + Search
├── transaction/       Transaction
├── areaverification/  Area Verification
├── reputation/        Reputation
├── chat/              Chat + Notify
└── shared/            Shared kernel: constant, error, security, storage, websocket, ratelimit, geo, web
```

- Each module is split into `web` / `application` / `domain` / `infrastructure` layers. Only the root package is public; it holds Facade interfaces and domain events.
- `ModularityTests` fails the build when a module reaches into another module's internals.
- Coding rules live in `.claude/clean-code-skill/`.

### Constants

Shared constants live in `shared/constant/`, one class per concern, so every name says what it is:

| Class | Holds |
|---|---|
| `HeaderNames` | Custom HTTP headers, for example `IDEMPOTENCY_KEY` |
| `ApiPaths` | URL paths and security matcher patterns |
| `WebSocketDestinations` | STOMP destination prefixes |
| `SecurityConstants` | Bearer scheme, JWT claim names, authority prefix |
| `Roles` | `USER`, `ADMIN` |
| `ErrorCodes` | Problem-detail `code` values and the problem type base URI |
| `RedisKeyPrefixes` | Redis key namespaces |
| `ApiLimits` | Page sizes and header length limits |
| `GeoConstants` | `WGS84_SRID` |

Rules:

- Standard HTTP headers come from Spring's `org.springframework.http.HttpHeaders` (`AUTHORIZATION`, `CONTENT_TYPE`...). Do not redefine them.
- Add a new constant to the class of its concern, or create a new concern class. Never use a vague name such as `HEADER` or `PREFIX`.
- A value that is an internal detail of one class stays `private` in that class. Examples are the cursor encoding separator and a request attribute name.
- Values that may change at runtime belong in `app_parameters`, not in code.

## 6. Calling the API from the Android app

| Device | Base URL | `MINIO_PUBLIC_ENDPOINT` |
|---|---|---|
| Android Emulator | `http://10.0.2.2:8080` | `http://10.0.2.2:9000` |
| Physical phone on the same Wi-Fi | `http://<machine-LAN-IP>:8080` | `http://<machine-LAN-IP>:9000` |

- Inside the emulator, `localhost` is the emulator itself, not your computer.
- Android blocks plain HTTP by default. For debug builds, add a `network_security_config` that allows cleartext traffic to `10.0.2.2` or your LAN IP.
- Presigned URLs are signed for a specific host, so `MINIO_PUBLIC_ENDPOINT` must be exactly the host the phone calls. Change it in `.env` and restart the app.
- API contracts are in [docs/api/](api/). To try the account flow, import `docs/postman/nearby-identity.postman_collection.json` and `nearby-local.postman_environment.json` into Postman, then run the folders in order.
- Every API except `/api/v1/auth/**` needs `Authorization: Bearer <access-token>`. Errors follow RFC 9457 (`application/problem+json`) and include a `code` field.
- WebSocket: STOMP at `ws://<host>:8080/ws`. Send `Authorization: Bearer <token>` in the CONNECT frame.

## 6.1 Calling the API from a browser (CORS)

The admin console runs on another origin (Vite dev server `http://localhost:5173`), so the browser needs CORS. `CORS_ALLOWED_ORIGINS` (comma-separated) lists the allowed origins; the default allows `http://localhost:5173`. Tokens travel in the `Authorization` header, so credentials (cookies) stay off. The Android app is not a browser and needs no entry. Leave the variable empty to turn CORS off.

## 6.2 Monitoring (Prometheus + Grafana)

Off by default. Start the backend first (IDE or `./gradlew bootRun`), then:

```sh
docker compose --profile monitoring up -d prometheus grafana
```

| Tool | URL | Notes |
|---|---|---|
| Prometheus | http://localhost:9090 | Scrapes `host.docker.internal:8080/actuator/prometheus` every 15 s. *Status > Targets* must show `nearby-backend` as UP. Alert rules are under *Alerts* |
| Grafana | http://localhost:3000 | Login `admin` / `admin` (`GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD`). Dashboard *Nearby > Nearby backend* is provisioned automatically |

The configuration is shared with production: `deploy/prometheus/alerts.yml` (rules), `deploy/grafana/provisioning` (data source, dashboard provider) and `deploy/grafana/dashboards/nearby-backend.json`. Edit the JSON file, not the dashboard in the UI (UI changes are not saved). Stop with `docker compose --profile monitoring stop prometheus grafana`.

## 7. Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `password authentication failed for user "nearby"` | The app connected to a PostgreSQL installed on the machine (port 5432) instead of the container. | Keep `POSTGRES_PORT=5433` in `.env` and run `docker compose up -d` to recreate the container. `docker compose ps` should show `0.0.0.0:5433->5432`. |
| `Port 8080 was already in use` | Another instance is running, usually from IntelliJ. | Stop it, or set `SERVER_PORT=8081` in `.env`. |
| `Could not find a valid Docker environment` during tests | Docker Desktop is not running. | Start Docker Desktop and wait until it shows *Running*. |
| `Image storage not reachable` (WARN) | MinIO is not running. The app still starts. | `docker compose up -d minio` |
| Flyway `checksum mismatch` | A migration that already ran was edited. | Never edit an applied migration; add a new `V9__...sql` instead. To reset local dev data, run `docker compose down -v`, which deletes all local data. |
| `checkFormatMain FAILED` | Code is not formatted. | `./gradlew format` |
| Browser shows a CORS error | The page's origin is not in `CORS_ALLOWED_ORIGINS`. | Add the exact origin (scheme, host and port) and restart the app. |
| Prometheus target `nearby-backend` is DOWN | The backend is not running on port 8080 of the host. | Start the app; on Linux Docker Engine check that `host-gateway` is supported (Docker 20.10+). |
| Log shows `TCP connection failure in session _system_` or `BrokerAvailabilityEvent[available=false` | RabbitMQ is not running, or its STOMP plugin is off. | `docker compose up -d rabbitmq`, then `docker compose exec rabbitmq rabbitmq-plugins list -e` must show `rabbitmq_stomp`. Without RabbitMQ set `WS_RELAY_ENABLED=false`. |
| A user on instance B never receives a message sent on instance A | Instance A or B runs with `WS_RELAY_ENABLED=false`. | Set it to `true` on every instance. |
| Log shows `FCM refused the push with status 401` or `403` | The service account is for another Firebase project, or the Firebase Cloud Messaging API is off. | Download a new key from the right project and enable *Firebase Cloud Messaging API* in Google Cloud. |
| Notifications show `push_status = SKIPPED` | `FCM_CREDENTIALS` is empty, the user has no device token, the category is switched off, or it is quiet hours. | Section 9.2. |

## 8. Useful Docker commands

```sh
docker compose ps                 # container status
docker compose logs -f postgres   # follow logs
docker compose down               # stop, keep data
docker compose down -v            # stop and DELETE local data
```

## 9. RabbitMQ (chat relay) and Firebase (push)

Every new technology the backend needs gets a manual setup and a manual test here, written so that a new developer can do both without asking anyone. Each section says what it is for, how to set it up, how to test it by hand, what a good result looks like, and what was really run.

### 9.1 RabbitMQ: the chat STOMP relay (FR-CH-02, NFR-20, ADR-13)

**What it is for.** Chat messages travel over STOMP. With two backend instances, a message sent on instance A must reach a user connected to instance B. RabbitMQ with its STOMP plugin is the broker both instances share. Tests that run one instance use an in-memory broker instead.

**Setup.**

1. `docker compose up -d rabbitmq` (it starts with the other services when you run the app from IntelliJ or `./gradlew bootRun`). The compose file enables the `rabbitmq_stomp` plugin and creates the user `nearby` / `nearby-secret`.
2. Keep `WS_RELAY_ENABLED=true` (the default). Nothing else to configure locally.
3. For production put the host, port and credentials in `RABBITMQ_*`; the backend needs the **STOMP** port (61613), not AMQP (5672).

**Manual test.**

```sh
docker compose ps rabbitmq                                    # State: running
docker compose exec rabbitmq rabbitmq-plugins list -e         # a line starts with [E*] and ends with rabbitmq_stomp
(echo > /dev/tcp/localhost/61613) && echo "STOMP port is open"  # Git Bash
./gradlew bootRun
```

In the backend log expect, in this order: `StompBrokerRelayMessageHandler : Started.`, then `"System" session connected.`, then `BrokerAvailabilityEvent[available=true`. Open `http://localhost:15672` (user `nearby`, password `nearby-secret`) and under *Connections* a connection from the backend appears. To prove it across instances, start a second instance on another port (`SERVER_PORT=8081 ./gradlew bootRun` in another terminal), connect two STOMP clients (one to each port) and send a message from one: the other receives it. The automated version of this test is `ChatRelayIntegrationTests` (two instances and a real RabbitMQ container).

**Verified.** The compose service, the plugin list, the open STOMP port and the relay connecting from `bootRun` were run on 2026-11-23. The two-instance test passes in CI. Not run by hand: two `bootRun` instances side by side.

### 9.2 Firebase Cloud Messaging: real push (FR-NT-02)

**What it is for.** When a user has no open socket, a message or event becomes a push on their phone. FCM HTTP v1 sends it. With no credentials the backend still creates the in-app notification and marks the push `SKIPPED`.

**Setup.**

1. In the [Firebase console](https://console.firebase.google.com) create a project (or use the Android team's), and add the Android app (its package name must match).
2. *Project settings → Service accounts → Generate new private key* gives a JSON file. Keep it **outside the repository** (for example `D:/secrets/nearby-fcm.json`); never commit it.
3. In `.env` set `FCM_CREDENTIALS=D:/secrets/nearby-fcm.json` and restart the backend. The project id is read from the file.
4. In Google Cloud, for the same project, check that *Firebase Cloud Messaging API* is enabled.
5. The Android app puts `google-services.json` of the same project in its module and calls `PUT /api/v1/devices/{deviceId}` with the token after login (see `docs/api/chat-api.md`, flow FC8).

**Manual test.**

1. Log in as user A on the phone (or register through the API) and register the device token: `PUT /api/v1/devices/{deviceId}` with `{"fcmToken": "<real token>", "platform": "ANDROID"}`.
2. Make sure A has no open socket (close the app or the STOMP client).
3. Cause an event for A: another user sends A a chat message, or register a new account and use *its* phone (the welcome notification is a push too).
4. The phone shows the push; tapping it opens the `deepLink`. In the database:

```sh
docker compose exec postgres psql -U nearby -d nearby -c "select type, push_status, pushed_at from notifications order by created_at desc limit 5"
```

Expect `push_status = SENT` for the push. Other values: `SKIPPED` (no credentials, no token, category off, quiet hours), `FAILED` (FCM refused or timed out; see the backend log line `FCM`), `PENDING` (only for a moment).

5. Dead tokens: register a made-up token such as `fake-token`; the first push to it makes FCM answer 404 or 400 and the row in `device_tokens` is deleted. The in-app notification stays.

**Verified.** Without credentials (`FCM_CREDENTIALS` empty) the flow was run on 2026-11-23 against the running backend: registering an account created the welcome notification, `GET /users/me/badges` showed `notificationUnread: 1`, and `PUT /devices/{id}` stored a token. A real push to a real phone was **not** run, because it needs a Firebase project and a device; the FCM calls are covered against a stub server by `FcmPushGatewayTests`.

For production deployment, see [deploy/README.md](../deploy/README.md).

## 10. Payment: account number key, VNPAY sandbox, local callbacks

The payment module (SRS 3.7, contract `docs/api/payment-api.md`) needs one secret to start saving payout accounts and, for a real Safe Payment, a provider account and a public HTTPS address for its callbacks. Without any of them the app still starts: CASH and VietQR work, Safe Payment uses the in-process `SANDBOX` provider, and saving a payout account answers `503 PAYOUT_ACCOUNT_UNAVAILABLE`.

### 10.1 Account number key `PAYMENT_AES_KEY` (FR-PM-02, NFR-14)

**What it is for.** The seller's bank account number is stored encrypted with AES-256-GCM (random 12-byte IV in front of the cipher text, `payout_accounts.account_number_enc`). Only the last four digits are ever shown (`•••• 6789`), never in a response, a log line or the payout CSV.

**Setup.**

1. Generate a key in Git Bash: `openssl rand -base64 32` (44 characters ending in `=`).
2. Put it in `.env`: `PAYMENT_AES_KEY=<the key>` and restart the backend. Never commit it.
3. Production: generate a **different** key, put it in `deploy/.env` and in the team's secret store. Losing the key makes every stored account number unreadable (sellers must enter them again); there is no key rotation in R1.

**Manual test.**

1. Log in, then save an account (the password is the account password, FR-PM-02 re-authentication):

```sh
curl -s -X PUT http://localhost:8080/api/v1/users/me/payout-account -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"bankBin":"970436","accountNumber":"0123456789","accountHolderName":"Nguyen Van A","password":"<password>"}'
```

   Expect `200` with `"maskedAccountNumber":"•••• 6789"`, `"accountHolderName":"NGUYEN VAN A"` and `payoutLockedUntil` 24 hours ahead.
2. `docker compose exec postgres psql -U nearby -d nearby -c "select account_last4, length(account_number_enc) from payout_accounts"` shows `6789` and 38 bytes (12 IV + 10 digits + 16 tag), never the number.
3. Search the backend log for `0123456789`: no line contains it.

**Troubleshooting.**

| Symptom | Cause | Fix |
|---|---|---|
| `503 PAYOUT_ACCOUNT_UNAVAILABLE` | `PAYMENT_AES_KEY` empty | Set it and restart |
| The app does not start: `PAYMENT_AES_KEY must be base64 of 32 bytes` | Wrong length or not base64 | Generate it again with `openssl rand -base64 32` |
| Old accounts fail to decrypt after a key change | The key changed | Put the old key back; the sellers re-enter their accounts otherwise |

### 10.2 VNPAY sandbox (priority 1, SRS `tab:providers`, ADR-15)

**What it is for.** Safe Payment (FR-PM-04): the buyer pays price + 2 % on VNPAY's page, VNPAY tells the backend through the IPN (FR-PM-05), the platform records the held money in the ledger, and refunds go back through VNPAY's refund API (FR-PM-08).

**Setup.**

1. Open `https://sandbox.vnpayment.vn/devreg/` (test merchant registration). Fill the website name, the website address (the tunnel address of step 4 is fine), your email and a password. No company papers are asked.
2. The VNPAY email gives the **terminal code** (`vnp_TmnCode`), the **hash secret** (`vnp_HashSecret`), the sandbox payment URL, the merchant portal login and the test cards. Keep the secret out of git.
3. In `.env`:

```
PAYMENT_ENABLED_PROVIDERS=SANDBOX,VNPAY
PAYMENT_DEFAULT_PROVIDER=VNPAY
VNPAY_TMN_CODE=<from the email>
VNPAY_HASH_SECRET=<from the email>
VNPAY_PAY_URL=https://sandbox.vnpayment.vn/paymentv2/vpcpay.html
VNPAY_API_URL=https://sandbox.vnpayment.vn/merchant_webapi/api/transaction
VNPAY_RETURN_URL=<the app deep link, or https://<tunnel>/ for a browser test>
VNPAY_SERVER_IP=<your public IP, for querydr and refund>
```

   With `VNPAY` enabled and the code or secret empty the app refuses to start and names the missing variable.
4. Start a tunnel to the local backend (VNPAY cannot reach `localhost` and requires HTTPS for the IPN): `cloudflared tunnel --url http://localhost:8080` (free, no account) or `ngrok http 8080`; copy the `https://...` address.
5. In the sandbox merchant portal, terminal settings, set the **IPN URL** to `https://<tunnel>/api/v1/payments/webhooks/vnpay`.

**Manual test** (expected results after each step).

1. Create an ACCEPTED transaction of 500 000 VND (offer and accept, `docs/api/transaction-api.md`), choose `SAFE_PAYMENT` (`PUT /transactions/{id}/payment-method`) and start it: `POST /transactions/{id}/payments/safe` with an `Idempotency-Key`. Expect `201` with `"provider":"VNPAY"`, `"total":510000` and a `paymentUrl` on `sandbox.vnpayment.vn`.
2. Open the URL in a browser and pay with a test card from the email.
3. The backend log shows `Payment callback VNPAY ... APPLIED`; `select provider, processing_result from payment_webhook_events order by received_at desc limit 3` has one `APPLIED` row; `GET /payments/{id}` shows `SUCCEEDED_HELD`.
4. `select journal_id, sum(debit) - sum(credit) from ledger_entries group by journal_id` returns 0 for every journal; the CAPTURE journal is `GATEWAY_CLEARING 510000 / ESCROW_LIABILITY 510000`.
5. Replay the IPN with curl (copy the query string of the stored row): `curl -s "https://<tunnel>/api/v1/payments/webhooks/vnpay?<query>"` answers `{"RspCode":"02",...}` (already confirmed), a new `DUPLICATE` row appears, nothing else changes. Change one digit of `vnp_Amount` and send it again: answer `{"RspCode":"97",...}`, a `REJECTED` row, nothing changes.
6. Cancel the transaction (`POST /transactions/{id}/cancel`): the payment goes `REFUND_PENDING`, the log shows the refund call, then `REFUNDED`, and the ledger has the `REFUND_REQUEST` and `REFUND_SETTLE` journals.

**Troubleshooting.**

| Symptom | Cause | Fix |
|---|---|---|
| A real IPN answers `97` | The hash input differs: URL-encoding of the values, the sort order, or the secret | Compare `vnp_SecureHash` with the one computed from the stored `raw_payload`; check `VNPAY_HASH_SECRET` |
| IPN answers `01` | `vnp_TxnRef` is not one of our payment codes (another terminal, or the payment was made on another database) | Pay again from a payment created by this backend |
| No IPN at all | Wrong IPN URL in the portal, or the tunnel is down | Open `https://<tunnel>/actuator/health`; fix the portal URL |
| `503 GATEWAY_UNAVAILABLE` on querydr or refund | VNPAY timeout or `VNPAY_API_URL` wrong | The jobs retry; check the URL |

### 10.3 Without a provider account: the SANDBOX provider

`SANDBOX` (enabled by default locally, never in production) answers like a provider without leaving the machine: the `paymentUrl` is a placeholder, nothing is paid, and you play the provider's part by sending the callback yourself, signed with `PAYMENT_SANDBOX_SECRET` (HMAC-SHA256 of the raw body, hex):

```sh
BODY='{"orderId":"<gatewayOrderId from GET /payments/{id}>","transactionNo":"SBX-1","amount":510000,"status":"PAID"}'
SIG=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac "local-sandbox-callback-secret" | sed 's/^.* //')
curl -s -X POST http://localhost:8080/api/v1/payments/webhooks/sandbox -H "Content-Type: application/json" \
  -H "X-Sandbox-Signature: $SIG" -d "$BODY"
```

Expect `{"result":"APPLIED"}` and the payment `SUCCEEDED_HELD`; the same command again answers `{"result":"DUPLICATE"}`; a wrong signature answers `401` with `{"result":"REJECTED"}`. `"status":"FAILED"` marks the payment FAILED. Refunds through SANDBOX complete at once.

### 10.4 VietQR (FR-PM-03)

Scan the QR of `POST /transactions/{id}/payments/vietqr` (render `qrPayload` as a QR code, for example with any online QR generator or `qrencode -t ansiutf8 "<qrPayload>"`) with two Vietnamese banking apps (FR-PM-03 acceptance): both must fill the bank, the account, the amount and the memo `HL-<code>`. No money needs to move: cancel in the bank app.

**Verified.** 2026-12-01, in the payment worktree: `openssl rand -base64 32` produces a 44-character key that the cipher accepts (`AccountNumberCipherTests` uses keys of the same shape); the automated tests cover encryption, masking, the log scan, signed VNPAY and SANDBOX callbacks, replays and forgeries. **Run 2026-12-01 on the merged `feature/payment` (`bootRun`, Docker compose):** 10.1 steps 1–3 (save answers `200` with `•••• 6789`, `NGUYEN VAN A` and the 24-hour lock; a wrong password answers `400 CURRENT_PASSWORD_INVALID`; the database row is `6789|38`; the backend log has no line with `0123456789`); 10.3 (a wrong signature answers `401 {"result":"REJECTED"}`, a signed callback for an unknown order `404 {"result":"ORDER_NOT_FOUND"}`); `GET /banks` lists 48 banks. **Still not run:** the 503 without a key (covered by `PaymentConfigurationTests`), 10.3 with a real payment, the manual steps of 10.4 (`bootRun` was not started in this worktree because its ports are shared with a parallel worktree; the main session runs them at merge time), a real VNPAY sandbox payment (needs your VNPAY sandbox account, register PM-W4), the tunnel, and scanning a QR with banking apps (needs phones).

## 11. Admin Console second factor (FR-AD-01, NFR-30)

**What it is for.** Staff sign in to the Admin Console with password **and** a 6-digit TOTP code (RFC 6238, 30 s) from an authenticator app (Google Authenticator, Microsoft Authenticator, 2FAS, ...). The shared seed of each staff account is stored encrypted with AES-256-GCM in `users.totp_secret_enc`; the key lives outside the database in `ADMIN_TOTP_AES_KEY` (ch4 "seed TOTP mã hoá AES-256-GCM với khoá ngoài CSDL"). Contract: [`api/admin-api.md`](api/admin-api.md) flow FA-W01. Without the key the app still starts; only the admin sign-in answers `503 TOTP_UNAVAILABLE`. A malformed key stops the start-up.

**Setup.**

1. Generate a key in Git Bash: `openssl rand -base64 32` (44 characters ending in `=`).
2. Put it in `.env`: `ADMIN_TOTP_AES_KEY=<the key>`, and set the bootstrap admin: `ADMIN_EMAIL=admin@example.com`, `ADMIN_PASSWORD=<at least 8 characters, letters and digits>`. Restart the backend. Never commit the key.
3. Production: a **different** key in `deploy/.env` (and the team's secret store). Losing it makes every stored seed unreadable: a SUPER_ADMIN must then reset TOTP of every staff account (`POST /api/v1/admin/staff/{id}/reset-totp`), and the last SUPER_ADMIN needs a database fix (`UPDATE users SET totp_secret_enc = NULL WHERE email = '...'`) to enrol again.
4. Optional: `ADMIN_ALLOWED_CIDRS=203.0.113.0/24,198.51.100.7` restricts every `/api/v1/admin/**` call to those addresses (NFR-30, D18); empty = any address.
5. A TOTP generator for the manual test: an authenticator app on your phone, or `oathtool` (`choco install oath-toolkit`, or the `oath-toolkit` package of WSL/Linux), or the Python one-liner below (no install):

```sh
python -c "import base64,hmac,hashlib,struct,time,sys;s=sys.argv[1];k=base64.b32decode(s.upper()+'='*(-len(s)%8));h=hmac.new(k,struct.pack('>Q',int(time.time()//30)),hashlib.sha1).digest();o=h[-1]&15;print('%06d'%((struct.unpack('>I',h[o:o+4])[0]&0x7fffffff)%1000000))" <SECRET>
```

**Manual test** (Git Bash, backend on `http://localhost:8080`, `docker compose up -d` and `./gradlew bootRun`).

1. Sign in with the bootstrap admin without a code:

```sh
curl -s -X POST http://localhost:8080/api/v1/admin/auth/login -H "Content-Type: application/json" \
  -d '{"identifier":"admin@example.com","password":"<ADMIN_PASSWORD>"}'
```

   Expect `403` with `"code":"TOTP_ENROLLMENT_REQUIRED"` and an `enrollmentToken`.
2. `curl -s -X POST http://localhost:8080/api/v1/admin/auth/totp/enrollment -H "Content-Type: application/json" -d '{"enrollmentToken":"<token>"}'` → `secret` and `otpauthUri`. Add the `otpauthUri` to the authenticator app (paste it into any QR generator, or type `secret`), or run `oathtool --totp -b <secret>` / the Python line above.
3. Confirm: `.../totp/enrollment/confirm` with `{"enrollmentToken":"<token>","code":"<6 digits>"}` → `403 PASSWORD_CHANGE_REQUIRED` with `passwordChangeToken` (the bootstrap admin must choose its own password, ch6).
4. `.../admin/auth/password` with `{"passwordChangeToken":"<token>","newPassword":"<new password>"}` → `200` with `accessToken` and `refreshToken`. Decode the middle part of the access token (`echo <part> | base64 -d`): it holds `"client":"ADMIN_WEB"`, `"mfa":true` and `"adminRoles":["SUPER_ADMIN"]`.
5. `curl -s http://localhost:8080/api/v1/admin/staff -H "Authorization: Bearer <accessToken>"` → `200` with the admin, `"totpEnrolled":true`.
6. Sign in again with a wrong code (`"totpCode":"000000"`) → `401 INVALID_CREDENTIALS`; with the current code → `200`; the same code a second time → `401` (replay refused).
7. Idle timeout: restart with `ADMIN_IDLE_TIMEOUT=1m` in `.env`, sign in, wait 61 seconds, then `POST /api/v1/admin/auth/refresh` with the refresh token → `401 ADMIN_SESSION_EXPIRED`. (With the default, wait 31 minutes.)
8. Database: `docker compose exec postgres psql -U nearby -d nearby -c "select email, length(totp_secret_enc), encode(totp_secret_enc,'escape') like '%<secret>%' from users where role = 'ADMIN'"` shows 48 bytes (12 IV + 20 seed + 16 tag) and `f`: the base32 secret is not stored.
9. Append-only. The trigger is per row, so on an empty table `UPDATE 0` proves nothing: first make sure there is a row (any W03–W16 action, or `insert into audit_log (created_at, action, target_type, target_id, reason) values (now(), 'MANUAL_TEST', 'USER', 'setup-local-11', 'manual check')` — the row can never be removed afterwards). Then `docker compose exec postgres psql -U nearby -d nearby -c "update audit_log set reason = 'x'"` fails with `audit_log is append-only: UPDATE refused`; `delete from audit_log` fails the same way. Signing in, enrolling and changing the password on W01 write no audit row (FR-AD-03 acceptance covers W03–W16).
10. Old Android-style admin token: `POST /api/v1/auth/login` with the admin email and password → its token on `GET /api/v1/admin/staff` gives `403 ACCESS_DENIED`.

**Troubleshooting.**

| Symptom | Cause | Fix |
|---|---|---|
| `503 TOTP_UNAVAILABLE` | `ADMIN_TOTP_AES_KEY` empty | Set it and restart |
| The app does not start: `ADMIN_TOTP_AES_KEY must be base64 of 32 bytes` | Wrong length or not base64 | Generate it again with `openssl rand -base64 32` |
| Every correct code answers `401 INVALID_CREDENTIALS` | Phone or PC clock off by more than 30 s; or the code was already used | Sync the clock (Windows: Settings → Time → Sync now; phone: automatic time); wait for the next code |
| `401 INVALID_CREDENTIALS` for all staff after a key change | The seeds were encrypted with the old key | Put the old key back, or reset TOTP of every account (setup step 3) |
| `429 LOGIN_LOCKED` | 5 wrong passwords or codes within 15 minutes | Wait `Retry-After` seconds, or `docker compose exec redis redis-cli del login-failures:<email>` locally |
| `oathtool: command not found` | Not installed (not part of Git Bash) | Use the authenticator app or the Python line of setup step 5 |
| `403 ACCESS_DENIED` on every admin call | The caller's IP is outside `ADMIN_ALLOWED_CIDRS` | Empty the variable locally |

**Verified.** 2026-12-02, in the admin worktree: `openssl rand -base64 32` gives a 44-character key; the Python generator of setup step 5 gives the RFC 6238 appendix B codes `287082` (T = 59 s) and `081804` (T = 1111111109) for the RFC seed, the same values `TotpTests` checks in Java. The automated tests cover the whole flow against PostgreSQL and Redis: enrollment, forced password change, wrong code, replay, lockout, 29 vs 31 minutes idle, the 8-hour limit, the append-only trigger, the encrypted seed (`AdminConsoleApiIntegrationTests`, `AdminAuthServiceIntegrationTests`, `AdminSchemaIntegrationTests`, `TotpKeyTests`). **Run 2026-12-02 on the merged `feature/payment` (`bootRun`, throwaway bootstrap admins `manualtest-*@example.com`, the Python generator of step 5):** step 1 `403 TOTP_ENROLLMENT_REQUIRED`; step 2 a 32-character secret and an `otpauth://totp/` URI; step 3 `403 PASSWORD_CHANGE_REQUIRED`; step 4 token claims `client=ADMIN_WEB`, `mfa=true`, `adminRoles=[SUPER_ADMIN]`; step 5 `200` with `totpEnrolled:true`; step 6 wrong code `401 INVALID_CREDENTIALS`, current code `200`, the same code again `401`; step 7 with `ADMIN_IDLE_TIMEOUT=1m` a refresh at once `200`, after 61 s `401 ADMIN_SESSION_EXPIRED`; step 8 `48|f`; step 9 `UPDATE`/`DELETE` refused by the trigger once the table had a row (it was empty before: see the note in step 9); step 10 `403 ACCESS_DENIED`. **Still not run:** a phone authenticator app, the CIDR allowlist. Earlier note: steps 1–10 against a running backend (`bootRun` is not started in this worktree because its ports are shared with a parallel worktree; the main session runs them at merge time), and a phone authenticator app (`oathtool` is not installed on this machine).

## 12. Scheduled jobs on several instances (ShedLock, NFR-20)

**What it is for.** NFR-20: "job định kỳ chỉ chạy trên một instance". Every `@Scheduled` job (20 of them: payment release and refund retries every minute, sanction and suspension expiry, retention jobs, the nightly reputation recompute, ...) takes a lock in the PostgreSQL table `shedlock` (Flyway V22) before it runs, so with two backends behind a load balancer each tick runs once. The lock is named `<module>.<Class>.<method>`; times come from the database clock (`usingDbTime`) and are stored as UTC wall time. One task is not locked on purpose: `RedisUserPresence.renewLocalSessions` renews the WebSocket sessions of its own JVM. Register row X-W2.

**Setup.** Nothing to install: the table is created by Flyway on start-up. Defaults (`SchedulerLockConfig`): a crashed instance frees a lock after 10 minutes (1 hour for the nightly and retention jobs); a finished run keeps it 20 seconds (`app.scheduler-lock.lock-at-least-for`, environment variable `SCHEDULER_LOCK_AT_LEAST_FOR`), so an instance whose clock is a few seconds late cannot run the same cron tick again. Do not set it to 0 outside tests.

**Manual test: two instances, one database.**

1. Build once: `./gradlew bootJar`. Use a Java 25 runtime (`java -version`; the Gradle toolchain may be under `~/.jdks`).
2. Start the containers (`docker compose up -d`), then two instances with ShedLock debug logs (Git Bash; the environment variables of section 2 must be set, `.env` is read from the working folder):
   ```sh
   SERVER_PORT=8080 java -jar build/libs/nearby_backend-0.0.1-SNAPSHOT.jar --logging.level.net.javacrumbs.shedlock=DEBUG > a.log 2>&1 &
   SERVER_PORT=8081 java -jar build/libs/nearby_backend-0.0.1-SNAPSHOT.jar --logging.level.net.javacrumbs.shedlock=DEBUG --management.server.port=8091 > b.log 2>&1 &
   ```
3. Wait three minutes, then `grep -h "net.javacrumbs" a.log b.log | grep -E "Locked|Not executing"`. Success: for each minute and each of `payment.PaymentJobs.releaseCompleted`, `payment.PaymentJobs.retryRefunds`, `payment.PaymentJobs.queryPendingPayments`, one log says `Locked '<name>'` and the other `Not executing '<name>'. It's locked.`
4. Database: `docker compose exec postgres psql -U nearby -d nearby -c "select name, lock_until, locked_at, locked_by from shedlock order by name"` shows one row per job that has run, `locked_by` the host name, `lock_until` ≈ `locked_at` + 20 s after a short run.
5. Crash test: stop one instance with `kill -9` while it holds a long lock, and check that the other runs the job again only after `lock_until`.

**Troubleshooting.**

| Symptom | Cause | Fix |
|---|---|---|
| A job never runs on any instance | A row in `shedlock` with `lock_until` far in the future (a crashed instance, a manual insert) | Wait until `lock_until`, or `DELETE FROM shedlock WHERE name = '<name>'` |
| Every job is skipped on a new table built by hand | `lock_until`/`locked_at` created as `TIMESTAMPTZ`: ShedLock compares with `timezone('utc', CURRENT_TIMESTAMP)` and the session time zone (+07) shifts it by 7 hours | Use V22's `TIMESTAMP` columns |
| A test calls a job twice and the second call does nothing | `lock-at-least-for` > 0 | Integration tests set `app.scheduler-lock.lock-at-least-for=PT0S` (`@IntegrationTest`) |
| `UnsupportedClassVersionError ... class file version 69.0` | `java` on the PATH is older than 25 | Run the jar with the Java 25 toolchain |

**Verified.** 2026-12-06 on this branch, steps 1–4 as written (Java 25 Corretto, two jars on 8080/8081 against the compose PostgreSQL): V22 applied on start; ticks 17:18–17:21 (+07): every minute one instance logged `Locked 'payment.PaymentJobs.retryRefunds'` / `queryPendingPayments` / `releaseCompleted` and the other `Not executing ... It's locked.`, which instance won varied per tick; at 17:20 the five-minute jobs `transaction.TradeJobs.runAll`, `moderation.ModerationJobs.expireSanctions`, `identity.SuspensionExpiryJob.liftExpiredSuspensions` ran on one instance only. `shedlock` then had 6 rows, times in UTC, `lock_until` = `locked_at` + 20 s. A first attempt with `TIMESTAMPTZ` columns skipped every run in the integration test (the troubleshooting row). Automated: `ScheduledJobLockTests` (20 jobs locked, unique names, the presence task unlocked), `SchedulerLockIntegrationTests` (a lock held by another instance skips the run; a free one runs). **Not run:** step 5 (crash while holding a long lock); covered by ShedLock's `lockAtMostFor` and the integration test's expired-lock case.

## 13. Runtime roles: api, realtime, worker (ADR-12)

**What it is for.** ADR-12 "một artifact, ba vai trò runtime" and the R1 topology of `ch2.tex` (2 replicas `api`+`realtime` behind Nginx, 1 `worker` replica for the scheduled jobs). `APP_RUNTIME_ROLES` (property `app.runtime.roles`) lists the roles of an instance, comma separated. In R1 only `worker` switches something: scheduled jobs (`SchedulingConfig`) exist only on an instance with it. `api` and `realtime` are accepted and documented but switch nothing off yet (they always run together in R1; decision P-3). Push notifications still go out from the instance that commits the change (register NT-W5, open).

**Setup.** Locally nothing: the default is all three roles, so `./gradlew bootRun` runs the jobs as before. Production (`deploy/docker-compose.yml`): `app-1` and `app-2` have `APP_RUNTIME_ROLES=api,realtime`, `worker` has `worker`; Nginx sends traffic to `app-1` and `app-2` only; Prometheus scrapes all three. The bootstrap admin (`ADMIN_EMAIL`) is created by the worker only. An unknown role (`wroker`) or an empty list stops the start with `Unknown runtime role ... in app.runtime.roles`.

Spring Modulith **Moments** is switched off (`spring.modulith.moments.enabled: false`): it brings its own `@EnableScheduling`, which made an `api` instance run every job (found by the manual test below).

**Manual test.**

1. `./gradlew bootJar`, then (Git Bash, section 2 variables set):
   ```sh
   APP_RUNTIME_ROLES=api,realtime java -jar build/libs/nearby_backend-0.0.1-SNAPSHOT.jar --logging.level.net.javacrumbs.shedlock=DEBUG > api.log 2>&1 &
   APP_RUNTIME_ROLES=worker SERVER_PORT=8081 java -jar build/libs/nearby_backend-0.0.1-SNAPSHOT.jar --logging.level.net.javacrumbs.shedlock=DEBUG --management.server.port=8091 > worker.log 2>&1 &
   ```
2. After two minutes: `grep -c "Locked '" api.log` is `0`; `grep "Locked '" worker.log` lists `payment.PaymentJobs.retryRefunds` and `queryPendingPayments` every minute; `curl -s -o /dev/null -w "%{http_code}" http://localhost:8080/actuator/health` is `200`.
3. `APP_RUNTIME_ROLES=wroker java -jar ...` stops with the message above.
4. Production files: `cd deploy && docker compose --env-file .env.example config --quiet` exits 0, and `docker compose --env-file .env.example config | grep APP_RUNTIME_ROLES` shows `api,realtime` twice and `worker` once.

**Troubleshooting.**

| Symptom | Cause | Fix |
|---|---|---|
| Jobs never run in production | No instance has `worker` | Check the `worker` service is up: `docker compose ps worker` |
| An `api` instance logs `Locked '...'` | A library enabled scheduling by itself (Moments did) | `ApiRoleContextIntegrationTests` names it; switch that feature off |
| Start fails with `Unknown runtime role` | Typo in `APP_RUNTIME_ROLES` | Use `api`, `realtime`, `worker` |

**Verified.** 2026-12-06: step 4 (compose config, three services with the expected roles). Steps 1–2 first showed the `api` instance running the payment jobs on the `MessageBroker` scheduler; the cause was `spring-modulith-moments`' `@EnableScheduling`; after switching Moments off, from 20:37 to 20:39 the `api` instance logged 0 locks and answered health `200`, the worker logged both payment jobs each minute (6 locks). Automated: `RuntimeRoleTests` (roles → scheduling on/off, default all, typos stop the start), `ApiRoleContextIntegrationTests` (full application as `api,realtime`: no `ScheduledAnnotationBeanPostProcessor`). **Not run:** the production stack itself on a VM (no server here); step 3 is covered by `RuntimeRoleTests`.
