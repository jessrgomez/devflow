# DEV: setting up a developer's computer

DEV is your own backend and database, on your computer, with the demo dataset to work with.

## Tools

- Node 22.12 or later, Java 21 (Temurin), MySQL 8.4 (a local install, a portable one, or Docker)
- For the Android app: Android Studio's SDK (build-tools, platform 36) and an emulator or a phone

## 1. The DEV database and its accounts (once)

DEV and UAT each get a database and two accounts. The `_app` account can read and write rows only;
the `_migration` account changes the schema (Flyway). Neither can see the other environment's database.

1. Open [backend/scripts/local-db/create-dev-uat.sql](../../backend/scripts/local-db/create-dev-uat.sql),
   copy it outside the repo, and replace each `__..._PASSWORD__` with its own random value:
   `node -e "console.log(require('crypto').randomBytes(24).toString('hex'))"`
2. Run the copy as MySQL root (`mysql -u root -p < the-copy.sql`), then delete the copy.

The script creates nothing that already exists and drops nothing. Your older `devflow` and
`devflow_test` databases are left as they are; the integration tests keep using `devflow_test`.

## 2. The settings file (once)

Create `%USERPROFILE%\.devflow\env\dev.env` (macOS/Linux: `~/.devflow/env/dev.env`). It's outside the
repo, so it can't be committed:

```env
SPRING_PROFILES_ACTIVE=dev,demo
DEVFLOW_PORT=8080
DEVFLOW_DB_NAME=devflow_dev
DEVFLOW_DB_USER=devflow_dev_app
DEVFLOW_DB_PASSWORD=<the dev app password>
SPRING_FLYWAY_USER=devflow_dev_migration
SPRING_FLYWAY_PASSWORD=<the dev migration password>
```

`demo` loads the sample people, projects and tasks on the first start of an empty database. Their
password, `DevFlow-demo-2026`, is public, which is why `demo` is refused outside `dev`.

## 3. Start DEV

```bash
cd backend && ./mvnw package -DskipTests && cd ..   # the jar (again after backend changes)
npm run backend:dev                                  # http://127.0.0.1:8080
curl http://127.0.0.1:8080/api/health                # {"environment":"dev","status":"up"}
npm run dev                                          # the web app on http://localhost:5173, /api → :8080
```

`npm run backend:dev` (scripts/run-backend.mjs) reads only that settings file: `DEVFLOW_*` and
`SPRING_*` variables set in your shell are ignored, so a UAT setting can't leak in. It never prints
passwords.

Without the script, the backend still starts the old way, but now you must name the environment:

```bash
cd backend
SPRING_PROFILES_ACTIVE=dev,demo ./mvnw spring-boot:run    # the old "devflow" database, devflow/devflow
```

## 4. The DevFlow DEV app

```bash
npm run android:dev                                       # emulator: the DEV backend at 10.0.2.2:8080
DEVFLOW_DEV_API_URL=http://192.168.1.20:8080 npm run android:dev   # a phone on your Wi-Fi
```

For a phone, the backend must listen on your LAN address: add `DEVFLOW_ADDRESS=<that address>` to
`dev.env`. See [android-build-guide.md](android-build-guide.md).

## Troubleshooting

| Message | Fix |
|---|---|
| `DevFlow environment check: No environment chosen` | Set `SPRING_PROFILES_ACTIVE` (dev, dev,demo, uat or prod). There's no default since Step 12. |
| `...which looks like another environment's` | `DEVFLOW_DB_NAME` names another environment's database (e.g. `devflow_uat` with `dev`). |
| `Access denied for user 'devflow_dev_app'` | Wrong password in `dev.env`, or step 1 wasn't run. |
| `CREATE command denied to user 'devflow_dev_app'` | Flyway is using the app account: set `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD`. |
| `no backend jar yet` | `cd backend && ./mvnw package -DskipTests` |
| Demo data missing in a database that already has tables | Flyway won't add older demo migrations later. Use a new, empty database. |
