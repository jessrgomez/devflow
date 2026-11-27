# UAT: the QA test environment

UAT is where QA tests the real app: real sign-in, real permissions, the phone database and sync,
against its own backend and database, with no demo data.

**Today UAT runs on a developer's computer** (port 8081, database `devflow_uat`). QA phones on the same
network can use it while that computer is on. Testers elsewhere need a hosted UAT server, which is on
hold (see [production-readiness.md](production-readiness.md) for the hosting options).

## 1. Database, accounts and settings (once)

The database and its two accounts come from the same script as DEV
([development-setup.md](development-setup.md), step 1). Then create
`%USERPROFILE%\.devflow\env\uat.env`:

```env
SPRING_PROFILES_ACTIVE=uat
DEVFLOW_PORT=8081
DEVFLOW_DB_NAME=devflow_uat
DEVFLOW_DB_USER=devflow_uat_app
DEVFLOW_DB_PASSWORD=<the uat app password>
SPRING_FLYWAY_USER=devflow_uat_migration
SPRING_FLYWAY_PASSWORD=<the uat migration password>
# The first admin of the empty UAT database (10 to 64 characters). Remove after the first sign-in.
DEVFLOW_ADMIN_EMAIL=uat.admin@devflow.test
DEVFLOW_ADMIN_PASSWORD=<a long random password>
DEVFLOW_ADMIN_NAME=UAT Administrator
# 127.0.0.1: this computer and its emulator. For QA phones: this computer's LAN address.
DEVFLOW_ADDRESS=127.0.0.1
```

The `uat` profile refuses to start without its own database name (one containing `uat`), user and
password, and with the `demo` profile.

## 2. Start UAT

```bash
npm run backend:uat
curl http://127.0.0.1:8081/api/health     # {"environment":"uat","status":"up"}
```

It can run at the same time as DEV (8080).

## 3. QA accounts

No accounts are seeded, and no passwords are kept in the repo. The UAT admin creates them:

1. Sign in as the admin (the DevFlow UAT app, or the web pages if `DEVFLOW_STATIC_DIR` is set) and
   change the admin password (Settings > Password & security). Then remove the three
   `DEVFLOW_ADMIN_*` lines from `uat.env`.
2. In **Team & roles**, add one account per workspace role you need to test: **Admin, Manager, Member,
   Viewer**. Use synthetic names and addresses, e.g. `qa.viewer@devflow.test`. The form suggests a
   temporary password; ask each tester to change it (Settings > Password & security) after their first
   sign-in. DevFlow doesn't force that change.
3. Create a test project, add the accounts and give them project roles, so each of these is covered:
   **Project Manager, Team Lead, Tech Lead, Frontend Developer, Backend Developer, UI/UX Designer, QA
   Engineer**.
4. Give each tester their own account and password privately. Never share one account between testers.

Test data (tasks, bugs, test cases, releases, chat) is entered by QA through the app, which also tests
those screens.

## 4. The DevFlow UAT app

```bash
# QA phones on the same network as this computer (set DEVFLOW_ADDRESS to the same LAN address):
DEVFLOW_UAT_API_URL=http://<this computer's LAN address>:8081 npm run android:uat
# This computer's emulator only:
DEVFLOW_UAT_API_URL=http://10.0.2.2:8081 npm run android:uat
```

The UAT build needs its address: it has no default and never falls back to another server. It allows
plain http only to that one host. If the computer's LAN address changes, rebuild. On the first start
of a Java server on a network address, Windows may ask whether to allow it through the firewall.

**Handing the UAT APK to QA needs approval.** Until then the DevFlow Demo stays QA's build.

## Resetting UAT

Not automatic, and needs the QA lead's approval: it deletes every test record. As MySQL root, drop
and recreate `devflow_uat` (the accounts and grants stay), then start UAT again. Flyway rebuilds the
tables and the first admin is created again from `uat.env`.

## Troubleshooting

| What you see | Fix |
|---|---|
| App: "This is the DevFlow UAT app, but its server address leads to a DEV server" | The address built into the app is the DEV backend's (port 8080?). Rebuild with the UAT address. |
| App: "The DevFlow server didn't answer" | UAT backend not running, wrong LAN address, or the phone isn't on the same network. Try `http://<address>:8081/api/health` in the phone's browser. |
| `must be a UAT one (a name with uat...)` | `DEVFLOW_DB_NAME` isn't a UAT database. |
| `The demo profile ... can't run with uat` | Remove `demo` from `SPRING_PROFILES_ACTIVE`. |
