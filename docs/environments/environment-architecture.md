# DevFlow environments

DevFlow has four environments. Each has its own purpose, data and app, and nothing in one can reach
another: not the Android app, not a sign-in, not a database account.

| | DEMO | DEV | UAT | PROD |
|---|---|---|---|---|
| Purpose | UI/UX review, demos | Developers' own testing | QA functional testing | Live (future) |
| Backend | None: mock data in the app | Local, profile `dev` (port 8080) | Local today, profile `uat` (port 8081) | Prepared only, profile `prod` |
| Database | None | `devflow_dev` (local MySQL) | `devflow_uat` (local MySQL) | Its own server (future) |
| Data | Mock fixtures | Demo dataset (public password) | Real accounts made by the UAT admin; no demo data | Real data |
| Sign-in | Mock | Real (DEV accounts) | Real (UAT accounts) | Real |
| RBAC | Simulated | Server-enforced | Server-enforced | Server-enforced |
| Android app | DevFlow Demo, `com.jessrgomez.devflow.demo` | DevFlow DEV, `com.jessrgomez.devflow.dev` | DevFlow UAT, `com.jessrgomez.devflow.uat` | DevFlow, `com.jessrgomez.devflow` (release builds only) |
| Phone database, sync | None | Yes, with DEV only | Yes, with UAT only | Yes (future) |
| Label in the app | Demo banner | `DEV` badge | `UAT` badge | None |
| Build | `npm run android:demo` | `npm run android:dev` (debug) | `npm run android:uat` (debug), `npm run android:release:uat` (release candidate) | `npm run android:release`, once a production server exists ([docs/release/](../release/android-release-build.md)) |

The web app has no environment setting: it always calls `/api` on the server that serves it, so a DEV
server's pages can only talk to DEV.

```
 DevFlow Demo app ──(nothing leaves the phone)

 DevFlow DEV app ──► DEV backend :8080 (profile dev) ──► MySQL devflow_dev  (accounts devflow_dev_app / _migration)
 DevFlow UAT app ──► UAT backend :8081 (profile uat) ──► MySQL devflow_uat  (accounts devflow_uat_app / _migration)
 (future) DevFlow ──HTTPS──► PROD backend (profile prod) ──► its own MySQL server
```

## What keeps them apart

Several layers, so that one mistake isn't enough to mix environments:

1. **The backend knows which environment it is, and won't start with settings that don't fit it.**
   `EnvironmentGuard` (backend `common/`) runs before any database connection or migration. It needs
   exactly one of `dev`, `uat`, `prod`. There is no default: a missing `SPRING_PROFILES_ACTIVE` stops the
   start. It refuses the `demo` data with `uat` or `prod`, a missing or development database password in
   `uat` and `prod`, the MySQL root account, a database whose name belongs to another environment, and
   in `prod` insecure cookies or non-https browser origins. `GET /api/health` reports the environment
   (`{"status":"up","environment":"uat"}`), taken from the profile and not from a variable.
2. **Each environment has its own database accounts, and MySQL enforces them.** `devflow_dev_app` can
   only read and write rows in `devflow_dev`; `devflow_uat_app` only in `devflow_uat`. Neither can
   create, change or drop tables (the `_migration` accounts do that, through Flyway). A DEV backend
   pointed at the UAT database by mistake is refused by MySQL itself. The database name check in (1) is
   only a tripwire on top of this.
3. **Sign-ins can't cross.** There is no shared signing key. Phone tokens are random and stored (hashed)
   in each environment's own database; browser sessions live in each server's memory. A DEV token on the
   UAT server is unknown there: 401. Tested in Step 12: access and refresh tokens, both directions.
4. **Each Android app has its own package.** DEV, UAT, Demo and DevFlow install side by side. Each has
   its own app storage, SQLCipher database, Keystore entries (sign-in, database passphrase), offline data
   and pending changes. Nothing is shared or copied between them.
5. **Each app has one server built in and checks it.** The address is fixed at build time and validated
   (`src/platform/serverUrl.js`: https, or plain http to this computer or a private network only).
   The UAT build has no default address: without `DEVFLOW_UAT_API_URL` it doesn't build. Before signing
   in, before a token is renewed or the session checked, and before every sync run, the DEV and UAT
   apps ask the server its environment (`src/platform/serverIdentity.js`; a confirmed answer is kept a
   minute). A different answer, including a production server or a server that doesn't say, blocks
   the sign-in (the password isn't sent), sends no token (the phone stays signed in, as if offline) and
   syncs nothing (every change stays on the phone, untouched).
6. **Phone data is tied to the server address too** (since Step 4): the sign-in, offline access, every
   row of the phone database and the pending-changes queue carry the server they belong to.
7. **The UAT app allows plain http only to its own server.** The debug build's "plain http anywhere"
   rule is replaced for UAT by HTTPS-only plus that one host (`-PdevflowHttpHost`). Release builds are
   HTTPS only.

The `DEV`/`UAT` badge, the app names and the database names help people. They don't enforce anything.

**Known limit.** Ordinary requests made with a still-valid access token are not checked one by one;
only sign-in, renewal (always asked afresh), the session check and sync runs are. If another
environment's server is swapped in at the same address while the app is open, it can receive that
access token. The token is useless there, because it only exists in the right environment's database,
and it expires within 15 minutes. The phone's refresh token and its data stay safe: tested on the
emulator by swapping a DEV backend onto the UAT port while the UAT app was open.

## External services

DevFlow sends no email or push notifications, has no analytics and calls no third-party API. Evidence
files are stored in the database, so they are as isolated as the database. Live updates use each
server's own WebSocket. The inbound GitHub webhook and deployment-report endpoints are off unless their
secret is set; leave them unset in DEV and UAT.

## Ownership and approvals

| Environment | Owner | Changes that need approval |
|---|---|---|
| DEMO | Product/QA lead | The QA-distributed APK is frozen; a new demo build is a new handover |
| DEV | Each developer | None beyond the repo's review process |
| UAT | QA lead (with the developer running it) | Distributing a UAT APK to QA; resetting the UAT database; moving UAT to a hosted server |
| PROD | Project owner | Everything: infrastructure, costs, deployment, migrations, signing keys |

See also: [development-setup.md](development-setup.md), [uat-setup.md](uat-setup.md),
[android-build-guide.md](android-build-guide.md), [production-readiness.md](production-readiness.md),
[configuration-reference.md](configuration-reference.md).
