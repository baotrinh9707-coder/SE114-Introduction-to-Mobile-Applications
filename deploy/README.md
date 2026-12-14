# Deployment

One VM running Docker Compose (Architecture Design §2): Nginx → Spring Boot → PostgreSQL/PostGIS, Redis, MinIO, plus Prometheus + Grafana.

## First deploy

```sh
git clone <repo> /opt/nearby && cd /opt/nearby/deploy
cp .env.example .env          # fill in secrets, domains and APP_IMAGE
docker compose up -d
```

Point two DNS records at the VM: `API_DOMAIN` (REST, WebSocket `/ws`, Grafana `/grafana/`) and `STORAGE_DOMAIN` (MinIO, used for presigned image URLs).

## Application containers (ADR-12)

One image runs as three containers: `app-1` and `app-2` (`APP_RUNTIME_ROLES=api,realtime`) take the REST and `/ws` traffic from Nginx, `worker` (`APP_RUNTIME_ROLES=worker`) runs the scheduled jobs and gets no traffic. ShedLock (table `shedlock`, Flyway V22) keeps one run per job and tick even with several workers (NFR-20). Only the worker creates the bootstrap admin. Logs: `docker compose logs -f app-1 app-2 worker`. Details and the manual test: [docs/setup-local.md, sections 12 and 13](../docs/setup-local.md#12-scheduled-jobs-on-several-instances-shedlock-nfr-20).

## RabbitMQ and push notifications

- **RabbitMQ** carries chat messages between app instances (STOMP relay, ADR-13). It starts with the stack, is not published outside the compose network and keeps its data in the `rabbitmqdata` volume. Set `RABBITMQ_USER` and `RABBITMQ_PASSWORD` in `.env`. Check it after the first start: `docker compose exec rabbitmq rabbitmq-plugins list -e` shows `rabbitmq_stomp`, and the app log has `StompBrokerRelayMessageHandler : "System" session connected.` Manual setup and test steps: [docs/setup-local.md, section 9.1](../docs/setup-local.md#91-rabbitmq-the-chat-stomp-relay-fr-ch-02-nfr-20-adr-13).
- **Firebase push**: copy the service account JSON to `deploy/secrets/fcm.json` (the folder is gitignored) and set `FCM_CREDENTIALS=/run/secrets/fcm.json` in `.env`, then `docker compose up -d app-1 app-2 worker`. With `FCM_CREDENTIALS` empty the app still works and notifications stay in-app. Manual steps and checks: [section 9.2](../docs/setup-local.md#92-firebase-cloud-messaging-real-push-fr-nt-02).

Not run on a real server yet: this stack was only validated with `docker compose config`.

## Admin Console second factor

Set `ADMIN_TOTP_AES_KEY` in `.env` (`openssl rand -base64 32`, a different key than any local one, also kept in the team's secret store) together with `ADMIN_EMAIL` / `ADMIN_PASSWORD` of the bootstrap SUPER_ADMIN. Without the key the API runs but the Admin Console sign-in answers `503 TOTP_UNAVAILABLE`. After the first start sign in once (enrol the authenticator, choose a new password) as in [docs/setup-local.md, section 11](../docs/setup-local.md#11-admin-console-second-factor-fr-ad-01-nfr-30), then remove `ADMIN_PASSWORD` from `.env`. Optional `ADMIN_ALLOWED_CIDRS` limits `/api/v1/admin/**` to the office addresses. Not run on a real server yet.

## TLS (Let's Encrypt)

```sh
docker compose run --rm --entrypoint certbot certbot certonly --webroot -w /var/www/certbot \
  -d "$API_DOMAIN" -d "$STORAGE_DOMAIN" --email you@example.com --agree-tos
```

Certbot names the certificate after the first `-d` domain. Either issue one certificate per domain (run the command twice) or point both `ssl_certificate` paths in the HTTPS template at the shared one.

```sh
mv nginx/templates/https.conf.template.example nginx/templates/https.conf.template
docker compose restart nginx
docker compose --profile tls up -d certbot   # auto-renewal loop
```

## What Nginx does here

Nginx is the only container with public ports (80/443); everything else is on the internal Docker network.

- **TLS termination**: HTTPS certificates from Let's Encrypt live in Nginx. The app speaks plain HTTP inside the network and learns the real scheme and client IP from `X-Forwarded-Proto` / `X-Forwarded-For` (`server.forward-headers-strategy: framework`), which keeps the per-IP login and registration limits correct.
- **Reverse proxy and routing**: `API_DOMAIN` goes to the app (REST and the `/ws` WebSocket upgrade) and `/grafana/` to Grafana; `STORAGE_DOMAIN` goes to MinIO with the `Host` header untouched, because it is part of the presigned URL signature.
- **Protection**: request body limits (1 MB for the API; images go straight to MinIO), `/actuator/*` except health is hidden so metrics are only scraped internally, `server_tokens off`, gzip for JSON.

Nginx belongs to the **deployment of the whole system**, not to the backend code or to a frontend: keep it here in `deploy/`. If the admin console is deployed, build it to static files and either add a `server` block (for example `ADMIN_DOMAIN`, `root /usr/share/nginx/html; try_files $uri /index.html;`) or serve it under the API domain; on the same domain no CORS is needed, on its own domain set `CORS_ALLOWED_ORIGINS` to it. CORS itself is handled by Spring Security, not Nginx, so the rules stay the same in development and production; do not add `Access-Control-*` headers in Nginx as well, or browsers reject the duplicated headers.

## Monitoring

Prometheus scrapes `app-1`, `app-2` and `worker` (`:8080/actuator/prometheus`) on the internal network every 15 s and keeps 15 days. Rules in `prometheus/alerts.yml`: backend down, more than 5% 5xx, p95 latency over 1 s, heap over 90%, database pool waiting, and auth rate-limit spikes. They show in Prometheus and Grafana; add Alertmanager to send them by email or chat. Grafana is at `https://API_DOMAIN/grafana/` (`GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD`) with the *Nearby backend* dashboard provisioned from `grafana/dashboards/`.

## CI/CD

Only CI is set up for now (see [docs/setup-ci.md](../docs/setup-ci.md)). There is no automated deployment yet. Until there is, build the image on the VM (`docker compose up -d --build`) or push it to a registry by hand.

## Backups

The nightly `pg_dump` goes to `deploy/backups/`. Sync that folder off-site.

```cron
0 2 * * * cd /opt/nearby/deploy && sh scripts/backup.sh >> backups/backup.log 2>&1
```

Restore with `docker compose exec -T postgres pg_restore -U nearby -d nearby --clean /backups/<file>.dump`.

## Fallback

If the cloud VM is unavailable during the defense, run the same stack on a laptop with `docker compose up -d`.
