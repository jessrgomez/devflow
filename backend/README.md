# DevFlow backend

Spring Boot REST API with MySQL persistence for DevFlow (Phases 6 to 9). It serves all of the frontend's
data: users, projects, tasks, sprints, the QA Center (test cases, results, evidence files, bug handoff),
Team Chat (channels, ticket discussions, mentions, read state), notifications and the activity feed, plus
sign-in, roles and account management (Phase 7), and pushes every saved change to open browsers over a
WebSocket (Phase 8). Phase 9 adds releases and deployments, the GitHub webhook and CI deployment reports, a
health check, and serving the built app itself for a one-server deployment ([../DEPLOY.md](../DEPLOY.md)).

| Part        | Choice                                   |
| ----------- | ---------------------------------------- |
| Runtime     | Java 21 (LTS)                            |
| Framework   | Spring Boot 4.1 (Spring MVC, Spring Data JPA / Hibernate 7, Spring Security 7, Spring WebSocket, Jackson 3) |
| Database    | MySQL 8.4 (LTS) or newer                 |
| Migrations  | Flyway (`src/main/resources/db/`)        |
| Build       | Maven Wrapper (`mvnw`, Maven 3.9); no Maven install needed |

## Getting started

You need a JDK 21 (for example Eclipse Temurin) and a MySQL server.

1. Create the database and a user (once, as MySQL root):

   ```sql
   CREATE DATABASE devflow CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
   CREATE USER 'devflow'@'localhost' IDENTIFIED BY 'devflow';
   GRANT ALL ON devflow.* TO 'devflow'@'localhost';
   ```

2. Start the API from this folder, naming the environment (there is no default):

   ```bash
   SPRING_PROFILES_ACTIVE=dev,demo ./mvnw spring-boot:run
   # Windows PowerShell: $env:SPRING_PROFILES_ACTIVE='dev,demo'; .\mvnw.cmd spring-boot:run
   ```

   It listens on http://localhost:8080. On the first start Flyway creates the tables and loads the demo
   data. For the separate DEV and UAT databases and accounts, and `npm run backend:dev` / `backend:uat`,
   see [docs/environments/](../docs/environments/environment-architecture.md). Everything under /api except the session check, the health check and the integrations needs a
   signed-in session: use the app's sign-in page (demo accounts below), or see "Signing in" under API.

3. Build a runnable jar instead: `./mvnw package`, then `java -jar target/devflow-backend-0.1.0.jar`.

### Settings

Set these environment variables to change the defaults:

| Variable                  | Default                 | What it is                                        |
| ------------------------- | ----------------------- | ------------------------------------------------- |
| `DEVFLOW_DB_HOST`         | `localhost`             | MySQL host                                        |
| `DEVFLOW_DB_PORT`         | `3306`                  | MySQL port                                        |
| `DEVFLOW_DB_NAME`         | `devflow`               | Database                                          |
| `DEVFLOW_DB_USER`         | `devflow`               | Database user                                     |
| `DEVFLOW_DB_PASSWORD`     | `devflow`               | Database password. `uat` and `prod` require their own (no default) |
| `SPRING_PROFILES_ACTIVE`  | (none: required)        | `dev` (add `demo` for the sample data), `uat` or `prod`; checked at start-up (`EnvironmentGuard`) |
| `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD` | the app's account | A separate account for schema migrations, so the app's own can only read and write rows |
| `DEVFLOW_DB_MIGRATE`      | `false`                 | `prod` only: run migrations on this start (other profiles always migrate) |
| `DEVFLOW_PORT`            | `8080`                  | HTTP port                                         |
| `DEVFLOW_ADDRESS`         | `127.0.0.1`             | Address to listen on (this computer only, see below) |
| `DEVFLOW_CORS_ORIGINS`    | `http://localhost:5173` | Browser origins allowed to call the API directly, with cookies (comma-separated) |
| `DEVFLOW_APP_ORIGINS`     | `https://localhost`     | The Android app's pages: may call the API with the app's tokens, never with cookies (comma-separated; empty: none) |
| `DEVFLOW_SESSION_TIMEOUT` | `8h`                    | Signed out after this long without a request      |
| `DEVFLOW_SECURE_COOKIES`  | `false`                 | `true` marks the session and CSRF cookies Secure (HTTPS only). **Set it whenever the API is served over HTTPS.** |
| `DEVFLOW_ADMIN_EMAIL`     | (none)                  | First admin of an empty database (see below)      |
| `DEVFLOW_ADMIN_PASSWORD`  | (none)                  | That admin's password (10 to 64 characters)       |
| `DEVFLOW_ADMIN_NAME`      | `Administrator`         | That admin's name                                 |
| `DEVFLOW_STATIC_DIR`      | (none)                  | The built frontend (`dist/`) to serve on the same origin; none: the API only |
| `DEVFLOW_GITHUB_WEBHOOK_SECRET` | (none)            | GitHub webhook secret (20+ characters); none: `/api/integrations/github` is off |
| `DEVFLOW_DEPLOY_TOKEN`    | (none)                  | Token CI sends to report deployments (20+ characters); none: that endpoint is off |
| `DEVFLOW_TEST_DB_NAME`    | `devflow_test`          | Database the integration tests use (and wipe)     |

**Before opening the API to a network:** serve it over HTTPS (behind a reverse proxy is fine), set
`DEVFLOW_SECURE_COOKIES=true`, set your own `DEVFLOW_DB_PASSWORD`, use the `prod` profile (the demo accounts'
password is public), and only then change `DEVFLOW_ADDRESS`. A reverse proxy must also pass WebSocket upgrades
on `/api/live` (and keep idle connections open for at least a minute); serve the app and the API on one origin,
or list the app's origin in `DEVFLOW_CORS_ORIGINS`, which the live endpoint also checks.

### Accounts and roles

Everyone signs in with their email and password. Passwords are stored only as salted BCrypt hashes.

| Role    | Can do |
| ------- | ------ |
| admin   | Everything below, plus add people, change roles, deactivate, reset passwords |
| manager | Create projects; run the projects they're members of (name, color, members, the leads' permissions), only those |
| member  | See and work in the projects they're a member of; their **project role** there decides the details |
| viewer  | See the projects they're a member of, change nothing (except marking their own notifications and conversations read) |

**Project roles and permissions.** Each project member can have a project role (Project Manager, Team Lead,
Tech Lead, Frontend/Backend Developer, UI/UX Designer, QA Engineer). `auth/ProjectPermissions.java` turns
the workspace role, membership, project roles and the membership's **restrictions**
(`project_members.restrictions`) into effective permissions per project (`projects.view`,
`projects.update`, `projects.manage_members`, `tasks.create|update|assign`,
`bugs.create|update|assign|triage|verify|close|reopen`, `qa.create|execute`, `chat.send|manage_channels`,
`releases.manage|deploy`). The table is in that class. Ownership (assignee, reporter, channel member) is
checked by the services through `ProjectPermissions.Result#hasOrOwns`. Workspace permissions
(`auth/Permission.java`): `projects.create`, `projects.manage_all`, `projects.work_in_any|own`,
`users.view|manage|deactivate|remove|restore`. `auth/AccessPolicy.java` checks
them before every read of a project's data and every change: someone who can't see a project gets **403**
("You're not a member of this project."), and its records are left out of lists, search and live updates.
Verifying a fix (`bugs.verify`) is never given by the workspace role alone. Roles and memberships are read
from the database on each request, so changes apply at once. There is always at least one active admin.

**Removing accounts** (`user/AccountLifecycle.java`, `user/AccountService.java`):

- **Deactivating** records `deactivated_at`. Reactivating clears it, so the 30 days start over.
- **Removal:** an account deactivated, without interruption, for at least 30 days can be removed by an admin.
  Removal is a soft deletion (`deleted_at`): the row stays, so tasks, comments, test runs and history keep the
  person's name. Removed accounts are hidden from the Team page's normal tabs and from every list of people you
  pick from. You can't add, assign or @mention them, but projects and tasks that already have them keep them.
- **Restore:** brings an account back as deactivated, with its original deactivation date.
- **What's refused:** removing yourself, removing an active account, removing before the 30 days, changing a
  removed account, and signing in to one. The last active admin can never be removed, because they can't be
  deactivated in the first place.
- **No automatic deletion:** nothing is ever deleted automatically, and nothing is ever deleted permanently.
- **Audit log:** every account operation is written in the same transaction to the admin-only audit log
  (`audit/`): created, role changed, deactivated, reactivated, password reset or changed, removed, restored,
  and the first admin's setup. So are membership changes: project members added or removed, project roles,
  member restrictions, and who is in a private channel (created, added, removed, left).

### Authorization (Phase 7)

How the API protects itself, whatever the client sends:

- **Authentication:** every `/api/**` endpoint needs a session, except checking the session, signing in, the
  health check and the two integration webhooks, which check a token or signature of their own.
  `ActiveAccountFilter` reads the account on every request and ends the session at once when the account is
  deactivated, removed, or its password changed afterwards.
- **The Android app** signs in with tokens instead of a session (`DeviceSessions`, `DeviceTokenFilter`; table
  `device_sessions`, `V14__device_sessions.sql`):
  - **Access token:** `Authorization: Bearer`, 15 minutes. A request with it counts as signed in exactly like
    one with a session, and passes the same `ActiveAccountFilter` check. It needs no CSRF token: a browser never
    adds that header by itself. The token is checked before CSRF and sign-out, and one that doesn't work is a 401,
    never a fallback to a cookie sent along.
  - **Refresh token:** replaced on every use. The phone is signed out after 7 days without one, and 30 days after
    signing in. Any earlier refresh token used again is a copy, and signs the phone out (earlier ones are kept as
    hashes in `device_session_old_tokens`). The exception is the one just replaced, within 60 s: that's a phone
    retrying after a lost answer. At most 10 signed-in phones per account: the oldest goes.
  - **Only SHA-256 hashes** of the tokens are stored (256 random bits each).
  - **Signed out (`revoked_reason`)** by signing out, "sign out other phones", a password change (except the
    phone it was changed on) or reset, deactivation and removal. A refresh checks the account like a request does.
  - **CORS:** the app's pages (`DEVFLOW_APP_ORIGINS`) may call the API without credentials, so no cookie is ever
    accepted from them. They may send `Authorization`, `Content-Type`, `Accept`, `Idempotency-Key`, `If-Match` and
    `Recorded-At`, and read `Idempotent-Replayed` and `Retry-After`. The live endpoint takes them with a one-time
    ticket only.
  - **Workspace's idle timeout:** browser sessions only. Phones follow the limits above.
- **Membership and permissions:** every service checks the signed-in user's effective permissions in the
  record's project (`AccessPolicy`, `ProjectPermissions`) before reading or changing it. Records of another
  project answer 403, or 404 for a private channel you're not in. Lists and search leave them out.
- **The role permission matrix:**
  - What each role gives is configurable by admins. It is stored in `role_permissions` (`RoleGrants`,
    `RoleGrantsStore`) and read once per request, so a change applies to everyone's next request.
  - A module's data also needs its view key in the record's project: `bugs.view`, `qa.view`, `chat.view`
    or `releases.view` (`AccessPolicy.requireModule`, `ProjectService.requireVisible(projectId, view)`). Each
    module action needs it too (`ProjectPermission.requiredView`).
  - Without the key the API answers 403, and lists, search, notifications, activity and live updates leave
    the module's records out.
- **Nothing is trusted from the client.**
  - The acting user, their role and permissions always come from the session and the database.
  - Ids in bodies are checked against the record's project: assignees, related tasks, releases, linked
    tests and channel members.
  - Fields the API doesn't accept, such as `projectId`, `reporterId` or `key` on a task, are ignored.
  - Unknown roles and permission keys are refused.
- **No privilege escalation:**
  - Only admins change workspace roles, and there's no role above admin to raise yourself to.
  - Nobody changes their own project role or restrictions.
  - Only managers and admins add or remove a Project Manager, or restrict a PM, manager or admin.
  - A project role never lifts a viewer.
  - No workspace role bypasses `bugs.verify` or a restriction.
- **Accounts:** each account action has its own key (`users.manage`, `users.deactivate`, `users.remove`,
  `users.restore`, all admin). Removal only applies to accounts deactivated for 30 days, never to yourself.
  The last active admin can't be demoted or deactivated. The admins are locked while that's checked
  (`UserRepository.lockUsableAdmins`), so two admins demoting each other at once can't leave none.
- **Directory:** `/api/users`, project members, notification actors and live updates carry no one else's
  email; only admins (`users.view`) and the person themselves see it.
- **Consistent errors:** 401 `{"detail": "Sign in to continue."}` and 403 with the reason, both as
  `application/problem+json`. A bad CSRF token is a 403 asking to reload. Every 403 from a service is logged
  (method, path, user, reason).
- **Revalidation:** roles, memberships and restrictions are read from the database on every request and every
  live event, so a change applies to the next request; the people affected get a live event to reload theirs.
- **Tested end to end:** `EndpointSecurityIT` lists every endpoint with who it's for, and fails when a new
  endpoint isn't added to it. It checks the following for every endpoint:
  - 401 without a session
  - nothing of a project for someone outside it
  - no changes by a viewer
  - nothing admin-only for members and managers

  It also checks request bodies, the last admin, account removal, emails and the audit of membership changes.

**Demo accounts** (`demo` profile only; every one uses the password `DevFlow-demo-2026`): Daniel Okafor
(admin), Sofia Alvarez (manager), Alex Rivera, Priya Natarajan and Marcus Chen (members), Hana Kim (viewer).
Emails are `firstname.lastname@devflow.example`.

**First admin of an empty database** (`prod` profile): set `DEVFLOW_ADMIN_EMAIL` and `DEVFLOW_ADMIN_PASSWORD`
and start the API. It creates that admin (or makes an existing person with that email an admin) only while no
admin can sign in; afterwards the settings are ignored, so remove them.

### Project groups on an existing database

`V10__project_groups.sql` only adds columns. New projects get their group when they are created; projects
made before need `scripts/backfill-project-groups.sql`, run by hand once V10 has run (start the backend once):

```bash
mysql -h <host> -P <port> -u <user> -p <database> < scripts/backfill-project-groups.sql
```

A public `#general` becomes the group; a project without one gets a new `#general`. No message or membership
changes, and running it again changes nothing. It lists every project and its group at the end.

### Demo data and an empty database

The `demo` profile (with `dev`: `SPRING_PROFILES_ACTIVE=dev,demo`) loads the same people, projects,
tasks, test runs, chat and notifications as the frontend's mock data. Its times are relative to when the
migration runs, so a new database looks current. For an empty database, use `dev` alone. `demo` is
refused with `uat` and `prod`: its accounts' password is public.
Choose before the first start: Flyway won't add the demo data to a database that already has newer migrations.

To start over with fresh demo data, drop and recreate the database, then start the API.

## Tests

```bash
./mvnw test      # unit tests, no database needed
./mvnw verify    # unit tests + integration tests against MySQL
```

The integration tests (`*IT.java`) run the whole API against the `devflow_test` database: create it and grant
the `devflow` user access, like `devflow` above. **Each test deletes and recreates every table in it**, and the
tests refuse to run on a database whose name doesn't end in `_test`. CI runs the same against a MySQL service
(`.github/workflows/ci.yml`).

## API

All paths start with `/api`. Request and response bodies are JSON (one upload endpoint is multipart).
The shapes are the ones the frontend services return today. Each `src/services/*.js` file names the
endpoints it maps to.

| Method | Path | Returns / does | Frontend service |
| ------ | ---- | -------------- | ---------------- |
| GET    | `/auth/session` | `{ authenticated, user, permissions }`; always 200. Also sets the `XSRF-TOKEN` cookie | `authService.fetchSession` |
| POST   | `/auth/login` | `{ email, password }`; starts a session, same answer as `/auth/session`. 401 wrong credentials, 429 too many attempts | `authService.signIn` |
| POST   | `/auth/logout` | Ends the session; **204** | `authService.signOut` |
| PUT    | `/auth/password` | `{ currentPassword, newPassword }`; **204**, keeps this session, signs out the others (phones included) | `authService.changePassword` |
| POST   | `/auth/device/login` | Android app: `{ email, password, deviceName }`; `{ accessToken, refreshToken, expiresIn, session }`. Same checks and limits as `/auth/login`; no cookie | `deviceSession.signIn` |
| POST   | `/auth/device/refresh` | Android app: `{ refreshToken }`; a new pair of tokens (the old ones stop working). **401**: sign in again | `deviceSession` |
| POST   | `/auth/device/logout` | Android app: `{ refreshToken }`; both tokens stop working; always **204** | `deviceSession.signOut` |
| POST   | `/auth/device/sign-out-others` | Signs out your phones: all of them from a browser, the others from the app; `{ signedOut }` | `authService.signOutOtherDevices` |
| POST   | `/auth/device/live-ticket` | Android app: `{ ticket, expiresIn }`, opens `/api/live?ticket=...` once, within 30 s | `deviceSession.liveAddress` |
| POST   | `/admin/users` | Admins: creates an account `{ name, email, title, role, password }` | `accountService.createAccount` |
| PATCH  | `/admin/users/{userId}` | Admins: `{ role?, active? }` | `accountService.updateAccount` |
| PUT    | `/admin/users/{userId}/password` | Admins: `{ password }`; **204**, signs that person out | `accountService.resetPassword` |
| GET    | `/admin/users?status=&q=&role=&eligibleOnly=&page=&size=` | Admins: one page of a Team tab (`active`, `deactivated`, `removed`), by name, with `counts` per tab. Each account has `deactivatedAt`, `removedAt`, `removableFrom`, `eligibleForRemoval` | `accountService.fetchAccounts` |
| DELETE | `/admin/users/{userId}` | Admins: soft-removes an account deactivated 30+ days ago; **409** otherwise | `accountService.removeAccount` |
| POST   | `/admin/users/{userId}/restore` | Admins: back from removed, as deactivated | `accountService.restoreAccount` |
| GET    | `/admin/audit-log?userId=&page=&size=` | Admins: account operations, newest first | `accountService.fetchAccountHistory` |
| GET    | `/me` | The signed-in user | (the session answer has it too) |
| PATCH  | `/me` | Your own `{ name?, title?, avatarColor? }`; email and role can't change here | `settingsService.updateProfile` |
| GET    | `/me/preferences` | Your notification settings `{ assigned, mentions, discussions, bugUpdates, meetings }` (`meetings`: invites, changes, cancellations, reminders and follow-up reminders) | `settingsService.fetchPreferences` |
| PATCH  | `/me/preferences` | Any of those; a kind that's off isn't created for you | `settingsService.updatePreferences` |
| GET    | `/workspace` | `{ name, sessionTimeoutMinutes }`, for every signed-in page | `settingsService.fetchWorkspace` |
| GET    | `/admin/settings` | Admins (`settings.manage_system`): the workspace settings, the timeout choices and a read-only `security` overview | `settingsService.fetchSystemSettings` |
| PATCH  | `/admin/settings` | Admins: `{ workspaceName?, sessionTimeoutMinutes? }` (60, 240, 480, 720 or 1440); audited, `workspace.saved` live | `settingsService.updateSystemSettings` |
| GET    | `/users` | Everyone in the workspace, by name, with `role`, `active`, `removed` (removed people stay, for history) and `canWork` (their role may work in their projects, per the role permission matrix: who pickers offer) | `workspaceService.fetchUsers` |
| GET    | `/projects` | The projects you can see, by name, each with `memberIds` and `memberRoles` (`{ userId: projectRole }`) | `workspaceService.fetchProjects` |
| GET    | `/admin/permissions` | The role permission matrix: `{ workspace: { admin: [keys]... }, inProjects: { admin: [keys]... }, projectRoles: { project_manager: [keys]..., none: [keys] }, locked, adminOnly, canManage, version }` (`version`: a fingerprint of the matrix). For `permissions.view`, or whoever manages some project's members (the members dialog previews what roles give); 403 for others | `permissionService.fetchPermissionMatrix` |
| PUT    | `/admin/permissions` | `permissions.manage` (only the admin role): `{ workspace, inProjects, projectRoles, version? }`, the whole matrix with every role. 409 when `version` isn't the stored matrix's any more (another admin saved meanwhile: nothing is overwritten). 400 `{ errors: { permissions } }` for a missing or unknown role, an unknown key, `projects.view` in a project role, or a broken guardrail (the admin role keeps `users.view`, `users.manage`, `permissions.*`; only it can have `permissions.*`). Audited as `permissions.changed` (in as many entries as the change needs, nothing cut off); `permissions.changed` live | `permissionService.updatePermissionMatrix` |
| GET    | `/projects/permissions` | Your permissions in each project you can see: `{ projectId: ["projects.view", "tasks.update", ...] }` | `workspaceService.fetchProjectPermissions` |
| POST   | `/projects` | Creates a project (`{ name, key, description, color, memberIds }`), id `p-<key>` | `projectService.createProject` |
| PATCH  | `/projects/{projectId}` | Changes name, description, color, memberIds or `meetingUrl` (the key can't change). Members who stay keep their project role; new ones have none. `meetingUrl`, the project's call link: `settings.manage_project` only; https to Google Meet, Microsoft Teams, Zoom (and `*.zoom.us`) or Jitsi, up to 2048 characters (`MeetingLinks`); `null` or `""` removes it | `projectService.updateProject` |
| PUT    | `/projects/{projectId}/members` | `{ members: [{ userId, projectRole, restrictions? }] }`, the whole list in order; `restrictions` are permission keys turned off for that member (left out: unchanged; not `projects.view`). Managers, admins and the project's Project Manager or Team Lead. **403** when changing your own role or restrictions, or (not a manager/admin) adding, changing or removing a Project Manager, or restricting a Project Manager, manager or admin. Audited | `projectService.updateProjectMembers` |
| GET    | `/projects/stats` | Task counts per project | `projectService.fetchProjectStats` |
| GET    | `/projects/{projectId}/members` | The project's members, in order | dashboard |
| GET    | `/projects/{projectId}/tasks` | The project's tasks | `taskService.fetchProjectTasks`, dashboard |
| GET    | `/tasks?assigneeId={userId}` | Tasks assigned to someone, in every project | `taskService.fetchAssignedTasks` |
| GET    | `/tasks/{taskId}` | One task, where you can see it in its project's list (a bug also needs `bugs.view`); **404** otherwise, as if it didn't exist | `taskService` |
| POST   | `/projects/{projectId}/tasks` | Creates a task with the next key (WEB-153). Optional `Recorded-At` (see Concurrency and retries) | `taskService.createTask` |
| PATCH  | `/tasks/{taskId}` | Changes any task form field. Optional `If-Match: "<version>"`: **409** `version_conflict` with the latest task in `current` when it was saved since (see Concurrency and retries) | `taskService.updateTask` |
| GET    | `/projects/{projectId}/sprints/current` | The sprint running today, or **204** if none | dashboard |
| GET    | `/projects/{projectId}/activity?limit=20` | Activity feed, newest first (limit 1–100) | dashboard |
| GET    | `/projects/{projectId}/qa/summary` | Counts by each case's newest result, or **204** if nothing has run | dashboard |
| GET    | `/projects/{projectId}/test-cases` | Test cases with their steps | `qaService.fetchProjectQa` |
| GET    | `/projects/{projectId}/test-results` | Results with evidence, oldest first | `qaService.fetchProjectQa` |
| POST   | `/projects/{projectId}/test-cases` | Creates a test case with the next key (TC-343) | `qaService.createTestCase` |
| PATCH  | `/test-cases/{testCaseId}` | Changes any test case form field | `qaService.updateTestCase` |
| POST   | `/test-cases/{testCaseId}/results` | Records a result and does the bug handoff; returns `{ result, bugTask }`. Optional `expectedTestCaseUpdatedAt`: **409** `version_conflict` with the test case in `current` when it was changed since | `qaService.recordTestResult` |
| GET    | `/evidence/{evidenceId}/content` | Downloads an evidence file | evidence links |
| GET    | `/projects/{projectId}/channels` | Channels you can see (public ones, and private ones you're in) with `isPrivate`, `isProjectGroup` (the project's own group, made with the project), `memberIds` and your `messageCount`, `lastMessageAt`, `unreadCount`, `unreadMentionCount` | `chatService.fetchProjectChat` |
| POST   | `/projects/{projectId}/channels` | Creates a channel (`{ name, description, isPrivate, memberIds }`; a private one starts with you and `memberIds`, who must be on the project) | `chatService.createChannel` |
| PUT    | `/channels/{channelId}/members` | A private channel's members (`{ memberIds }`), changed by its members; leaving yourself out leaves it. A private channel you're not in answers **404** everywhere, admins included | `chatService.updateChannelMembers` |
| GET    | `/projects/{projectId}/discussions` | Tasks that have messages, with the same counts, most recent first | `chatService.fetchProjectChat` |
| GET    | `/channels/{channelId}/messages`, `/tasks/{taskId}/messages` | `{ messages, lastReadAt }`; a message's `kind` is `user`, or `system` for DevFlow Bot ("Project created"); a bot message may have a `linkUrl` it offers as a button (a call link) | `chatService.fetchConversation` |
| POST   | `/channels/{channelId}/messages`, `/tasks/{taskId}/messages` | Posts `{ body }`; returns `{ message, notifiedUserIds }` | `chatService.postMessage` |
| PUT    | `/channels/{channelId}/read`, `/tasks/{taskId}/read` | Marks the conversation (and your notifications about it) read; returns `{ lastReadAt }` | `chatService.markConversationRead` |
| GET    | `/notifications` | Your notifications, newest first, each with its `actor`. `meeting_followup`: DevFlow's reminder about an action item or standup blocker due tomorrow or overdue (`message` "Action item due tomorrow", `target` the item, `excerpt` the meeting and date); its `subject` `{ type: meeting, meetingId, minutesDate }` opens the minutes | `notificationService.fetchNotifications` |
| PATCH  | `/notifications` | `{ ids, read: true }`; returns `{ ids }` that changed | `notificationService.markNotificationsRead` |
| GET    | `/live` | WebSocket: pushes every saved change (see Live updates) | `liveService.js` |
| GET    | `/projects/{projectId}/releases` | The project's releases, newest first | `releaseService.fetchProjectReleases` |
| POST   | `/projects/{projectId}/releases` | Managers and admins: `{ version, name, description, targetDate }` | `releaseService.createRelease` |
| PATCH  | `/releases/{releaseId}` | Managers and admins: any of those fields | `releaseService.updateRelease` |
| GET    | `/projects/{projectId}/deployments` | The project's deployments, newest first | `releaseService.fetchProjectReleases` |
| POST   | `/releases/{releaseId}/deployments` | Managers and admins: `{ environment, status, commitSha, url, notes }`; environment development, staging, uat or production; a successful production one ships the release | `releaseService.recordDeployment` |
| PATCH  | `/tasks/{taskId}` | Also takes `releaseId` (a planned release of the task's project, or `null`) | `taskService.updateTask` |
| GET    | `/projects/{projectId}/git-links`, `/tasks/{taskId}/git-links` | Commits and pull requests linked to tasks | `releaseService` |
| GET    | `/tasks/{taskId}/handoff` | The story's or task's Dev → QA handoff; **204** when none was written (always for a bug) | `handoffService.fetchTaskHandoff` |
| PUT    | `/tasks/{taskId}/handoff` | Writes or replaces it (`tasks.update`, works in the project): `{ whatChanged, howToTest, environment, notes }`; environment development, staging, uat or null. **400** for a bug | `handoffService.saveTaskHandoff` |
| GET    | `/projects/{projectId}/handoffs` | The project's handoffs (stories and tasks) | `releaseService.fetchProjectDelivery` |
| GET    | `/bugs?projectId=&q=&status=&severity=&priority=&assigneeId=&sort=&page=&size=` | One page of bugs in a project (or `projectId=all`), with `counts` (total, open, inProgress, resolved). `sort`: newest, oldest, severity, updated; `assigneeId` can be `unassigned`; size 1–50 | `bugService.fetchBugs` |
| POST   | `/projects/{projectId}/bugs` | Reports a bug: `{ title, description, stepsToReproduce, expectedResult, actualResult, severity, priority, environment, browserDevice, assigneeId, relatedTaskId }`. The key and reporter are set by the server | `bugService.createBug` |
| GET    | `/bugs/{key}` | The bug with its attachments, `availableActions` (the steps you can take now), `canEdit` and `version` (its task's; list rows have it too) | `bugService.fetchBug` |
| PATCH  | `/bugs/{key}` | Changes any form field; **409** when closed. Optional `If-Match: "<version>"`: **409** `version_conflict` with the latest bug in `current` when it was saved since | `bugService.updateBug` |
| POST   | `/bugs/{key}/transitions` | `{ action, expectedStatus, note }`: triage, start, submit_for_qa, start_qa, pass_qa, fail_qa, close, reopen. **403** not yours to take, **409** not at that step, **400** missing note or assignee. Moved since `expectedStatus`, or saved since an optional `If-Match`: **409** `version_conflict` with the latest bug in `current` | `bugService.transitionBug` |
| GET    | `/bugs/{key}/history` | The bug's history, oldest first | `bugService.fetchBugHistory` |
| POST   | `/bugs/{key}/attachments` | Multipart, one `files` part per file (same types and limits as evidence; up to 20 per bug) | `bugService.attachFiles` |
| GET    | `/bug-attachments/{id}/content` | Downloads an attachment (sandboxed, nosniff) | attachment links |
| GET    | `/tasks/{taskId}/test-results` | Test results that found, retested or reopened this bug: `[{ result, testCaseKey, testCaseTitle }]` | `bugService.fetchBugTestResults` |
| GET    | `/projects/{projectId}/meetings?from=&to=` | `meetings.view`: the meetings with an occurrence in [from, to) (ISO instants; default the next 14 days, at most 62), each with those `occurrences`, by first occurrence. Cancelled meetings aren't listed. A meeting: `{ id, projectId, title, agenda, agendaItems, startsAt, timeZone, durationMinutes, repeat (none, weekdays, weekly), allMembers, attendeeIds, url (its own link), joinUrl (its own, else the project's), createdBy, cancelledAt, version, occurrences }` | `meetingService.fetchProjectMeetings` |
| POST   | `/projects/{projectId}/meetings` | `meetings.manage`: `{ title, agenda, startsAt, timeZone, durationMinutes, repeat, allMembers, attendeeIds, url, agendaItems, meetingType, sprintId }`. `meetingType`: general (default), standup, bug_review or sprint_review; a Sprint Review needs `sprintId`, one of the project's sprints. `agenda` is free text (the form's "Description", up to 2000). `agendaItems` (optional): the agenda in order, up to 20 `{ title (required, up to 120), description (up to 1000), durationMinutes (null, or a whole number 1 to 480) }`; errors are keyed `agendaItems.0.title` and so on. Posts it in the project group, records activity, notifies the people invited (`meeting_invite`) | `meetingService.createMeeting` |
| GET    | `/meetings/upcoming?from=&to=` | Your meetings across the projects whose Meetings you see (default the next 24 hours, at most 14 days): the dashboard's "Today's meetings" | `meetingService.fetchUpcomingMeetings` |
| GET    | `/meetings/{meetingId}` | One meeting, with its occurrences in the next 14 days (cancelled ones too) | `meetingService.fetchMeeting` |
| PATCH  | `/meetings/{meetingId}` | `meetings.manage`: any of the fields above. `agendaItems` replaces the whole agenda (add, edit, remove and reorder by sending the new list; `[]` clears it), in one transaction with the rest. A changed start, zone or repeat can't be in the past. Notifies the people added, and everyone invited when the time changes (changing only the agenda notifies nobody). **409** when cancelled; optional `If-Match: "<version>"`: **409** `version_conflict` with the meeting in `current` | `meetingService.updateMeeting` |
| POST   | `/meetings/{meetingId}/cancel` | `meetings.manage`: cancels every occurrence, notifies everyone invited, posts in the project group. Cancelling again changes nothing. Optional `If-Match` as for PATCH | `meetingService.cancelMeeting` |
| GET    | `/meetings/{meetingId}/work-items` | `meetings.view`: the tasks, stories and bugs linked to the meeting, in link order: `{ taskId, projectId, key, title, type, status, bugStatus, priority, severity, assigneeId, dueDate, linkedBy, linkedAt }` (`bugStatus` and `severity` for bugs only). Bugs are left out for people without `bugs.view` | `meetingService.fetchMeetingWorkItems` |
| POST   | `/meetings/{meetingId}/work-items` | `meetings.manage`: links `{ taskIds }` (1 to 50; at most 100 per meeting) from the meeting's own project, in one transaction; ones already linked are skipped. Returns the list. **404** for a task or bug you can't see (a bug needs `bugs.view`), **400** for one from another project, **409** when the meeting is cancelled. Activity, the `meeting.work_items` live event, and a `meeting_work` notification to each newly linked item's assignee | `meetingService.linkMeetingWorkItems` |
| DELETE | `/meetings/{meetingId}/work-items/{taskId}` | `meetings.manage`: unlinks it (**204**). Only the link goes: the task, its status, assignee, comments and history are untouched. **404** when it isn't linked (or you can't see it), **409** when the meeting is cancelled | `meetingService.unlinkMeetingWorkItem` |
| GET    | `/tasks/{taskId}/meetings` | The meetings a task, story or bug is linked to, each with its next start (however far ahead) as its only occurrence (`[]` when it's over or cancelled); upcoming first (soonest first), then the rest (most recent first). **404** when you can't see the item; `[]` without `meetings.view` in its project | `meetingService.fetchTaskMeetings` |
| GET    | `/projects/{projectId}/sprints` | The project's sprints, the latest to start first `[{ id, projectId, name, goal, startDate, endDate }]` (sprints are read-only: DevFlow has no sprint planning yet) | Sprint Review's sprint picker |
| GET    | `/meetings/{meetingId}/standup?date=` | `meetings.view`, a Daily Standup: one standup day (default its latest up to today; one of its last 14): `{ date, days, canSeeAll, canSubmit, participantIds, summary, updates, blockers }`. `summary` counts the records (participants, submitted, pending, completed and planned tasks, active blockers, need help). Updates and blockers only for its participants, organizer and `meetings.manage` (others: counts only). **404** for another kind of meeting | `meetingWorkflowService.fetchStandup` |
| PUT    | `/meetings/{meetingId}/standup/{date}/mine` | `meetings.participate` and invited: posts or edits **your own** update for the day `{ yesterday, today, notes, needsHelp, completedTaskIds, todayTaskIds }` (one per person per day; up to 20 tasks of each kind, from the meeting's project, that you can see). Never changes a task. Optional `If-Match` (the update's version). **409** when cancelled | `meetingWorkflowService.saveMyStandupUpdate` |
| POST   | `/meetings/{meetingId}/standup/{date}/blockers` | `meetings.participate` and invited: reports a blocker `{ description, taskId, responsibleId, followUpDate }` (no issue is created). The responsible person gets a `meeting_action` notification | `meetingWorkflowService.addStandupBlocker` |
| PATCH  | `/standup-blockers/{blockerId}` | Its reporter, who's responsible for it, or `meetings.manage`: any of `description, taskId, responsibleId, followUpDate`, and `resolved` (`true` needs `resolution`; `false` reopens). Optional `If-Match` | `meetingWorkflowService.updateStandupBlocker` |
| GET    | `/meetings/{meetingId}/bug-review` | `meetings.view` + `bugs.view`, a Bug Review: the bugs under review (the bugs linked to it, plus any it decided on) with their own details and the review's decision, a `summary` and what you may do (`canPropose`, `canApprove`, `canAddBugs`) | `meetingWorkflowService.fetchBugReview` |
| PUT    | `/meetings/{meetingId}/bug-review/{taskId}/decision` | `meetings.participate`, invited or the organizer: records the decision `{ decision, discussion, followUp, proposedSeverity, proposedPriority, proposedAssigneeId, targetDate }` (decisions: confirmed, ready_for_development, needs_investigation, duplicate, cannot_reproduce, expected_behavior, deferred, rejected; rejecting needs `bugs.triage`). A proposal only: the bug doesn't change. **409** once approved; optional `If-Match` | `meetingWorkflowService.saveBugDecision` |
| POST   | `/meetings/{meetingId}/bug-review/{taskId}/decision/approve` | `bugs.triage`: approves it (still no change to the bug). The developer gets a `meeting_action` notification | `meetingWorkflowService.approveBugDecision` |
| POST   | `/meetings/{meetingId}/bug-review/{taskId}/decision/apply` | `bugs.update`, an approved decision: makes the proposed severity, priority and developer changes, and triages an open confirmed bug, through the bug's own rules and your own permissions (refused, with nothing recorded, otherwise). Never closes a bug; the target date stays on the decision | `meetingWorkflowService.applyBugDecision` |
| GET    | `/meetings/{meetingId}/sprint-review` | `meetings.view`, a Sprint Review: its sprint's facts from the records: `progress` (the tasks in that sprint by status; blocked = an unresolved standup blocker), `completed` (with when they were moved to Done), `pending`, `qa` (test cases linked to those tasks by their newest result; `passRate` of executed tests only, `null` when none ran; null without `qa.view`), `blockers` and every `assessment` (newest first). Bugs are left out without `bugs.view` | `meetingWorkflowService.fetchSprintReview` |
| POST   | `/meetings/{meetingId}/sprint-review/assessments` | `meetings.manage`: records a release readiness assessment `{ result, justification, concerns, developmentNotes, qaNotes, bugNotes, blockerNotes, deploymentNotes }` (results: ready, ready_with_known_issues (needs concerns), not_ready, pending_review). Never changes a release or deployment. The organizer gets a `meeting_action` notification | `meetingWorkflowService.recordAssessment` |
| POST   | `/meetings/{meetingId}/sprint-review/assessments/{assessmentId}/approve` | `releases.manage`: approves the newest assessment `{ notes }` (**409** for an older or approved one) | `meetingWorkflowService.approveAssessment` |
| GET    | `/meetings/{meetingId}/attachments` | `meetings.view`: the meeting's files, newest first `{ meetingId, canUpload, maxPerMeeting, maxPerUpload, maxFileMb, attachments: [{ id, meetingId, name, extension, contentType, size, uploadedById, createdAt, url, downloadUrl, preview, canDelete }] }` (`preview`: image, pdf or null) | `meetingService.fetchMeetingAttachments` |
| POST   | `/meetings/{meetingId}/attachments` | Attaches the multipart `files` parts (1 to 6, up to 10 MB each, at most 20 per meeting), all or none (**201**, the list). Images, videos, PDFs, text files, `.docx`, `.xlsx`, `.pptx` and `.csv`; the type comes from the extension and the first bytes must match it; the same file (SHA-256) can't be attached to a meeting twice. `meetings.manage`, or `meetings.participate` and invited to it (or its organizer); **409** when the meeting is cancelled. Activity, the `meeting.attachments` live event, and one `meeting_file` notification to each person invited and the organizer (none with `?notify=false`: see `/announce`) | `meetingService.uploadMeetingAttachment` |
| POST   | `/meetings/{meetingId}/attachments/announce` | `{ attachmentIds }`: one `meeting_file` notification (to each person invited and the organizer) about your own files of this meeting that were attached with `?notify=false` and not announced yet; others are ignored (**204**). DevFlow's page uploads files one by one with `?notify=false`, then announces them together | `meetingService.announceMeetingAttachments` |
| GET    | `/meeting-attachments/{id}` | `meetings.view` on its meeting: one file's details | |
| GET    | `/meeting-attachments/{id}/content` | `meetings.view` on its meeting: the file (sandboxed, nosniff). Shown in the browser, or saved with `?download=true`; Word, Excel, PowerPoint and CSV files are always saved. **404** when it (or its bytes) are gone | attachment links |
| DELETE | `/meeting-attachments/{id}` | Removes it and its bytes (**204**): `meetings.manage`, or `meetings.participate` and its uploader or the meeting's organizer. **409** when the meeting is cancelled. Activity and live; no notification | `meetingService.deleteMeetingAttachment` |
| GET    | `/meetings/{meetingId}/minutes` | `meetings.view`: the dates the meeting met (the last 180 days, latest 30) and its next one, newest first, each with its minutes `{ id, status, revision, revisionInProgress, ... }` (drafts only for people who may write them) and uploaded minutes documents; `canWrite`, `canManage` | `meetingMinutesService.fetchMinutesOverview` |
| GET    | `/meetings/{meetingId}/history?before=&limit=` | `meetings.view`: what happened to the meeting, newest first, `limit` (1–100, default 30) at a time: `{ meetingId, entries: [{ id, actorId, action, target, detail, createdAt }], nextCursor }` (pass `nextCursor` as `before` for the page after). The meeting's entries of the project's activity feed (`activity.meeting_id`), plus when it was scheduled and cancelled from the meeting itself when the feed has no entry for that. An edit's entry says what changed ("renamed from “Prep”; moved to ...; invited Hana Kim; edited the agenda"). Entries about a bug are left out for people without `bugs.view` | `meetingService.fetchMeetingHistory` |
| GET    | `/projects/{projectId}/meetings/past?before=` | `meetings.view`: the occurrences that are over in the 30 days before `before` (an ISO instant; default now), newest first (at most 300); a window with none looks further back (up to 12 windows). Cancelled one-off meetings too (`cancelled`); a cancelled series stops at its cancellation. Each: `{ meetingId, title, meetingType, startsAt, durationMinutes, timeZone, date, cancelled, minutes: { status draft\|published\|archived, revision } \| null, decisions, actionItems, openActionItems }` (drafts only for people who may write them). `nextBefore`: pass it as `before` for earlier ones (null: none) | `meetingService.fetchPastMeetings` |
| GET    | `/projects/{projectId}/meeting-templates` | `meetings.view`: the project's meeting templates, by name: `{ projectId, items, canManage }`. A template: `{ id, projectId, name, purpose, meetingType, title, agenda, agendaItems, durationMinutes, repeat, startTime ("HH:mm" or null), timeZone, allMembers, attendeeIds, url, createdBy, createdAt, updatedBy, updatedAt, version }` | `meetingTemplateService.fetchMeetingTemplates` |
| POST   | `/projects/{projectId}/meeting-templates` | `meetings.manage`: saves a template (**201**): `{ name (up to 80, unique in the project, any case), purpose (up to 500), meetingType, title, agenda, agendaItems, durationMinutes, repeat, startTime, timeZone, allMembers, attendeeIds (project members), url }`, with the meeting form's rules and no date (a Sprint Review's sprint is chosen when scheduling). Up to 50 per project (**409** beyond). Activity and the `meeting.templates` live event; no notification | `meetingTemplateService.createMeetingTemplate` |
| GET    | `/meeting-templates/{id}` | `meetings.view` on its project: one template | |
| PUT    | `/meeting-templates/{id}` | `meetings.manage`: replaces it (If-Match; **409** `version_conflict` with the current one). Meetings scheduled from it don't change | `meetingTemplateService.updateMeetingTemplate` |
| DELETE | `/meeting-templates/{id}` | `meetings.manage`: deletes it (If-Match; **204**). Meetings scheduled from it stay as they are | `meetingTemplateService.deleteMeetingTemplate` |
| GET    | `/meetings/{meetingId}/minutes/{date}` | One date's minutes: `published` (latest revision: `{ revision, content, publishedBy, publishedAt }`), `draft` (writers only), `revisions`, `items` (published action items' progress), `tasks` (linked tasks you can see), `files`, `permissions`, `version`. **404** when there are none (or only a draft you can't see) | `meetingMinutesService.fetchMinutes` |
| GET    | `/meetings/{meetingId}/minutes/{date}/template` | Writers: new minutes filled in from the meeting (title, times, organizer, the people invited, agenda topics, next date) | `meetingMinutesService.fetchMinutesTemplate` |
| POST   | `/meetings/{meetingId}/minutes/{date}` | Writers (`meetings.manage`, or `meetings.participate` and the organizer or invited): starts the date's minutes as a draft `{ content }` (**201**). **400** for a date the meeting didn't meet, **409** when the date has minutes or the meeting is cancelled | `meetingMinutesService.createMinutes` |
| POST   | `/meetings/{meetingId}/minutes/{date}/documents` | Organizers and meetings managers: uploads minutes documents (multipart `files`: PDF, .docx or text; `.doc` refused), listed with the minutes, not in Attachments. Notifies (`meeting_minutes`) and DevFlow Bot posts a link | `meetingMinutesService.uploadMinutesDocument` |
| PUT    | `/meeting-minutes/{id}/draft` | Writers: saves the draft `{ content }` (If-Match; **409** `version_conflict` with the current minutes). **409** when published without a revision in progress, or archived. No notification | `meetingMinutesService.saveMinutesDraft` |
| POST   | `/meeting-minutes/{id}/publish` | Organizers and meetings managers: publishes the draft as the next revision (kept as published, never changed); status `published` (1) or `revised` (2+). Its decisions go into the project's Decision Log (a new entry each, dated the meeting's date, decided by its attendees; one a revision removes is withdrawn, and comes back if a later revision has it again); `decisionNumbers` in the minutes link to them. Notifies the people invited and attendees (`meeting_minutes`), owners of newly assigned action items (`meeting_action`, instead), and DevFlow Bot posts a link in the project group | `meetingMinutesService.publishMinutes` |
| POST   | `/meeting-minutes/{id}/revise` | Writers: starts a revision (a draft copy of the published version, with its items' progress); the published version stays | `meetingMinutesService.reviseMinutes` |
| DELETE | `/meeting-minutes/{id}/draft` | Discards the revision in progress (writers), or deletes never-published minutes (managers, or whoever started them) (**204**) | `meetingMinutesService.discardMinutesDraft` |
| POST   | `/meeting-minutes/{id}/archive` | Organizers and meetings managers: archives published minutes (read-only, still readable) | `meetingMinutesService.archiveMinutes` |
| GET    | `/meeting-minutes/{id}/revisions/{revision}` | `meetings.view`: a published version, as it was | `meetingMinutesService.fetchMinutesRevision` |
| PATCH  | `/meeting-minutes/{id}/action-items/{itemId}` | A published action item's status `{ status }` (open, in_progress, done, cancelled), without a new revision: its owner or a writer. **409** for an item that follows a linked task, or archived minutes | `meetingMinutesService.updateMinutesItem` |
| GET    | `/meeting-minutes/{id}/export?format=pdf\|docx` | `meetings.view`: the latest revision as PDF (A4, Noto Sans) or Word, saved (attachment, nosniff); `&revision=n` an earlier one; `&draft=true` the draft (writers; marked DRAFT) | export links |
| GET    | `/projects/{projectId}/decisions?q=&status=&source=&meetingId=&from=&to=` | `meetings.view`: the project's Decision Log, newest decision first (at most 500; `total`, `truncated`, `canManage`). `q` searches what was decided and why; `status` is active, superseded, reversed or withdrawn (several, comma-separated); `source` manual or minutes; `from`/`to` dates. A decision: `{ id, number, title, rationale, decidedOn, deciderIds, source, meetingId, meetingTitle, occurrenceDate, minutesId, minutesRevision, status, statusReason, supersededBy, supersedes, tasks, hiddenTaskCount, recordedBy, recordedAt, version, canEdit, canEditText, ... }` (linked bugs only for people with `bugs.view`; the others are counted in `hiddenTaskCount`) | `decisionService.fetchDecisions` |
| POST   | `/projects/{projectId}/decisions` | `meetings.manage`: records `{ title (up to 1000), rationale (up to 4000), decidedOn (not in the future), deciderIds (project members), taskIds (up to 50, same project), meetingId (optional, same project), supersedesId (optional: an active decision it replaces, which becomes superseded) }` (**201**), numbered #1, #2... per project. **404** for a task or bug you can't see, **400** for one of another project. Activity and the `meeting.decisions` live event; no notification | `decisionService.createDecision` |
| GET    | `/decisions/{id}` | `meetings.view` on its project: one decision | `decisionService.fetchDecision` |
| PUT    | `/decisions/{id}` | `meetings.manage`: edits it (If-Match; **409** `version_conflict` with the current one). A decision from the minutes keeps their title, date and meeting (**400** when they're changed); its rationale, deciders and links can change. Linked bugs the editor can't see stay linked. **409** for a withdrawn one | `decisionService.updateDecision` |
| POST   | `/decisions/{id}/status` | `meetings.manage`: `{ status: active \| superseded \| reversed, reason, supersededById }` (If-Match). Reversed needs a reason; superseded needs the decision that replaced it (same project, not withdrawn, no loops). Withdrawn is set only by the minutes; **409** when it's already that status, or for a withdrawn decision. Nothing is ever deleted | `decisionService.changeDecisionStatus` |
| POST   | `/projects/{projectId}/calls` | `meetings.start_call` (viewers too, by default): announces a call on the project's call link (DevFlow Bot's "Name started a call." with a Join button in the project group, activity, `call.started` live; no stored notification). **409** without a call link, **429** (`Retry-After`) within 3 minutes of the project's last call | `meetingService.startCall` |
| GET    | `/projects/{projectId}/calls/latest` | Who last started a call and when `{ id, projectId, startedBy, startedByName, url, startedAt }`, or **204**. DevFlow doesn't know who is in a call | `meetingService.fetchLatestCall` |
| GET    | `/search?q=&limit=5` | Global search: tasks, bugs, projects, people (active only), test cases and releases. Up to `limit` (1–10) per type, exact IDs first; `truncated` lists types with more. Under 2 characters: no results; over 100: **400** | `searchService.search` |
| GET    | `/health` | `{ status: "up" }`, or 503 when the database can't be reached. **No sign-in** | uptime checks |
| POST   | `/integrations/github` | GitHub webhook (push, pull_request). **No session**: signed with the webhook secret | GitHub |
| POST   | `/integrations/deployments` | CI: `{ project, version, environment, status, commitSha, url, notes }`. **No session**: `Authorization: Bearer <deploy token>` | your pipeline |

### Conventions

- **Times** are UTC with milliseconds, exactly like JavaScript's `toISOString()`: `2026-10-27T09:15:00.000Z`.
  Dates are `YYYY-MM-DD`. IDs are strings (`t-142`, or a prefix plus a UUID for new records).
- **PATCH** changes only the fields in the body. A field sent as `null` is cleared.
- **Errors** are [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem details. `detail` is a message
  that can be shown to the user as is. Validation errors (400) also have `errors`, with the same
  `{ fieldName: message }` shape and wording as the frontend validators, for example:

  ```json
  { "status": 400, "title": "Bad Request", "detail": "Enter a title.",
    "errors": { "title": "Enter a title.", "priority": "Choose a priority." } }
  ```

  Other statuses: 401 (not signed in, or the session ended), 403 (your role can't do this, or the CSRF token is
  missing), 404 (no such project, task, ...), 409 (two saves collided at the same moment, or the record isn't in
  a state that allows it, e.g. removing an account too soon), 413 (upload too large), 429 (too many sign-in
  attempts; `Retry-After` says when to try again).

  Every error also has a **`code`**, a stable reason for clients that act on errors without a person reading
  them (the wording of `detail` may change, the code doesn't):

  | Status | `code` |
  |---|---|
  | 400 | `validation_failed` (with `errors`), `invalid_request` (unreadable body or parameter), `invalid_idempotency_key` |
  | 401 | `unauthorized` |
  | 403 | `not_member` (not on the project), `read_only` (a workspace role that can't make changes), `restricted` (turned off for this member), `module_unavailable` (the role can't see that module there), `csrf_failed`, `forbidden` (anything else the roles don't allow) |
  | 404 | `not_found` |
  | 409 | `version_conflict` (changed since the version you edited), `write_conflict` (collided with a change saved at the same moment; trying again usually works), `idempotency_in_progress`, `conflict` (the record's state doesn't allow it) |
  | 413 | `upload_too_large` |
  | 422 | `idempotency_key_reused` |
  | 429 | `rate_limited` |
  | 500 | `server_error` |

  Spring's own errors (unknown URL, wrong method...) get a code from their status (`http_405` for one with none above).
- **Concurrency and retries** (for clients that change things offline and sync later, like the Android app;
  the web app uses neither):
  - Tasks have a `version` that goes up with every saved change. Send it back as `If-Match: "3"` with
    `PATCH /tasks/{taskId}`: if the task was saved since, nothing changes and the answer is **409**
    `version_conflict` with the latest task in `current`. Without If-Match (or with `*`) the change applies to
    the latest task. Either way, edits of the same task made at the same moment apply one after the other.
  - Bugs have their task's `version` (it also goes up when files are attached), taken the same way by
    `PATCH /bugs/{key}` and `POST /bugs/{key}/transitions`; `current` is then the bug as `GET /bugs/{key}` shows
    it. A step whose `expectedStatus` isn't the bug's status any more gets the same **409** `version_conflict`.
    Permissions are checked first: someone who can't make the change gets their 403, without `current`.
  - A test result can carry `expectedTestCaseUpdatedAt` (the case's `updatedAt` as you got it): when the case
    has been changed since, the result isn't recorded and the answer is **409** `version_conflict` with the case
    in `current` (as the test case list shows it). Compared to the millisecond; unreadable: **400**.
  - `Recorded-At: 2026-11-18T09:30:00Z` (when a change made offline was made) on `POST /projects/{id}/tasks`:
    the "due date not before yesterday (UTC)" check counts from that day instead of today, when it is at most
    7 days old and at most 5 minutes ahead of the server's clock. Otherwise (or unreadable) it is ignored, never
    an error, and it isn't stored. (`PATCH /tasks/{taskId}` doesn't check past due dates, so it needs none.)
  - `Idempotency-Key: <a new random UUID per change>` on any POST, PUT, PATCH or DELETE under `/api`
    (not `/api/auth`) makes a retry safe: a successful answer is kept for 30 days per user and key, and the
    same request sent again gets it back, marked `Idempotent-Replayed: true`, without running again. The key,
    the change and the kept answer are saved in one transaction: if the answer can't be kept, the change is
    undone too and the answer is an error (**500** `server_error`, or **409** when the database refused the
    change), so a retry never applies a change twice. That includes a successful answer over 4 MB, which is
    too large to keep: the change is rolled back and answered **500** (no endpoint answers anywhere near that).
    Error answers aren't kept, so a retry after an error runs again. The same key with another method, path,
    `If-Match` or body is **422** `idempotency_key_reused` (uploads don't compare the body; they are received
    before the transaction starts). A retry sent while the first request still runs waits for it, up to about
    5 seconds, and gets its answer; after that it gets **409** `idempotency_in_progress` with `Retry-After`.
- **Signing in** (for scripts and tools; the app does this for you): `GET /api/auth/session` to get the
  `XSRF-TOKEN` cookie, then `POST /api/auth/login` with `{ email, password }` and the cookie's value in an
  `X-XSRF-TOKEN` header. Keep the cookies it returns (`JSESSIONID`, a new `XSRF-TOKEN`) and send the newest
  `XSRF-TOKEN` value as `X-XSRF-TOKEN` with every POST, PUT, PATCH and DELETE.
- **Recording a result** is `multipart/form-data` with a `result` part (JSON, `Content-Type: application/json`)
  holding `{ status, notes, links: [{ url, name }], handoff, closeBug, expectedTestCaseUpdatedAt }`, and one `files` part per evidence
  file. Without files it can also be sent as plain JSON. The file type comes from the extension (not what the
  browser says). Images, videos, PDFs and text logs up to 10 MB are accepted, with up to 6 items per result.
- **Evidence downloads** are sent with `X-Content-Type-Options: nosniff` and a sandboxing
  `Content-Security-Policy`, so an uploaded file can never run as a page of the site.

### Notes for clients

- The current sprint and QA summary answer **204 No Content** when there is none (the frontend maps it to `null`).
- A file's evidence `url` is an absolute download URL on the address the request came to. Behind a proxy it
  uses the proxy's address when the proxy sends `X-Forwarded-*` headers (for the Vite dev proxy: `xfwd: true`).
- New tasks are validated with the due date "not before yesterday (UTC)", because the server doesn't know the
  user's time zone. The form already enforces "not before today" in the user's own time. A task made offline
  counts from when it was made (`Recorded-At`).
- @mention detection follows the chat UI's highlighting: the longest name wins ("@Alex Rivera" doesn't also
  mention a user called "Alex"), and an `@` right after a letter or digit (`mail@Hana Kim`) is not a mention.
- A case's results never share an `executedAt`. A new result is always at least 1 ms after the previous one,
  so "the newest result" is never ambiguous.

## Live updates

`GET /api/live` opens a WebSocket. It needs a signed-in session like any other `/api` call, and only pages from
the same origin (or `DEVFLOW_CORS_ORIGINS`) may open it, so another website can't read a user's data with their
cookie. The server only pushes; changes are always made through the REST API. The Android app opens it with a
one-time ticket instead of a cookie (`POST /api/auth/device/live-ticket`), and its connection closes when the phone
is signed out.

Each frame is JSON, `{ "type": "task.saved", "projectId": "p-web", "data": { ... } }`, where `data` has the same
shape the REST API returns for that record. A change is sent **after its transaction commits**, so a client that
reloads on an event reads the saved data, and a change that fails is never announced. Events about one
connection arrive in the order they happened.

Project events go to whoever can see the project and the event's module (`chat.view` for channels and messages, `qa.view` for test cases and results, `releases.view` for releases, deployments and Git links, `meetings.view` for meetings and calls, `bugs.view` for bugs, including a bug saved as a task).

| Type | Sent to | `data` |
| ---- | ------- | ------ |
| `task.saved` | everyone | the task (created or changed, including QA bug handoffs) |
| `project.saved` | everyone | the project |
| `testCase.saved` | everyone | the test case |
| `testResult.saved` | everyone | the result, with its evidence |
| `channel.created` | everyone | the channel |
| `message.created` | everyone | the message (`conversationType`, `conversationId`, `mentionIds`, ...) |
| `user.saved` | everyone | the person (added, or role / active changed); no `projectId` |
| `release.saved` | everyone | the release (created, changed, or shipped) |
| `deployment.created` | everyone | the deployment |
| `git.linked` | everyone | the commit or pull request link (added or updated) |
| `meeting.saved` | everyone | the meeting (scheduled, changed, or cancelled: `cancelledAt` set), with its occurrences in the next 14 days |
| `meeting.work_items` | everyone | `{ meetingId }`: work was linked to or unlinked from it (pages reload the list with their own access) |
| `meeting.workflow` | everyone | `{ meetingId, part }`: its Daily Standup, Bug Review or Sprint Review section changed (`part`: standup, bug_review, sprint_review; pages reload it with their own access) |
| `meeting.attachments` | everyone | `{ meetingId }`: files were attached to it or removed (pages reload the list with their own access) |
| `meeting.minutes` | everyone | `{ meetingId }`: its minutes changed (written, published, revised, archived, an action item's progress, a document) |
| `meeting.decisions` | everyone | `{ projectId }`: the project's Decision Log changed (a decision recorded, edited or its status changed, or minutes published); pages reload it with their own access |
| `call.started` | everyone | the call `{ id, projectId, startedBy, startedByName, url, startedAt }`: pages offer "Join" |
| `handoff.saved` | everyone | a story's or task's Dev → QA handoff (written or replaced) |
| `notification.created` | the recipient | the notification, with its `actor` |
| `notifications.read` | that user | `{ ids }` |
| `conversation.read` | that user | `{ type, id, lastReadAt }` (for their other tabs) |
| `session.changed` | that user | none: their role changed, read `GET /api/auth/session` again |
| `permissions.changed` | everyone | none: an admin changed the role permission matrix; read the session and `GET /api/projects/permissions` again |
| `ping` | everyone | none: every 25 seconds, so proxies keep the connection and clients can tell it's alive |

The connection closes with code **4401** when its session ends: sign-out, timeout, deactivation, or a password
change or reset (a client that is still signed in, like the tab that changed its own password, just reconnects).
Missed events are not replayed: after reconnecting, a client reloads what it shows. A connection that falls more
than 500 messages behind is closed the same way, so a slow client can't hold up the server.

Open connections live in the API's memory, so all users must reach the same API instance (fine for one server;
several instances would need a shared message broker, as would the sign-in throttle).

## Code layout

```
src/main/java/com/devflow/
  DevflowApplication.java
  auth/          Security setup (sessions, CSRF), sign-in and password change, the Android app's tokens
                 (DeviceSessions), roles and permissions,
                 who may change what (AccessPolicy), sign-in throttling, the first admin
  common/        Settings, the signed-in user (CurrentUser), time, IDs, error handling, PATCH bodies, text helpers
  user/          Users and accounts (admin account management), /me
  project/       Projects, members, task counts, project form rules
  task/          Tasks: numbering, form rules, activity entries, assignment notifications
  bug/           Issues & Bugs: bug details, the workflow and who may take each step (BugWorkflow), the
                 list query, attachments and each bug's history
  sprint/        The current sprint
  activity/      The activity feed
  qa/            Test cases, results, evidence files, the bug handoff and its description, QA summary
  chat/          Channels, messages, read markers, mentions, channel rules
  notification/  Notifications and their read state
  live/          Live updates: what the services announce (LiveUpdates), the /api/live WebSocket and its
                 connections (LiveConnections, LiveHandshake, LiveConfig)
  release/       Releases, deployments, their form rules; shipping a release
  audit/         The audit log of account operations (admins can read it)
  search/        Global search across tasks, bugs, projects, people, test cases and releases
  integration/   Git links, the GitHub webhook (signature check, task keys), CI deployment reports
  handoff/       Dev → QA handoffs on stories and tasks, their form rules
src/main/resources/
  application.yml           Settings (see the table above)
  application-demo.yml      Adds the demo data migration
  db/migration/V1__create_schema.sql   Tables, keys and indexes
  db/migration/V2__accounts.sql        Roles, active flag and password hashes on users
  db/migration/V3__releases.sql        Releases, deployments, Git links; tasks.release_id
  db/migration/V4__account_lifecycle.sql  deactivated_at, deleted_at (soft removal) on users; audit_log
  db/migration/V5__bug_tracking.sql    bug_details, bug_attachments(+files), bug_events; existing bugs join the workflow
  db/migration/V6__project_roles.sql   project_members.project_role (nullable: existing members keep their rights)
  db/migration/V7__private_channels.sql channels.is_private and channel_members (existing channels stay public)
  db/migration/V8__member_restrictions.sql project_members.restrictions (permission keys turned off; NULL: none)
  db/migration/V9__settings.sql         notification_preferences, workspace_settings (one row: name, session timeout)
  db/migration/V10__project_groups.sql  channels.is_project_group (one per project), messages.kind ('user' | 'system')
  db/migration/V11__role_permissions.sql  role_permissions: the role permission matrix (scope, role, permission), the defaults
  db/migration/V12__task_versions.sql  tasks.version (optimistic concurrency, If-Match; existing tasks start at 0)
  db/migration/V13__idempotency_keys.sql  idempotency_keys: kept answers to changes sent with Idempotency-Key (30 days)
  db/migration/V14__device_sessions.sql  device_sessions: the Android app's sign-ins (hashed tokens)
  db/migration/V15__project_meetings.sql  projects.meeting_url, messages.link_url, notifications.subject_meeting_id,
                                       notification_preferences.meetings; project_calls, meetings, meeting_attendees,
                                       meeting_reminders; the meetings.* permissions' default rows
  db/migration/V16__meeting_agenda.sql  meeting_agenda_items: a meeting's agenda in order (meeting_id + position,
                                       title, description, duration_minutes 1-480 or NULL; goes with its meeting)
  db/migration/V17__meeting_work_items.sql  meeting_work_items: tasks, stories and bugs linked to meetings (meeting_id +
                                       task_id, linked_by, linked_at; goes with its meeting or task)
  db/migration/V18__meeting_workflows.sql  meetings.meeting_type (general, standup, bug_review, sprint_review) and
                                       sprint_id; standup_updates (+ standup_update_tasks), standup_blockers,
                                       bug_review_decisions, sprint_review_assessments; meetings.participate rows
  db/migration/V19__meeting_attachments.sql  meeting_attachments (name, content_type, size, content_sha256 unique
                                       per meeting, uploaded_by_id, announced_at) and meeting_attachment_files (the bytes);
                                       both go with their meeting
  db/migration/V20__meeting_minutes.sql  Minutes of Meeting: meeting_minutes (one per meeting date: status, revision,
                                       draft JSON, who and when), meeting_minutes_revisions (every published
                                       version, never changed), meeting_minutes_action_items (published items'
                                       progress, task_id); meeting_attachments.category ('file'|'minutes') and
                                       occurrence_date
  db/migration/V21__project_decisions.sql  Decision Log: project_decisions (number per project, title, rationale,
                                       decided_on, decider_ids JSON, source manual|minutes, status, superseded_by,
                                       version) and project_decision_links (tasks and bugs)
  db/migration/V22__follow_up_reminders.sql  follow_up_reminders (kind, item_id, stage due_soon|overdue, due_date:
                                       each reminder sent once) and notifications.subject_minutes_date
  db/migration/V23__meeting_history.sql  activity.meeting_id (the meeting an entry is about: its history); older
                                       entries linked when their title names exactly one meeting of the project
  db/migration/V24__meeting_templates.sql  meeting_templates (a project's saved meeting setups: name unique per
                                       project, agenda_items and attendee_ids JSON, optional start_time, version)
  db/migration/V25__task_handoffs.sql  task_handoffs: one Dev → QA handoff per story or task (environment
                                       development, staging, uat or NULL)
  db/demo/V1_1__demo_data.sql          Demo data (what the frontend's mock data was until Phase 8)
  db/demo/V2_1__demo_accounts.sql      Demo sign-in: roles and the shared demo password
  db/demo/V3_1__demo_releases.sql      Demo releases, deployments and Git links
  db/demo/V10_1__demo_project_groups.sql  The demo projects' #general become their project groups
  db/demo/V4_1__demo_former_staff.sql  Two deactivated demo people: one eligible for removal, one not yet
  db/demo/V5_1__demo_bug_details.sql   Steps, results and environments for the demo bugs; WEB-131 triaged
  db/demo/V6_1__demo_project_roles.sql Project roles for the demo people, from their job titles
  db/demo/V7_1__demo_private_channel.sql #leads in the Customer Portal, private to Sofia and Daniel
  db/demo/V15_1__demo_meetings.sql     Call links (Customer Portal: Meet, Payments API: Zoom) and three repeating meetings
  db/demo/V16_1__demo_meeting_agenda.sql  Agendas for the sprint review prep (four items) and the payments sync (two)
```

Each feature has an entity per table, a Spring Data repository, a service holding the rules (transactions,
validation, activity and notifications) and a controller that only maps HTTP to the service. The form rules
(`*Validator.java`, `EvidenceRules.java`, `ChannelValidator.java`) copy the frontend's `src/utils/*Validation.js`
with the same limits and messages. Keep the two in step when a rule changes.

Schema changes go in a new migration (`V2__....sql`); never edit one that has already run. Hibernate only
checks that the entities match the tables (`ddl-auto: validate`) and never changes the schema itself.

Not yet: "forgot password" emails, two-factor sign-in, per-project roles, deleting anything, sprint planning,
Issues & Bugs (Phase 3), detecting edit conflicts outside tasks, bugs and test results (elsewhere the last save
wins), and Git providers other than GitHub. The sign-in throttle, sessions and
live connections are kept in memory, so they reset on restart (everyone signs in again) and aren't shared between
several API instances.
