# Production readiness

**Status: configuration prepared, nothing deployed.** No server, domain, database or production signing
key has been created or bought. Everything here needs the project owner's approval before it happens.
The Android release process is ready (Step 13): [docs/release/](../release/release-checklist.md).

## What is ready

- The `prod` profile (`backend/src/main/resources/application-prod.yml`) and its start-up checks
  (`EnvironmentGuard`). It won't start without:
  - its own database host, name, account and password (no defaults; not the development password), and
    never the MySQL root account (for Flyway's account either)
  - `DEVFLOW_SECURE_COOKIES=true`
  - `DEVFLOW_CORS_ORIGINS` / `DEVFLOW_PUBLIC_URL`: the public `https://` address, not localhost

  It also refuses the `demo` profile, the demo data (`db/demo` in the Flyway locations), an empty
  `DEVFLOW_CORS_ORIGINS`, and a database named for another environment.
- **Migrations only when asked.** In `prod`, Flyway changes the database only on a start with
  `DEVFLOW_DB_MIGRATE=true`. Any other start only validates (`FlywayStartup`): a migration not applied yet,
  schema or data, stops the start instead of letting the app run without it.
  Flyway can use its own account (`SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD`), so the running
  app's account only needs to read and write rows. `flyway clean` stays disabled (Spring Boot's default).
- The Docker image (`Dockerfile`, profile `prod`, non-root user) and `docker-compose.yml`
  (MySQL 8.4, API only on 127.0.0.1) as described in [DEPLOY.md](../../DEPLOY.md).
- `GET /api/health`: `{"status":"up","environment":"prod"}`, for uptime checks (no sign-in, no details).
- Android release builds allow HTTPS only; Capacitor logging is off; `allowBackup=false`.
- The Android release build: `npm run android:release` builds and checks a signed APK and AAB of
  `com.jessrgomez.devflow` for a given https server ([android-release-build.md](../release/android-release-build.md)).

## Required before going live

| Area | Requirement |
|---|---|
| Hosting | One Linux server (2 vCPU, 4 GB RAM is plenty to start), Docker + Compose. |
| Database | MySQL 8.4 on its own server or a managed service, never shared with DEV/UAT. A `devflow_prod_app` account (rows only) and a `devflow_prod_migration` account (schema). |
| Network | HTTPS reverse proxy (Caddy obtains certificates automatically). Port 8080 published to 127.0.0.1 only. MySQL not reachable from the internet. |
| Domain | A domain or subdomain pointing at the server. |
| Secrets | The database passwords, the first admin's password, optional webhook and deploy tokens: in the server's `.env` (mode 600) or a secret manager. Never in the repo, the image, or the Android app. |
| Backups | A nightly `mysqldump` (or the managed service's backups) copied off the server, kept 14+ days. Do a test restore before launch. |
| Monitoring | An external uptime check on `/api/health`, plus disk space alerts. |
| Logging | Spring Boot's default INFO logs to the container log, with rotation (Docker's `max-size`). No request bodies or passwords are logged. |
| Android release | The owner's upload key ([signing-key-management.md](../release/signing-key-management.md)), the production https address, a Play Console account ([google-play-preparation.md](../release/google-play-preparation.md)), UAT signed off ([release-checklist.md](../release/release-checklist.md)). |

## Migration procedure (each release that changes the schema)

1. Read the new `V*__*.sql` migrations; test them on a copy of UAT first.
2. Back up the production database and confirm the dump restores.
3. `DEVFLOW_DB_MIGRATE=true docker compose up -d --build` (with `SPRING_FLYWAY_USER` / `_PASSWORD` set
   if a migration account is used), then watch the log for `Successfully applied`.
4. Set `DEVFLOW_DB_MIGRATE=false` and start again (`docker compose up -d`), so later restarts only validate.

## Rollback

- **App only (no schema change):** check out the previous release tag, `docker compose up -d --build`.
- **With a schema change:** migrations are forward-only. Restore the backup from step 2 and deploy the
  previous release. Data entered since the backup is lost, so keep the migration window short.

## Estimated cost (to check at decision time; nothing bought)

| Item | Low-cost option | Rough monthly |
|---|---|---|
| Server | Small VPS (DigitalOcean, Hetzner, Linode...) or Oracle Cloud Always Free | $0 (Always Free, card needed for sign-up) – $12 |
| Database | MySQL in Docker on the same server (cheapest) / a managed MySQL service | $0 – $30 |
| Domain | A .com or similar (a free sslip.io address works for testing) | ~$1 (≈$12/year) |
| Backups | Provider snapshots or object storage | $1 – $5 |
| Google Play (if published) | One-time developer fee | $25 once |

**Optional later:** a separate hosted UAT server (same shape, smaller), error tracking, CI deployment
reporting (`DEVFLOW_DEPLOY_TOKEN`), a CDN.

## Outstanding dependencies

- Owner decision on hosting and budget; a card or other payment method for any paid service.
- A domain (or a decision to use an sslip.io address for a pilot).
- The upload key (the owner creates it) and a Play Console account (approved channel: Play App Signing).
- Hosted UAT first, so QA can test remotely before production.
- Completion of physical-device UAT (Step 11 is still pending).
