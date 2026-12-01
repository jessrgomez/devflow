# Configuration reference

Every setting is an environment variable. None of the secret ones goes in the repo, the frontend or
the Android app. The full backend list (with defaults) is in [backend/README.md](../../backend/README.md#settings).

## Backend: by environment

| Variable | dev | uat | prod |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `dev` (or `dev,demo`) | `uat` | `prod` |
| `DEVFLOW_DB_HOST` / `DEVFLOW_DB_PORT` | default localhost:3306 | default localhost:3306 | **host required**, port default 3306 |
| `DEVFLOW_DB_NAME` | default `devflow`; `devflow_dev` via run-backend | **required**, must contain `uat` | **required**; must not name another environment |
| `DEVFLOW_DB_USER` | default `devflow`; `devflow_dev_app` via run-backend | **required** | **required** |
| `DEVFLOW_DB_PASSWORD` (secret) | default `devflow` | **required**, not `devflow` | **required**, not `devflow` |
| `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD` (secret) | `devflow_dev_migration` | `devflow_uat_migration` | the migration account (recommended) |
| `DEVFLOW_DB_MIGRATE` | default true (migrates) | default true (migrates) | `true` only for a migrating start; otherwise validate only |
| `DEVFLOW_PORT` | 8080 | 8081 | 8080 |
| `DEVFLOW_ADDRESS` | 127.0.0.1 (LAN address for phones) | 127.0.0.1 (LAN address for QA phones) | 0.0.0.0 in Docker, behind the proxy |
| `DEVFLOW_CORS_ORIGINS` | `http://localhost:5173` | empty | **required**, `https://` only |
| `DEVFLOW_SECURE_COOKIES` | false | false (local http) / true (hosted https) | **true** (required) |
| `DEVFLOW_ADMIN_EMAIL` / `_PASSWORD` (secret) / `_NAME` | not needed (demo accounts) | first start only | first start only |
| `DEVFLOW_GITHUB_WEBHOOK_SECRET`, `DEVFLOW_DEPLOY_TOKEN` (secret) | leave unset | leave unset | optional |

Local DEV/UAT values live in `%USERPROFILE%\.devflow\env\dev.env` and `uat.env`, read by
`npm run backend:dev` / `backend:uat` (`scripts/run-backend.mjs`).

## Frontend and Android builds

Fixed at build time. These are public: anything built into the app can be read by whoever has it.

| Variable | Used by | What it is |
|---|---|---|
| `DEVFLOW_ENV` | `vite build --mode android`, `cap sync` | `dev`, `uat`, or unset (local build). Set by `scripts/build-android-apk.mjs`. |
| `DEVFLOW_DEV_API_URL` | `npm run android:dev` | The DEV server for the DevFlow DEV app. Default `http://10.0.2.2:8080`. |
| `DEVFLOW_UAT_API_URL` | `npm run android:uat` | The UAT server for the DevFlow UAT app. **Required.** |
| `DEVFLOW_ANDROID_API_URL` | `npm run android:sync` (local build) | The local build's server. Default `http://10.0.2.2:8080`. Ignored by `android:dev` / `android:uat`. |
| `DEVFLOW_ARTIFACTS_DIR` | `android:dev`, `android:uat` | Where APKs are kept. Default `%USERPROFILE%\DevFlowArtifacts`. |
| `DEVFLOW_DEMO=1` | `npm run android:demo` | The demo build. Can't be combined with `DEVFLOW_ENV`. |
| `DEVFLOW_APP_URL` | development only | Show a Vite dev server's pages in the app instead of the built-in ones. |
| `DEVFLOW_API_URL` | `npm run dev` | Where the Vite dev server sends `/api`. Default `http://127.0.0.1:8080`. |

Inside the code these become `import.meta.env.VITE_APP_ENV`, `VITE_ANDROID_API_URL`,
`VITE_APP_VERSION`, `VITE_BUILD_COMMIT` and `VITE_APP_MODE` (`vite.config.js`), all read through
`src/config/environment.js`, `src/platform/platform.js` and `src/demo/demoMode.js`. There are no
`.env.*` files to keep in sync.

**Never** put a database password, signing key or any other secret in a frontend or Android build
variable. `scripts/build-android-apk.mjs` refuses to keep an APK that contains any secret from
`~/.devflow/env`.

## Gradle properties

| Property | What it does |
|---|---|
| `-PdevflowDemo` | The DevFlow Demo package, label and version. Unchanged since the demo was built. |
| `-PdevflowEnv=dev\|uat` | The DevFlow DEV / UAT package, label and version. Refused together with `-PdevflowDemo`. |
| `-PdevflowHttpHost=<host>` | UAT only: the one host the UAT app may reach over plain http. |
