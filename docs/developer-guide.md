# DevFlow developer guide

The full reference for how DevFlow works and how it was built, phase by phase. For an overview, see the
[README](../README.md).

One workspace for development and QA teams: tasks, issues, QA, team chat and releases in one place.

> **Status: Phases 1 to 9 done (dashboard, projects, tasks, Kanban, Issues & Bugs, QA Center, Team Chat,
> Spring Boot + MySQL backend, sign-in and roles, live updates, releases and deployment).** **Everything runs on the real API** in [`backend/`](../backend/) and is saved in MySQL, so
> the backend must be running. Changes your teammates make appear live, without reloading.
> To put DevFlow on a server, see [DEPLOY.md](../DEPLOY.md).

## Tech stack

| Layer         | Choice                                  | Why                                                      |
| ------------- | --------------------------------------- | -------------------------------------------------------- |
| UI framework  | Vue 3 (Composition API, `<script setup>`) | Project standard                                       |
| Routing       | Vue Router 5                            | Official router; same `createRouter` API as v4           |
| Shared state  | Pinia (auth, workspace, notifications, live, toasts) | Session, selected project, notifications and the live connection are used app-wide |
| Live updates  | Browser `WebSocket` + Spring WebSocket  | Server push without a client library; a plain JSON frame per change |
| Build tool    | Vite 8 + `@vitejs/plugin-vue`           | Official Vue tooling, fast dev server                    |
| Styling       | Plain CSS with design tokens            | No UI framework or CSS library needed                    |
| Icons         | Inline SVG (`AppIcon.vue`)              | Paths adapted from Lucide (ISC), no icon package         |
| Backend       | Spring Boot 4.1 on Java 21 (`backend/`) | Project standard; REST API with Spring MVC and Spring Data JPA |
| Database      | MySQL 8.4 + Flyway migrations           | Project standard; versioned schema in `backend/src/main/resources/db/` |
| Tests         | Vitest (unit), JUnit + MockMvc (API)    | Vitest reuses the Vite config; no browser needed for the logic tests |
| Linting       | ESLint with `eslint-plugin-vue`         | The official Vue rules; catches mistakes, not formatting |
| Deployment    | One Docker image (app + API), Compose with MySQL | One origin: no CORS or WebSocket proxy rules ([DEPLOY.md](../DEPLOY.md)) |
| CI            | GitHub Actions (`.github/workflows/ci.yml`) | Lint, unit tests, build, API tests on MySQL, image build |
| Android app   | Capacitor 8 (`android/`)                | The same Vue app in an Android WebView; no second UI     |

Frontend runtime dependencies: `vue`, `vue-router`, `pinia`, and for the Android app `@capacitor/core`,
`@capacitor/android`, `@capacitor/app` and `@capacitor-community/sqlite` (the web build loads none of them in a
browser). Dev dependencies: `vite`,
`@vitejs/plugin-vue`, `vitest`, `eslint`, `@eslint/js`, `eslint-plugin-vue`, `globals`, `@capacitor/cli`. The backend's dependencies are in `backend/pom.xml`.

## Getting started

Requires Node.js `^20.19` or `>=22.12`.

```bash
npm install
npm run dev       # http://localhost:5173
npm run build     # production build into dist/
npm run preview   # serve the production build locally
npm run lint      # ESLint
npm test          # unit tests (Vitest); npm run test:watch while working
```

On Windows, run `npm test` from a path with the folder's real capitalization (`C:\Users\...`, not
`c:\users\...`): from a differently capitalized path, Vitest loads itself twice and reports "0 test" in every file.

Since Phase 7 you sign in, so **start the backend first** (MySQL, then `SPRING_PROFILES_ACTIVE=dev,demo mvnw spring-boot:run`
in `backend/`, or `npm run backend:dev`; see [`backend/README.md`](../backend/README.md) and
[`docs/environments/development-setup.md`](environments/development-setup.md)). The dev server passes every `/api` request to it
(`http://127.0.0.1:8080`, or set `DEVFLOW_API_URL`). The demo accounts (`firstname.lastname@devflow.example`)
all use the password `DevFlow-demo-2026`. To list them on the sign-in page while developing, create `.env.local`
with `VITE_SHOW_DEMO_ACCOUNTS=true` and restart `npm run dev` (they never show in a production build).

The backend has its own tests (`mvnw verify` in `backend/`). CI runs all of them, and builds the Docker image,
on every push to `main` and every pull request.

## Android app (Capacitor)

DevFlow also runs as an Android app: the same Vue app, in an Android WebView, on the same Spring Boot API.
**Offline:** someone who signed in on the phone can open the app without the server (offline access, below), and
**My Tasks**, **Issues & Bugs** and the **QA Center** work offline: changes are saved on the phone and marked
"Pending sync". Back online, **Sync** sends them to the server (sending changes made offline, below). **Meetings**
can be read offline, never changed (offline Meetings, below). Other pages say they need a connection.

- **Environments (Step 12):** besides this local build and the DevFlow Demo, `npm run android:dev` and
  `npm run android:uat` build the **DevFlow DEV** and **DevFlow UAT** apps (`com.jessrgomez.devflow.dev` / `.uat`,
  installable side by side), each tied to its own backend, database and accounts. The backend needs
  `SPRING_PROFILES_ACTIVE` (`dev`, `uat` or `prod`; no default). See
  [docs/environments/](environments/environment-architecture.md).
- **Release builds (Step 13):** `npm run android:release` builds the signed production APK and AAB
  (`com.jessrgomez.devflow`, a public https server required), `npm run android:release:uat` a signed UAT release
  candidate for QA. The version is `android/version.properties`. Nothing is distributed or uploaded by a build. See
  [docs/release/](release/release-checklist.md).
- **Pages built into the app:** `npm run android:sync` builds the pages (`vite build --mode android`, into
  `dist-android/`) and copies them into the app. The app opens them from `https://localhost` and calls the API at
  the address built into it (`DEVFLOW_ANDROID_API_URL`).
- **Signing in with tokens, not cookies** (`src/platform/deviceSession.js`, backend `auth/DeviceSessions.java`).
  The app's pages aren't on the API's origin, so the browser's session cookie and CSRF cookie can't work there.
  - **Access token:** sent with every request (`Authorization: Bearer`). It works for 15 minutes and is kept in memory
    only. An expired one is renewed and the request sent again.
  - **Refresh token:** kept in the phone's secure storage (Android Keystore, `@aparajita/capacitor-secure-storage`),
    never in the local database, `localStorage` or the device log. Each use replaces it.
  - **How long:** a phone stays signed in while it's used at least once a week, for up to 30 days. Reopening the app
    keeps you signed in. The workspace's idle timeout (Settings) is for browsers only. An account keeps at most 10
    signed-in phones; signing in on another signs out the one signed in longest ago.
  - **Signed out** when you sign out, when the account is deactivated or removed, when its password is changed
    (anywhere: changing it on the phone keeps that phone signed in) or reset, and with **Settings → Password &
    security → Sign out all phones** ("other phones" in the app). A copied refresh token is noticed when any earlier
    refresh token of the phone is used again, and the phone is signed out.
  - **Server not reachable at start-up:** offline access opens if the phone has it (below); otherwise the sign-in page
    says so, with "Try again" (no password needed while the phone is still signed in).
  - **The same rules:** a request with a token gets the same permission checks as one from a browser.
- **Offline access** (`src/platform/offlineAccess.js`, `offlineSession.js`; state in `src/stores/authStore.js`):
  - **When:** the server can't be reached (no network, or the API is down or failing) and this phone signed in online
    before. The phone's own screen lock is asked for first (fingerprint, face, PIN, pattern or password;
    `@aparajita/capacitor-biometric-auth`). A phone without a screen lock gets no offline access.
  - **How long:** 7 days after the server last confirmed the session. Only an online check renews it; a clock set back
    doesn't. Once it runs out, the sign-in page says "Offline session expired".
  - **What it uses:** a snapshot of what the server last sent: the session and permissions, the projects (members,
    roles, restrictions), the people (no emails) and the permissions per project. Kept in the phone's secure storage
    (Android Keystore), never in the local database; no password, no tokens. Offline, the app never has more access than
    that snapshot, the same rules decide what shows, and the refresh token is never used.
  - **Limitation:** it's the last thing the server said. Access removed while the phone is offline (signed out
    elsewhere, deactivated, taken off a project) applies once the phone reaches the server again, which it tries every
    minute and whenever the network comes back (or "Reconnect" in the banner). The server decides every request.
    The 7 days are measured with the phone's clock: setting it back before the last use counts as expired, but someone
    who sets it back a little before each start could stretch them (a native elapsed-time check would close this). The
    snapshot's key in the Keystore doesn't itself require the screen lock; the app asks for it before opening it.
  - **Back online:** the app says what the server says now: signed out if the sign-in ended (offline access removed),
    or online again with the workspace and permissions loaded again, and local data of projects no longer visible removed.
  - **Signing out** (online or offline) removes offline access and all local data on the phone. **Another person
    signing in** removes everyone else's local data and offline access. **The server ending the sign-in** removes offline
    access; local data stays encrypted and unreachable until the same person signs in online again.
  - **Offline, pages need a connection:** each says so instead of asking the server (route meta `offline: true` marks
    the ones that keep data: My Tasks, Issues & Bugs, QA Center, Meetings). Live updates pause until the server is back.
- **Offline My Tasks** (`src/composables/useLocalTasks.js`, rules in `src/offline/taskChanges.js`, phone side in
  `src/platform/offlineTasks.js`):
  - **Kept:** each time My Tasks loads online, the tasks assigned to you (the server's whole list) replace the copy on
    the phone, with the time ("last updated"). Offline, that copy shows, filtered to the projects of the offline
    snapshot. Nothing is kept until My Tasks has been opened online once.
  - **Offline changes** live only in the pending-operations queue, never in the server's copy, and show on top of it
    with a "Pending sync" badge; a refresh from the server never overwrites them. One operation per task: later edits
    merge into it, keeping the server version the first edit started from; a field changed back is no longer a change.
  - **New tasks offline** are drafts: id `local-<uuid>`, no task key (the server makes it; the board shows "Draft"),
    assigned to you, To do or In progress only, never bugs.
  - **What can change offline:** title, description, priority, due date, story points; status: start, send to review,
    move back. **Not offline:** the assignee (the server checks project membership), passing review or QA (the server
    knows who worked on the task), bugs (they follow their own workflow: Issues & Bugs), the team workload view. Permissions are the snapshot's
    (provisional): the server checks every change again when it's sent.
  - **Back online:** the server's list loads again with the unsent changes still on top. A task with unsent changes
    can't be changed online until they're sent, on any page (My Tasks, the project board, release planning): the
    phone's queue is read again before each online change, and if it can't be read, nothing is changed. Sync sends
    them (sending changes made offline, below).
  - **Signing out** with unsent changes asks first ("Sign out and delete N changes?"): signing out deletes them. When
    the phone can't count them, it asks anyway.
  - **Limitations until sync:** a task reassigned to someone else, or in a project you no longer see, keeps its
    unsent change on the phone (counted, not deleted) but may not show in the list. "One operation per task" is a rule
    of the code, not a unique index. A change made back to the server's value only stops being a change while the
    server still has that value.
- **Offline Issues & Bugs** (`src/composables/useLocalBugs.js`, rules in `src/offline/bugChanges.js`, phone side in
  `src/platform/offlineBugs.js`), built like offline My Tasks, in the same queue (entity `bug`):
  - **Kept:** every page of the list and every bug opened online, merged into the copy on the phone (a summary from
    the list keeps the details from the bug's page). At most every 5 minutes per list, the whole list of the projects
    shown is read too (every page, oldest first, 50 at a time, up to 2,000 bugs), then the full bugs assigned to or
    reported by you (up to 20 at a time). Bugs are forgotten only after a whole list arrived (never from one page, nor
    from a list that changed while it was read), never with unsent changes, and when Issues & Bugs is turned off for
    you in a project (after the next online check).
  - **Offline:** the list comes from the phone, searched (key, title, description), filtered, sorted and paged as the
    API does, for the projects whose Issues & Bugs you see in the offline snapshot, with "last updated". A bug opens
    from the phone; one never opened online has only its summary there (no description or steps, and it can't be
    edited offline). Comments, history, QA results and files need a connection.
  - **Bug reports offline** are drafts: id `local-<uuid>`, `DRAFT-XXXXXXXX` instead of a key (never a project's),
    Open and unassigned. The related task can be a task on the phone (My Tasks, or a task draft: its local id is kept
    for Step 8). Files can't be attached offline: the form says "Reconnect to upload attachments" and won't drop files
    chosen before going offline.
  - **What can change offline:** title, description, steps, expected and actual result, severity, priority,
    environment, browser/device; and the steps triage, start work and send to QA, with the server's rules for who may
    take them (BugWorkflow.java), kept in order with their notes. **Not offline:** the assignee, the related task of a
    bug already on the server, testing, verifying, failing QA, closing and reopening (the server checks who worked on
    the fix and when the bug was closed), a closed bug, files. Bugs have no version: each change keeps the bug's
    `updatedAt` and status from when it was first changed, and each field's original value.
  - **Back online:** as for tasks: the changes stay on top, the bug can't be changed online (Issues & Bugs, the board,
    My Tasks) until they're sent, and nothing is sent. The reports saved on the phone show above the server's list.
  - **Kept safely:** an answer that arrives late (a long list read, a slow request) never replaces a newer copy of a
    bug; a bug kept while the whole list was being read isn't forgotten by it; and bugs of a project whose Issues &
    Bugs was just turned off for you aren't kept. Going offline or back online with a bug's form open keeps what was
    typed (the assignee, and a server bug's related task, go back: they can't change offline).
  - **For Step 8:** each step taken offline has its own id (`transitions[].id`) for its own Idempotency-Key (one
    operation is several requests: the field changes, then each step with `expectedStatus: from`).
  - **Limitations until sync:** the list's counts are the phone's offline. A bug only listed, never opened online or fetched as
    yours, can't be edited offline. Offline, a bug's steps taken on the phone show on its Issues & Bugs page, and as
    its column on My Tasks; the board's other pages need a connection anyway.
- **Offline QA Center** (`src/composables/useLocalQa.js` with `useProjectQa.js`, rules in `src/offline/qaChanges.js`,
  phone side in `src/platform/offlineQa.js`), in the same queue (entity `test_result`):
  - **Kept:** each time a project's QA Center loads online, its test cases, results and tasks (the server's whole
    lists) replace the project's copy on the phone, all at once, with the time ("last updated"). Nothing is forgotten
    while a change of it waits (a test case keeps its results recorded offline), and an older answer never replaces
    newer data. QA data of a project whose QA Center is turned off for you goes after the next online check.
  - **Offline:** the QA Center reads the phone: test cases, steps and expected results, suites, results history,
    filters and search work as online. Writing and editing test cases need a connection.
  - **Recording results offline:** passed, failed or blocked (the statuses the API has), notes (required unless
    passed), evidence links; with `qa.execute` and work access to the project, as the snapshot says. A result is never
    changed once recorded, so each one is an operation of its own ('create', id `local-<uuid>`), never merged. It keeps
    what it was recorded after (the case's newest result and `updatedAt`); its time is the phone's ("saved on this
    phone"), and the server sets the real one when it's sent. There are no test runs or executions "in progress" in
    DevFlow, so none offline either.
  - **A failure handed off as a new bug** becomes a bug report saved on the phone (Issues & Bugs, Step 6), written
    with the test's steps and actual result like the server does, unassigned; it's saved with the result in one
    transaction, the report first, and the result links to it by its local id (Step 8 sends the report, then the
    result with its server id). The report keeps where it came from (`source`: test case, result). A failure can also
    name an existing bug.
  - **Not offline:** files (the form says "Reconnect to upload test evidence" and keeps files chosen before the
    connection went), sending a bug back or verifying its fix (the server checks who worked on the fix), assigning the
    new bug, writing test cases.
  - **Back online:** results recorded offline stay on top with "Pending sync". A test case with results on the phone
    takes no new result online until they're sent, and a bug with changes on the phone isn't sent back or verified
    from the QA Center (this closes the Step 6 limitation); the queue is read again first, and if it can't be read,
    nothing is recorded. Sync sends them (below).
- **Offline Meetings, read-only (Step 1A)**: the Meetings pages can be read offline in the Android app; nothing about
  meetings can be changed offline. Built in eight steps on `feature/meetings-offline`; **device validation is still
  required** before a release (release checklist, section 4, "Offline Meetings").
  - **Where:**
    - `src/offline/meetingSnapshots.js`: the rules, as pure functions (kinds and scope keys, `forKeeping`,
      `filterDecisions`, `readOnlyCopy`, `isSnapshotCurrent`, occurrences, which projects to keep).
    - `src/offline/localRepository.js`: the `meeting_snapshots` table (phone migration v3) and its methods.
    - `src/platform/offlineMeetings.js`: keeping and reading snapshots on the phone (through `withLocalData`).
    - `src/composables/useMeetingCache.js`: when the server is asked and when the phone's copy is read.
    - `src/composables/useMeetingsPageData.js`: the pages' loaders, `useSavedAsyncData`, the banner and empty-state
      wording.
    - `src/components/meetings/OfflineNote.vue`: the "Saved on this phone" note.
    - `src/platform/meetingPrefetch.js`: kept ahead of time. `afterOnlineCheck` in `src/platform/offlineSession.js`:
      removed when access goes.
  - **What is kept:** one **snapshot** per API answer, as the server sent it for the person signed in, under a kind
    and a scope key. Rows are scoped by workspace (the server's address) and user, like the rest of the local data,
    in the same SQLCipher-encrypted database. There are 14 kinds, a fixed registry
    (`MEETING_SNAPSHOT_RESOURCES`); any other name is refused:

    | Kind | Scope key | Answer of |
    |---|---|---|
    | `meetings` | project | `GET /projects/{id}/meetings` (a 62-day window) |
    | `meeting` | meeting | `GET /meetings/{id}` |
    | `past` | project, page | `GET /projects/{id}/meetings/past` (one page each; the newest is `latest`) |
    | `decisions` | project | `GET /projects/{id}/decisions`, unfiltered |
    | `templates` | project | `GET /projects/{id}/meeting-templates` |
    | `work_items`, `attachments`, `minutes_overview`, `history`, `bug_review`, `sprint_review` | meeting | that meeting's GET (history: its first page only) |
    | `minutes` | meeting, date | `GET /meetings/{id}/minutes/{date}` |
    | `minutes_revision` | minutes, revision | `GET /meeting-minutes/{id}/revisions/{n}` |
    | `standup` | meeting, day | `GET /meetings/{id}/standup` (`today` for its latest day) |

    A snapshot replaces the one kept before for the same kind and scope. Limits: 2,000,000 bytes (UTF-8) per
    snapshot (a larger answer is refused, and the copy before stays) and 300 snapshots per project (the oldest go).
    `meetingSnapshots.js` lists the Meetings GETs that are deliberately not kept.
  - **Attachments are metadata only:** name, type, size, who attached them and when (`forKeeping` drops `url`,
    `downloadUrl` and `preview`, and sets `canDelete` and `canUpload` to false). Nothing on the phone can open,
    preview or download a file offline.
  - **When the server is asked** (`useMeetingCache.read`):
    - **In a browser:** the server only, exactly as before. Nothing is kept or read on the device, and the phone's
      side (`offlineMeetings.js`) is never loaded (`isNativeApp()` is false, also in the DevFlow Demo).
    - **App, online:** the server's answer is shown, then kept in the background. A request that fails keeps
      nothing, so the copy kept before stays. Requests are numbered as they start, so a slow, older answer never
      replaces a newer one kept.
    - **App, online, but the server can't be reached** (no answer or a timeout): the copy kept is shown with
      "DevFlow can't reach the server right now…". A refusal (401, 403, 404, 409, 5xx) is shown as an error, never
      hidden behind an old copy.
    - **App, offline:** the copy kept, and no request at all.
  - **What's shown offline:** each section shows its copy with a note, "Offline, read-only… Saved on this phone:
    <date> (<how long ago>)." (`OfflineNote`; never "synced": these copies are never sent anywhere), or an empty
    state: "No offline data yet" (never kept: open it once online), "Offline data is too old", or "Access removed"
    (the project's Meetings are no longer yours to see).
    - **The upcoming list:** the page shows 14 days, worked out again for today from the 62-day copy
      (`occurrencesBetween`, the server's algorithm), so it stays right as the days pass; cancelled meetings are left
      out.
    - **A meeting opened by link:** its own copy. If only the list has it, it's labelled **"Summary only"**, never
      shown as the meeting's own details.
    - **The Decision Log:** searched and filtered on the phone with the server's rules (`filterDecisions`: the same
      validation and messages, a 200-character search, accent- and case-insensitive).
    - **The other tabs and sections:** Past meetings, templates, minutes, related work, files, history, and the
      Standup, Bug Review and Sprint Review panels show their copies.
  - **Read-only, twice:**
    - Every copy read from the phone goes through `readOnlyCopy`: each boolean `can…` flag in it (`canManage`,
      `canEdit`, `canSubmit`, a minutes' `permissions`, an item's `canUpdate`…) becomes false; read flags
      (`canSee…`, `canView…`) stay.
    - Each page and section also hides its changes offline and refuses them in its functions. That covers
      scheduling, editing, cancelling, templates, decisions, minutes (writing, publishing, revising, archiving,
      exporting, uploading, action items), linking work, files, standup updates and blockers, and bug and sprint
      review actions.
    - Every change still goes to the server, which checks it.
  - **7 days, never more:** a copy kept 7 days ago or more (`isSnapshotCurrent`, the length of offline access) is
    never shown, offline or with the server out of reach. A copy whose time is missing, unreadable or ahead of the
    phone's clock by more than 5 minutes counts as too old. Reading a copy never makes it newer; only a new answer
    from the server replaces it.
  - **Access:** a copy is shown only if the permissions last confirmed online still give `meetings.view` in its
    project ("Access removed" otherwise). Templates are shown only to people with `meetings.manage`.
  - **Kept ahead of time** (`meetingPrefetch.js`, started in `main.js`, Android app only):
    - **When:** right after offline access is renewed with what the server just confirmed (`offlineSnapshots.js`:
      the session, the projects and the permissions in each, for the person signed in, online), and when the app
      comes back online or to the foreground.
    - **How often:** at most **once every 15 minutes** per person and server (`PREFETCH_INTERVAL_MS`), one run at a
      time. It has no timer of its own.
    - **Which projects:** only those whose permissions in that server answer include `meetings.view`; templates only
      where they include `meetings.manage`. Never the offline snapshot, and nothing when the answer can't be read.
    - **What, per project:** the upcoming list, the newest page of Past meetings, the unfiltered Decision Log and the
      templates.
    - **What, per meeting:** for the **10 soonest upcoming meetings**, the meeting, its related work, its files
      (metadata), its minutes overview and the minutes of the newest date the server lists with minutes, the first
      page of its history, and its Standup (latest day), Bug Review or Sprint Review.
    - **Same rules as the pages:** everything goes through the pages' own loaders and cache, so the same requests,
      `forKeeping`, the size limit, the request order, and only for the person signed in.
    - **Failures:** a refused request keeps nothing (the copy before stays); the run notes its status only, never
      the answer, and goes on.
    - **When it stops:** the server out of reach, offline, signing out or another person signing in stops the run.
      Offline, nothing is asked and nothing is removed.
  - **Removed when access goes** (`afterOnlineCheck`):
    - After each online check, saved meetings are kept only for projects whose permissions in the server's answer
      include `meetings.view` (`meetingProjectIdsOf`, then `keepOnlyMeetingProjects`). A project the answer no
      longer lists loses them too (`keepOnlyProjects`).
    - **Only a successful, readable answer removes anything.** An empty list of such projects removes them all.
    - A failed check removes nothing: no answer, 401, 403 or 500 means the server sent no workspace, so no check runs.
      Permissions that can't be read (missing, not lists) remove nothing either.
    - Another person's saved meetings are never touched by this; they're removed when someone else signs in, and
      everything is removed on signing out.
  - **Limitations:**
    - **Not all meeting history is offline.** Minutes of other dates, minutes revisions, earlier pages of Past
      meetings, and meetings beyond the 10 soonest are on the phone only once they've been opened online.
      History never goes beyond its first page offline.
    - **The offline Decision Log is only the latest server response kept on the phone.** The server sends at most
      the newest 500 decisions (`DecisionService.LIST_MAX`; "Showing the newest … of …"), so older decisions aren't
      on the phone and never match an offline search. Decisions recorded, changed or withdrawn since the last sync
      aren't either. A filtered list asked for online isn't kept, because it isn't the whole log.
    - **Copies don't sync.** They're refreshed by opening pages online and by the prefetch; there's no offline queue
      for Meetings.
  - **Tests** (`npx vitest run`, from PowerShell on Windows):
    - **Rules:** `src/offline/meetingSnapshots.test.js`, `localRepository.test.js` and `database.test.js` (the
      v2 → v3 upgrade).
    - **Cache and loaders:** `src/composables/useMeetingCache.test.js` and `useMeetingsPageData.test.js`.
    - **Phone side:** `src/platform/offlineMeetings.test.js` and `offlineSession.test.js` (cleanup on a real SQLite
      database).
    - **Prefetch:** `meetingPrefetch.test.js` and `meetingPrefetch.integration.test.js` (end to end, on Node's
      SQLite).
    - Automated tests don't replace the device checks in the release checklist.
- **Sending changes made offline (Step 8)** (`src/stores/syncStore.js` decides when; the runner is
  `src/platform/offlineSync.js`; the rules are in `src/offline/syncPlan.js`; the UI is `SyncStatus.vue` and `SyncPanel.vue`
  in the top bar):
  - **When:** right after DevFlow reaches the server again (Reconnect, the network coming back, opening the app
    online), when the app comes back to the front, when a failed change is due again, and with **Sync now**. Never
    offline, signed out, while signing out, or once offline access ran out. One run at a time: a second trigger
    joins the run going on. Signing out sends what it can first, then asks about what's left.
  - **Checked first:** the session is asked for again, then the workspace (permissions, projects). A change for a
    project the person no longer sees, or without the permission it needs, isn't sent: it's marked "Access changed"
    and kept. The server checks every request anyway (it takes the person from the token, never from the phone).
    Before each request, the run checks it's still the same person on the same sign-in, and stops otherwise.
  - **How:** each change becomes one or more requests: a task's field changes, then one request per status move (the
    server moves a task forward one step at a time); a bug's field changes, then each workflow step taken offline
    (with `expectedStatus`); a result after the bug it hands off to. Each request has an `Idempotency-Key` (the
    change's id; a bug step's own id) and is kept on the phone before it's sent: after no answer or a crash, the very
    same request goes again and the server answers it once, so nothing is created twice. Updates send `If-Match`
    (a bug is first compared with the server's copy, which gives its version); changes send `Recorded-At` (the time
    saved on the phone, so a due date is checked against that day); a result sends `expectedTestCaseUpdatedAt`.
  - **Drafts:** a bug report saved on the phone goes before the result that links to it, a draft task before the bug
    that names it as related, a retest after the result it retests. Once the server has a draft, its id replaces the
    local one in what's left (in the transaction that keeps the answer; `id_map` keeps them), and a page open on
    `DRAFT-…` moves to the server's key. A change whose draft couldn't be sent waits ("Waiting for another change");
    it's never sent with a local id.
  - **Conflicts:** when the server's record changed meanwhile and nothing this change touches was changed there,
    the change goes on top of the newest version by itself (new keys). Otherwise it's a **Conflict**: the panel shows
    the fields this change makes, yours and the server's now (nothing else of the record); the person keeps the
    server's version (asked first) or applies the local changes they choose on top of it. A result whose test case
    was edited since asks to send it anyway or discard it. Never last-write-wins.
  - **Failures:** no answer, a timeout, 5xx, 429 (`Retry-After`), a lock: tried again with backoff (2 s doubling to 5
    minutes, with jitter), up to 8 times, then "Retry needed"; the run stops so the server isn't hammered. 401: the
    run stops (the sign-in ended). 403: "Access changed". Anything else the server refused (validation, workflow,
    gone): "Not accepted", with its reason. Nothing is ever deleted without the person: **Discard** asks first, and
    discarded changes (and the version before a resolved conflict) are kept on the phone 30 days
    (`discarded_operations`), then forgotten; signing out deletes them with the rest.
  - **States** (`pending_operations.status`): pending, syncing, failed_retryable, conflict, blocked_authorization,
    blocked_dependency, failed_permanent. A change sent completely is deleted with its last answer. One left
    "syncing" by an app that stopped goes back to pending at the next run.
  - **Someone else's changes:** signing in as another person on a phone with someone's unsent changes stops and asks
    ("Delete them and sign in"); nothing is deleted until they confirm. (Signing in again as the same person keeps
    them, and Sync sends them.)
  - **Limits:** sync runs only while the app is open (no background service); Android may stop the app at any time,
    and the next run picks up where it was. Files still need a connection. The server keeps idempotency answers 30
    days: a change left unsent (blocked, failed) longer than that and retried could be applied twice if its first
    try reached the server unanswered. `Recorded-At` counts only 7 days back: a draft first sent later with a due
    date that was valid when it was made is refused ("Not accepted") and has to be discarded and made again. A
    replayed answer isn't checked against access again (it's the same person's own earlier answer).
- **Offline indicators and messages (Step 9)**, the same in every module, all from state that already exists (no
  second source of truth):
  - **Connection** (`authStore.connection`, shown by `ConnectionStatus.vue` in the top bar, only when not online;
    "Live" says online): **Offline** (no network on the phone), **Server unavailable** (a network, but no answer from
    DevFlow's server), **Checking…**, **Sign in required**. Only no answer or a 5xx from the session check means
    offline; 401, 403 and 409 never do. The phone losing its network while online asks the server right away (at
    most every 10 s); the server answering means online, whatever the phone says. Tapping it offline reconnects.
    Offline, one short line under the top bar says previously authorized offline access is in use, with Reconnect.
    - **Back online** (`useConnectionNotice.js`, Step 9 review 2026-12-11): for 4 seconds after reconnecting from
      Offline or Server unavailable, the indicator says "Back online" (announced to screen readers). Never on
      start-up, after signing in again, or in a browser; no listener or request of its own.
    - **No offline access** (e.g. a phone without a screen lock, so no offline mode): when the session check gets
      no answer, the indicator says Offline or Server unavailable rather than "Checking…" for ever, and asks the
      server again when the network comes back (at most every 10 s). Tapping it asks again. Without offline mode
      nothing is saved on the phone, so it says "Connect to the internet to keep working".
  - **Each record** (`SyncBadge.vue`, from the queue by the record's id): Saved locally (offline), Pending sync,
    Syncing, Sync failed, Conflict, Authorization blocked. Nothing once it's sent (the top bar says Synced). A badge
    that needs the person opens the Sync panel at that change (a conflict ready to review).
  - **Sync panel:** how many changes are in each state, the last run (complete, partly complete, server not
    reached), and when changes last reached the server (kept on the phone, `sync_state` "changes_sent"). Long
    queues show 50 changes, then "Show all".
  - **Meetings** (read-only, `OfflineNote.vue`, the same look as `OfflineDataNote`): "Offline, read-only… Saved
    on this phone: <date> (<how long ago>)."; never "synced" or "pending", since nothing is sent. See offline
    Meetings above for its empty states.
  - **Pages** (`OfflineDataNote.vue` in My Tasks, Issues & Bugs, QA Center): "Showing locally saved data from
    <date> (<how long ago>)", "Loading saved records…", "Some changes are saved on this device and have not yet
    been synchronized."; with nothing saved, "No offline data is available for this module yet. Connect to the
    server to load your records."
  - **A request with no message of its own** (`requestFailureMessage`, used by `http.js`, web too): no answer
    and no network on the device, "No internet connection. Check your connection and try again."; no answer with a
    network, "DevFlow can't reach the server right now. Try again in a moment."; too slow, "DevFlow's server took
    too long to answer. Try again."; 401, 403, 404 ("This item wasn't found. It may have been deleted or moved.")
    and 5xx in plain words. Never a status code, a URL or "the backend"; the server's own message wins when it
    sends one (its 500 is already generic).
  - **Errors** (`src/utils/errorMessages.js`): network, server unavailable, session ended, access denied,
    validation, conflict, phone storage. The phone database's technical text never shows ("Saved data could not be
    loaded. Try reopening the application."); developers get the error's code and message in the console (logcat).
  - **Notifications:** ongoing states live in the top bar and the panel; toasts only for what a run changed (sent,
    partly sent, a new conflict, access newly blocked), never repeated for a state that stays, never with a
    record's contents. Identical toasts refresh instead of stacking.
- **Live updates:** the app asks for a one-time ticket (30 seconds) with its token, then opens `/api/live?ticket=...`
  (a WebSocket can't send the token). Signing the phone out closes it.
- **Phone-specific behavior** (`src/platform/nativeApp.js`, nothing in a browser): the hardware back button
  does what Escape does first (closes the dialog on top, asking when a form has unsaved changes; closes chat
  @mention suggestions, a menu, the drawer or the search panel; in search with text typed, clears the text),
  then goes back a page, and on the first page moves the app to the background instead of closing it. The status
  and navigation bars never cover the page (Capacitor 8 pads the WebView) and stay light in the phone's dark mode.
- **Not in the app yet: files** (QA evidence, bug attachments). Their links show "open DevFlow in a browser"
  instead of replacing DevFlow in the app's only window, and image previews don't load (they need the browser's
  session). Viewing and saving files needs extra plugins (a later step).
- **App:** this local build is "DevFlow Local", `com.jessrgomez.devflow.local` (the plain `com.jessrgomez.devflow` is
  the production release's alone), Android 7.0 (API 24) and up, built for Android 16 (API 36).
  App data (including the kept sign-in) is left out of backups and of transfers to a new phone
  (`allowBackup="false"`, `res/xml/data_extraction_rules.xml`): a reinstalled or new phone signs in again. Release
  builds allow HTTPS only; plain http is allowed in debug builds only
  (`android/app/src/debug/res/xml/network_security_config.xml`), for a development server.

Requires Android Studio (its SDK and its bundled JDK) and Node.js 22.12 or later.

```bash
# On the emulator, with the backend on this computer (port 8080, see below):
npm run android:sync     # build the pages for the app, then copy them and capacitor.config.js into android/
npm run android:open     # open android/ in Android Studio, then Run (or: npx cap run android)
```

- **Which API the app talks to:** `DEVFLOW_ANDROID_API_URL` when you run `android:sync` (default
  `http://10.0.2.2:8080`, the emulator's view of this computer). A phone on the same Wi-Fi:
  `http://<this computer's LAN address>:8080`, with the backend listening there (`DEVFLOW_ADDRESS=0.0.0.0`; only on a
  trusted network: the demo accounts share one password). A real server: its `https://` address. Other http addresses
  are refused. Sync again after changing it. The address is built into the app; there's no production address yet.
- **The API accepts the app's pages** (`https://localhost`, `DEVFLOW_APP_ORIGINS`) for token requests only: no cookie is
  accepted from them. Nothing to set up for the emulator or a phone.
- **Developing the pages:** `DEVFLOW_APP_URL=http://10.0.2.2:5173` with `npm run dev:android` (Vite on 127.0.0.1:5173)
  shows the pages from the Vite dev server instead (a phone: `npm run dev:android:lan` and the LAN address), so changes
  appear without syncing again (debug builds; the app then needs that server, and shows `public/app-unreachable.html`
  with "Try again" when it can't reach it). For live updates in this mode, add the address the app uses to the backend's
  `DEVFLOW_CORS_ORIGINS` (`http://localhost:5173,http://10.0.2.2:5173`). Unset it and sync again to go back to the
  built-in pages.
- The `android/` folder is the generated native project: the copied build (`app/src/main/assets/public`) isn't
  committed.
- If Gradle can't download with a TLS "handshake_failure", build with Android Studio's JDK:
  `JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"` (or build from Android Studio).

### Local database (Android app)

The Android app has a local SQLite database: My Tasks, Issues & Bugs and the QA Center are kept there, with the
changes made offline, and the cleanup on signing in and out uses it. No sync yet. The app opens it at start-up and keeps its schema up to date; if that
fails, the app works as before online (My Tasks then has nothing offline).

- **Where:** `src/offline/`. The database and repository load only inside the app (a browser never downloads
  them); the pure rule files (`taskChanges.js`, `bugChanges.js`, `qaChanges.js`) are small and also part of the browser build, where
  nothing calls them for data.
  - `database.js`: one connection, reused; statements run one at a time; transactions; migrations.
  - `migrations.js`: the schema, one numbered migration per version.
  - `localRepository.js`: the only way to read or write local data.
  - `nativeSqlite.js`: `@capacitor-community/sqlite` with SQLCipher.
- **Tables:** cached `projects`, `tasks` (bugs included), `bugs`, `test_cases` and `test_results`; `sync_state`
  (when data was last brought up to date); `pending_operations` (offline changes waiting to be sent, with their sync state and progress since version 2);
  `id_map` (drafts the server now has: local id, server id and key); `discarded_operations` (changes the person
  dropped, kept 30 days). Migration 2 rebuilt `pending_operations` in place, keeping every change and its order.
  - **Pending operations:** `changePendingOperation()` reads and rewrites an entity's one operation in a transaction
    (merged in place: same id and place in the queue); `pendingOperations()` lists them in the order first made. Each
    has a client UUID (its Idempotency-Key) and `base_version` (the server version it started from; bugs have
    none, so theirs keep `baseUpdatedAt` and `baseStatus` in the payload). No schema change was needed (Steps 5 to 7).
  - **Each row** keeps the server's JSON as returned (`payload`), plus the few columns queries filter on.
  - **Times** are UTC ISO strings with milliseconds, as the API sends them.
- **One user, one server:** every row belongs to a workspace (the server's address) and a user, and the
  repository scopes every statement to both. Table and column names come from the code, never from callers; values
  are always bound parameters.
  - **Not a wall:** this is a rule of the code. Everyone who signs in on the same phone shares one encrypted file.
  - **Cleanup** (`src/platform/offlineSession.js`):
    - `forgetOtherUsers()`: removes everyone else's rows, when someone signs in.
    - `keepOnlyProjects()`: forgets projects the person can no longer see, after each online check.
    - `clearAllLocalData()`: removes everyone's rows, when signing out.
    - `clear()`: forgets everything of one person's.
  - **Cached permission fields** (a bug's `availableActions`, `canEdit`) only describe the moment they were cached:
    they never decide what is allowed.
- **Encrypted at rest:** SQLCipher. The passphrase is made on the phone (random, 32 bytes) the first time and kept by
  the plugin in Android's EncryptedSharedPreferences (key in the Android Keystore); nothing is hard-coded, and app data
  is excluded from backups.
  - **Logs:** Capacitor logging is off (`loggingBehavior: 'none'`), so plugin calls (the passphrase once, then query
    values) never reach the device log, debug builds included.
  - **Clearing app data** removes the file and the passphrase together: the next start makes a new, empty database.
  - **Known gap:** if the stored passphrase alone becomes unreadable (a Keystore failure) while the file remains, opening
    fails (`unavailable`) until the app's data is cleared. The app keeps working online. Whether to delete and recreate
    the file automatically is decided with the offline stage, when it may hold unsent changes.
- **Adding a migration:** append `{ version: <last + 1>, statements: [...] }` to `migrations.js` and never change one
  that has shipped. Each runs in a transaction with its version number, so it applies completely or not at all; a
  failed one is retried on the next start. An app older than the database refuses it (`newer_schema`) instead of
  touching it.
- **Safety nets:**
  - A transaction that runs longer than 30 s is undone (`transaction_timeout`). Inside a transaction, use its own `tx`,
    never the database's outer calls.
  - A page reloaded in the middle of a transaction (signing out reloads the page) doesn't leave the database locked:
    the next page undoes it first.
  - Migrations can't contain SQL the plugin would rewrite: `--` comments, several statements in one, or `sql_deleted`
    and `last_modified` columns.
- **Tests:**
  - Unit tests run on Node's built-in SQLite (`nodeSqliteDriver.js`). They need Node 22.13 or later and are skipped
    on older Node.
  - `tests/android/localDatabase.device.js` checks the real database inside the app on an emulator or phone. It covers
    a page reload in the middle of a transaction and a full restart, and uses its own test database, never the app's.
- **Size:** SQLCipher adds about 9 MB to the debug APK (native code for four CPU types). A release built as an Android
  App Bundle only delivers the phone's own.
- **Extra packages:** the plugin requires `jeep-sqlite` (its browser version, with `sql.js` and Stencil), installed but
  never used or bundled.
- **Android permissions:** `USE_BIOMETRIC` (and `USE_FINGERPRINT` before Android 9), for unlocking offline access;
  `ACCESS_NETWORK_STATE`, so the app knows when the network goes and comes back.

## Android groundwork (backend)

Backend groundwork for the coming Android app, which will change things offline and sync them later. The
web app doesn't use any of it and works exactly as before. Details: `backend/README.md`, "Conventions".

- **No more lost task edits.** Two people editing the same task at the same moment used to risk one change
  overwriting the other. Edits of a task now apply one after the other, each on the latest version.
- **Task versions.** Tasks have a `version` that goes up with every saved change. A client sending
  `If-Match: "<version>"` gets **409** `version_conflict` (with the latest task) instead of overwriting a change
  saved since it last looked.
- **Safe retries.** A change sent with `Idempotency-Key` is applied once, however often the app retries it
  after a lost connection; the retry gets the first answer back.
- **Error codes.** Every error answer has a stable `code` (`not_member`, `read_only`, `restricted`,
  `version_conflict`...) next to its message, so the app can tell why a change was refused.
- **For sending offline changes (Step 8, no migration):** a key's stored answer now commits together with the
  change itself (a crash leaves neither, so a retry runs once); the fingerprint includes `If-Match`. Bugs have a
  `version` (`If-Match` on edits and workflow steps; a step with the wrong `expectedStatus` is `version_conflict`
  with the bug as it is now). `GET /api/tasks/{id}`. `Recorded-At` on task creation: the due-date rule counts from
  that day (up to 7 days back). `expectedTestCaseUpdatedAt` on a test result: `version_conflict` if the case changed.
- **Database:** `V12__task_versions.sql` adds `tasks.version`; `V13__idempotency_keys.sql` adds one table.
  Both only add. They run automatically when the backend starts, so deploying this build migrates that
  environment's database.

## Role permissions (RBAC with module-level permissions)

Admins configure what each role can see and do in **Team & roles → Permissions** (`/team?section=permissions`).
The matrix DevFlow ships with is the set of rules from before, so nothing changes until an admin edits it.

- **Two views of one matrix.**
  - **Workspace roles** (Admin, Manager, Member, Viewer):
    - their workspace permissions: projects, Team & roles, settings and permissions
    - what they give in the projects they see
  - **Project roles** (Project Manager … QA Engineer, and "No project role"): what each adds in the projects
    where its holder works.
  - The matrix is grouped by module, and each column shows how many people hold the role.
- **Module visibility = the module's view permission.**
  - The modules with one: Issues & Bugs (`bugs.view`), QA Center (`qa.view`), Team Chat (`chat.view`) and
    Releases (`releases.view`).
  - Without it, the module leaves the desktop and mobile sidebar. Its pages answer with the **Access denied**
    page, even from a direct URL.
  - The API refuses its data: lists, pages, attachments and evidence, chat history, search results,
    notifications, activity entries and live updates.
  - Its actions don't apply either: no `qa.execute` without `qa.view`.
  - Bugs also leave the board, My Tasks and search.
  - The project itself, its board and tasks, the dashboard and your own settings stay with everyone on the
    project.
- **Workspace and project permissions stay separate.**
  - Seeing every project is itself a permission (`projects.work_in_any`), on for admins by default. Without it,
    an admin sees only the projects they are on.
  - A role without "Work in their projects" (`projects.work_in_own`; viewers by default) is read-only whatever
    its project role.
- **Guardrails** (enforced by the API, shown locked in the matrix):
  - The admin role always keeps `users.view`, `users.manage`, `permissions.view` and `permissions.manage`, and
    there is always at least one active admin.
  - Only the admin role can have `permissions.*`.
  - Approvals keep their separation of duties: nobody approves their own work, whatever the matrix says.
- **Changes apply at once.**
  - The next request of everyone uses the new matrix.
  - Every open page reloads its permissions live (`permissions.changed`), updates the sidebar and buttons, and
    leaves a page it may no longer show, without a full reload.
  - The change is in the audit log (`permissions.changed`, with what was added and removed per role).
- **Per-person restrictions** in Project members still turn permissions off for one member of one project.
  The module view keys can be restricted there too.
- **Database:** `V11__role_permissions.sql` adds one table, `role_permissions`, and stores the default
  matrix. It only adds.
- **Not included:**
  - Delete permissions: DevFlow has no delete features yet.
  - A separate "tasks.view": the board is the project itself.
  - Per-project matrices: the matrix is global, and restrictions handle single people.

## Project groups (collaboration, Phase 2)

Every project has a **project group** in Team Chat: one channel, listed first and shown under the project's
name ("Customer Portal"), for announcements and anything about the project.

- **Made with the project.** Creating a project adds its group in the same transaction (if one fails, neither
  is saved). Only one per project: the database refuses a second one.
- **Its members are the project's members.** It is a public channel, so who can read and post follows the
  project: people added to the project see it (with its history) right away; people removed lose it, old
  messages included, also by a direct API request. Their messages stay for the others. Deactivated accounts
  can't sign in; reactivated ones get it back. Viewers read it but can't post (as in every channel).
  The group's header shows how many members it has now, updated live as people are added or removed.
- **DevFlow Bot** posts one "Project created" message: the project, who created it (and their workspace role),
  how many members. It is a `system` message, shown as the bot in a card; nobody is notified. The saved
  message keeps the count at creation (it is never edited); Team Chat shows the current number in its
  "Members:" line, live, like the header.
- **Existing projects:** their public `#general` is their group (demo data). For a real database, run
  `backend/scripts/backfill-project-groups.sql` by hand once (see that file); it is safe to run again.
- Not in this phase: notifications about it, Lark or WhatsApp.

## Settings (step 4d)

**Settings** replaces the "planned" page. Every section is checked again by the API.

| Section | Who | What |
|---|---|---|
| Profile | everyone | Name, job title, avatar color (initials follow the name). Email and workspace role stay with an admin. |
| Notifications | everyone | Work assigned to me, mentions, replies on my work, bug updates. A kind that's off isn't created at all. |
| Password & security | everyone | Change password, the password rules, how long a session lasts. |
| Projects | admins, managers on the project, its Project Manager (`settings.manage_project`) | The project's name, description and color. The key never changes; members stay in Team & roles. |
| Workspace | admins (`settings.manage_system`) | Workspace name (shown under DevFlow in the sidebar, live) and the session timeout (1–24 hours, from the next sign-in). Changes are in the audit log. Also a read-only security overview: password rules, sign-in pauses, CSRF, secure cookies, account removal, webhooks. |

- **New permission keys:** `settings.manage_system` (workspace) and `settings.manage_project` (project,
  restrictable). The Project Manager now edits their project's details too, from Settings or **Edit project**.
- **Migration** `V9__settings.sql` only adds tables: `notification_preferences` (no row means everything on, as
  before) and `workspace_settings` (one row: name "DevFlow", 8 hours, the session timeout used until now).
- Still to come: release approvals (step 4c).

## Testing and regression (Phase 9)

**Managers now see only their projects.** Admins see and run every project. Managers create projects and
run the ones they're members of, with the leads' permissions there; they join a project they create. A
project role is still needed for approvals (`bugs.verify`, `tasks.review`, `qa.verify`), and the workspace
permission is now `projects.manage`. Demo: Sofia (manager) sees Customer Portal and Field Service App, not
Payments API.

What was run, and where each scenario is checked:

| Scenario | Checked by |
|---|---|
| Admin: every project, people, audit log, workspace settings | `RoleScenariosIT`, `SettingsIT`, `EndpointSecurityIT`, browser (sweep, Settings) |
| Manager: assigned projects only | `RoleScenariosIT`, `ProjectAccessIT`, `AccessIT`, browser (project list, `/projects/PAY`) |
| Tech Lead runs work only where they lead | `RoleScenariosIT` (Marcus: Tech Lead in PAY, developer in WEB) |
| Developer works on their own assignments | `RoleScenariosIT`, `WorkflowRbacIT`, browser (Phase 8) |
| QA runs tests and verifies fixes | `RoleScenariosIT`, `QaIT`, `BugsIT`, browser (Phase 8) |
| UI/UX works on design tasks, not QA or releases | `RoleScenariosIT` |
| Viewer attempts restricted actions | `EndpointSecurityIT` (every write endpoint), `RoleScenariosIT`, browser |
| Several projects, different roles per project | `RoleScenariosIT`, `ProjectPermissionsTest`, browser (dashboard focus per project) |
| Project switching | browser (Phase 6: permissions reload on switch; Phase 4a: dashboard focus) |
| Direct API calls without permission | `EndpointSecurityIT` (lists every endpoint; 401 / 403 / 404) |
| Direct route navigation without permission | browser (Phase 6 and the Phase 9 sweep: `/team`, `/issues`, another project's URL) |
| Role change during a session | `AuthIT`, browser (Phase 6: demoted while on Team & roles) |
| Deactivated account | `AuthIT`, `EndpointSecurityIT`, `WorkflowRbacIT` (no new work) |
| Soft-deleted account | `RoleScenariosIT` (session ends, sign-in refused) |
| Search filtering | `ProjectAccessIT`, `RoleScenariosIT` (other projects, private channels), `EndpointSecurityIT` |
| Existing features after RBAC | the whole suite, and every earlier browser check run again |
| Desktop, tablet, mobile | browser sweep: 5 people × 10 pages at 1280, 820 and 375 px (layout, sidebar mode, no sideways scroll) |

Not tested, and why:
- **Release approvals:** not built yet (step 4c).
- **Real phones, tablets and other browsers:** the checks use headless Microsoft Edge (Chromium) at phone
  and tablet sizes, not real devices, Safari or Firefox.

## Workflows with RBAC (Phase 8)

The existing workflows, with who may take each step. No status was added: tasks keep To do, In progress,
In review, In QA and Done, and bugs keep their workflow.

- **Development flow** (stories and tasks, `task/TaskWorkflow.java`, mirrored in `src/utils/taskWorkflow.js`):

  | Step | Move | Who |
  |---|---|---|
  | PM / BA creates the requirement | new task in To do (or In progress) | `tasks.create`; new tasks can't start further on |
  | Lead assigns work | assignee | `tasks.assign` (anyone can take work themselves) |
  | Developer implements | To do → In progress → In review | the assignee, anyone picking up unassigned work, or a lead |
  | Technical review | In review → In QA | `tasks.review`: the Team Lead or Tech Lead, **not** whoever sent it to review |
  | QA testing | In QA → Done | `qa.verify`: QA Engineers, Team Lead, Tech Lead, **not** the implementer or the reviewer who passed it |
  | Changes / QA failed | back to an earlier status | the stage's reviewer or QA, the assignee, or a lead; reopening Done: QA or a lead |
  | Release approvals, deployment | the release's own steps | `releases.deploy` (approvals come with step 4c) |

  - Forward moves go one step at a time, so review and QA can't be skipped.
  - No workspace role grants `tasks.review` or `qa.verify`: an admin approves only as the project's lead.
  - The board and the task panel only offer the moves allowed, and say whom the task is waiting for. A move
    that isn't allowed is explained without calling the API, and the API refuses it anyway (403).
  - The history decides who worked on a task. Only forward moves count, so requesting changes or failing QA
    doesn't stop a reviewer or tester from approving later.
- **Bug fixing flow** (unchanged `BugWorkflow`):
  1. QA or a developer reports.
  2. A lead triages or assigns.
  3. The assignee fixes it and sends it to QA.
  4. QA verifies (never the fixer). A pass makes it verified, then closed.

  **Fail:** a fix now goes back to development by QA (`bugs.verify`) or by its own assignee, not by any
  other developer.
- **Account management:**
  - The lifecycle is unchanged: active → deactivated → removable after 30 days → admin-confirmed soft removal
    → optional restore.
  - Project roles don't bypass account restrictions: deactivated and removed accounts, and viewers whatever
    their project role, aren't offered and can't be given new work.
  - Deactivated and removed accounts also can't be added to a project or private channel, or be
    @mentioned.
  - What they already have (assignments, memberships, roles) stays for when they come back.

## Backend authorization (Phase 7)

The API enforces everything the screens show, whatever a client sends. See **Authorization** in
`backend/README.md`. In short:

- **Every endpoint** needs a session (401 otherwise) and the right effective permission in the record's
  project (403). A test lists every endpoint and fails when a new one isn't covered.
- **Nothing from the client is trusted:** roles, permissions, ids and project ids in requests.
- **No privilege escalation:** nobody raises their own role or changes their own project role or restrictions.
- **Accounts:** removing one takes `users.remove` and 30 days' deactivation. The last active admin stays,
  even when two admins act at once.
- **Audit log:** membership changes (project members, roles, restrictions, private channels) are recorded.
- **Emails:** other people's emails are only sent to admins.
- **Revalidation:** changes apply at the next request.

## Navigation and access in the UI (Phase 6)

The screens follow the same permissions as the API, from one place. Hiding a button is not a security
control: the API still checks every request (`AccessPolicy`).

- **One rule for modules.** Each module in `src/constants/modules.js` says who it is for (`access`): everyone
  (Dashboard, Settings), people on at least one project (My Tasks, Projects, Issues & Bugs, QA Center, Team
  Chat, Releases; admins and managers always), or Team & roles (admins, and whoever manages some project's
  members). `canOpenModule` (`src/utils/permissions.js`) is the only place this is decided. The sidebar, the
  user menu, the router guard (`meta.module` on each route) and the layout all ask it, so a hidden link is
  also a refused URL (**No access** page).
- **One helper for actions.** Components ask `usePermissions(project)` (`src/composables/usePermissions.js`):
  `can` for workspace keys, `canIn` and `whyNot` per project, `canWork` and `readOnlyReason`. Buttons a person
  can't use aren't shown:
  - New task, Edit project and Edit test case
  - Record result, Record deployment and Mark as released
  - assigning to others, the members of private channels
  - on Team & roles, Add person, the role picker and Reset password (`users.manage`), Deactivate
    (`users.deactivate`), Remove (`users.remove`) and Restore (`users.restore`)

  Project cards say **Members** (view only) instead of **Members & roles** for people who can't manage them.
- **Permissions stay current.** They're loaded again:
  - when another project is chosen in the project selector or by URL
  - after any **403** from the API (the screen offered something no longer allowed)
  - when the tab comes back into view
  - on the live events that already did so (project or role changes)
- **Revoked access.** Taken off the project a page shows: you're moved to the module's page for a project you
  still have, with "You no longer have access to WEB." Role changed so a page is no longer yours (e.g. Team &
  roles after becoming a viewer): back to the dashboard, with a notice. Session ended elsewhere (password
  reset, deactivated, timed out): the sign-in page says so and returns you afterwards.
- The layout, the responsive sidebar (drawer, rail, full) and the project selector are unchanged.

## Granular permissions (Phase 5)

Every action checks its own permission key, and a lead can turn a permission off for one member of one
project.

- **Keys.** Workspace (from the workspace role, sent with the session): `projects.create`,
  `projects.manage_all`, `projects.work_in_any`, `projects.work_in_own`, `users.view`, `users.manage`,
  `users.deactivate`, `users.remove`, `users.restore`. Per project (`GET /api/projects/permissions`):

  | | PM | Team Lead | Tech Lead | Developers | UI/UX | QA | no project role | admin / manager |
  |---|---|---|---|---|---|---|---|---|
  | `projects.view` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ (admins: every project; managers: theirs, Phase 9) |
  | `tasks.create`, `tasks.update`, `bugs.create`, `bugs.update`, `bugs.reopen` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
  | `chat.send`, `chat.manage_channels` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
  | `tasks.assign`, `bugs.assign`, `bugs.triage`, `bugs.close` | ✓ | ✓ | ✓ | | | | | ✓ |
  | `bugs.verify`, `qa.verify` | | ✓ | ✓ | | | ✓ | | only with one of those roles |
  | `tasks.review` (Phase 8) | | ✓ | ✓ | | | | | only with one of those roles |
  | `qa.create`, `qa.execute` | | ✓ | ✓ | | | ✓ | ✓ | ✓ |
  | `releases.manage` (plan releases) | ✓ | | ✓ | | | | | ✓ |
  | `releases.deploy` (record deployments) | | | ✓ | | | | | ✓ |
  | `projects.manage_members` | ✓ | ✓ | | | | | | ✓ |
  | `projects.update` | | | | | | | | ✓ |

  Viewers only get `projects.view`. Seeing a project means seeing all of its modules, so there are no separate
  `tasks.view`, `bugs.view`, `qa.view`, `chat.view` or `releases.view` keys. Documented for later and not
  built yet: `releases.approve_technical`, `releases.approve_qa` and `releases.approve_business` (step 4c).
  `settings.manage_system` and `settings.manage_project` came with Settings (step 4d).
- **How effective permissions are worked out** (`auth/ProjectPermissions.java`):
  1. the workspace role
  2. membership
  3. the project role (several roles add up)
  4. ownership of the record: anyone can take work themselves; the assignee starts and sends their own fix;
     the reporter closes their own bug; anyone in a private channel can leave it
  5. explicit restrictions on the membership, which only take away and also switch off the ownership paths

  The same table is checked by the backend and frontend tests (`backend/src/test/resources/permission-matrix.json`).
- **Restrictions.** In **Members & roles**, each member has a **Permissions** panel listing what their roles
  give. Turning one off applies in that project only and is audited. Nobody changes their own restrictions.
  Only managers and admins restrict a Project Manager, a manager or an admin. `projects.view` can't be
  restricted: take the person off the project instead. A restricted action answers 403 with the reason
  ("“Assign tasks” is turned off for you in Customer Portal…"), and the screens hide or explain it.
- **No admin bypass.** Restrictions apply to admins and managers who are members, like anyone else.
  `bugs.verify` still needs a QA or lead project role, and no one verifies a fix they worked on.
- **Changed behaviour:** a Project Manager plans releases (`releases.manage`) but recording deployments is
  now the Tech Lead's (`releases.deploy`), plus managers and admins.

## Module access, step 4a: dashboards, team workload and Team & roles

Same sidebar and pages; what each page puts first now follows your role in the selected project.

- **Dashboard** (`src/utils/dashboardFocus.js`):

  | Who | Summary cards | Panels |
  |---|---|---|
  | Admin | Open work, without an assignee, open bugs, awaiting QA | Workspace overview (projects, accounts), team workload |
  | Manager, PM, Team Lead, Tech Lead | the same | Team workload (links to the board filtered to each person) |
  | Developers, no project role | Assigned to me, my work in progress, bugs assigned to me, awaiting QA | My tasks |
  | QA Engineer | Testing queue (bug fixes to verify), assigned to me, open bugs, last test run | Testing queue, my tasks |
  | UI/UX Designer | Assigned to me, in review, done, awaiting QA | My tasks, your work in review |
  | Viewer | Open work, in progress, open bugs, awaiting QA (read-only notice) | Recent tasks |

  Someone who is a developer in one project and a lead in another sees the matching dashboard per project.
- **My Tasks:** whoever assigns work in a project (PM, leads, managers, admins) also gets **Team workload**
  (`/my-tasks?view=team`): open work per member for each of those projects, updated live.
- **Team & roles:** admins keep **People & workspace roles** (accounts, deactivation, removal, unchanged) and
  get a **Project members** section. Managers and a project's Project Manager or Team Lead now open Team &
  roles too, but only see **Project members** for the projects they manage. Developers, QA, UI/UX and viewers
  don't see it. Global user management stays admin-only (the API checks the same).
- **Team Chat, private channels (step 4b):** a new channel is **public** (everyone on the project) or
  **private** (only the people chosen; you're always in channels you create). A private channel shows a lock
  and its member count; its members add people or leave from **Members**. Anyone else, admins and managers
  included, doesn't see it at all: it isn't listed, a link to it reads as "no such channel", its messages
  aren't sent to them live, only its members can be @mentioned in it, and it stays out of the activity feed.
  Demo: `#leads` in the Customer Portal (Sofia and Daniel).
- Next step: release approvals (4c). Settings (4d) is done, see above.

## Role-based access, step 3: permissions per project

What you can see and do now depends on your workspace role **and** your role in each project.

- **Seeing projects:** admins see every project; everyone else (managers and viewers too) sees only the
  projects they're members of. Other projects are left out of the project list, boards, My Tasks, Issues &
  Bugs (also "All projects"), QA, chat, releases, search and live updates, and the API refuses their data
  (403). Taking someone off a project removes it from their screen right away.
- **Per project** (the API sends each person their permissions per project; the screens only offer those):

  | | PM | Team Lead | Tech Lead | Developers | UI/UX | QA | no project role | admin / manager |
  |---|---|---|---|---|---|---|---|---|
  | Tasks, bugs, comments | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
  | Assign work to others | ✓ | ✓ | ✓ | | | | | ✓ |
  | Triage and close bugs | ✓ | ✓ | ✓ | | | | | ✓ |
  | Test and verify fixes | | ✓ | ✓ | | | ✓ | | only with one of those roles |
  | Write and run tests | | ✓ | ✓ | | | ✓ | ✓ | ✓ |
  | Releases and deployments | ✓ | | ✓ | | | | | ✓ |
  | Members and project roles | ✓ | ✓ | | | | | | ✓ |

  Everyone can still assign work to themselves. Viewers stay read-only whatever their project role.
- **No approval bypass:** a fix is verified only by a QA Engineer or lead of the project who didn't make it;
  being an admin or manager isn't enough.
- Not in this step: release approvals, Settings, dashboards per role (step 4a above adds the dashboards).

## Role-based access, step 2: project roles

Besides their workspace role (admin, manager, member, viewer, unchanged), people now have a **project role**
in each project they're on: Project Manager, Team Lead, Tech Lead, Frontend Developer, Backend Developer,
UI/UX Designer or QA Engineer. Someone can be a Frontend Developer in one project and a Tech Lead in another.

- **Members & roles** (on each project card): everyone can see who does what. Managers, admins and the
  project's Project Manager or Team Lead can add and remove members and change their roles.
- Rules the API enforces: nobody changes their own project role; only managers and admins add, change or
  remove a Project Manager; a project role never lifts a viewer or a deactivated/removed account.
- Every member and role change is in the audit log (`project.member_added`, `project.member_removed`,
  `project.role_changed`).
- Existing members start without a project role and keep the rights they had. The demo people get roles
  from their job titles (demo data only).
- Step 3 (above) turns these roles into permissions.

## What Phase 3 adds

**Issues & Bugs** (`/issues`), replacing the "planned" page.

- **Dashboard**: cards for total, open (open or triaged), in progress (being fixed or tested) and resolved
  (verified or closed) bugs; search by ID, title or description; filters for status, severity, priority and
  assignee; sorting (newest, oldest, most severe, recently updated); 20 bugs per page. Everything is in the
  URL (`/issues?project=WEB&severity=critical&page=2`) and done by the API. The list shows the selected
  project; **All projects** is only shown when chosen in the scope picker.
- **Reporting** (Report bug): title, description, steps to reproduce, expected and actual result, severity,
  priority, environment, browser/device, assignee, related task and attachments. The bug ID is the project's
  next key (WEB-153), generated by the API; the reporter is always the person signed in.
- **Bug page** (`/issues/WEB-145`): details, the workflow bar, reproduction, attachments and QA evidence,
  comments (the bug's ticket discussion, so @mentions and Team Chat work the same), the history with every
  step and its note, the related task and the QA verification results.
- **Workflow**: Open → Triaged → In progress → Ready for QA → QA testing → Verified → Closed, plus
  *Fail QA* (back to In progress) and *Reopen* (back to Open; closed bugs for 90 days). The API decides
  who can take each step and the page only offers those:

  | Step | Who | Needs |
  | ---- | --- | ----- |
  | Triage | managers and admins | |
  | Start work | the assignee, managers, admins | an assignee |
  | Send to QA | the assignee, managers, admins | a note on the fix |
  | Start testing, Verify fix | anyone working in the project **except the assignee** | Verify: a note |
  | Fail QA | anyone working in the project | a note |
  | Close | the reporter, managers, admins | |
  | Reopen | anyone working in the project | a reason |

- **Bugs are still tasks** (type Bug), so the board, My Tasks, releases and search keep working. A bug's board
  column follows its workflow status (Open/Triaged = To do, Ready for QA/QA testing = In QA,
  Verified/Closed = Done). Bugs can't be dragged on the board or have their status or type changed in the task
  form: that would skip QA. The task details link to the bug page.
- **QA Center**: a failed test's new bug starts with the test's steps, expected results and what happened.
  Linking a failure to a fixed bug fails its QA (or reopens it); a passing retest verifies the fix (if the bug
  was sent to QA and the tester isn't its assignee).
- **Notifications** for each step go to the people waiting on it and open the bug page; global search opens
  bugs there too. Closed bugs can't be edited; reopen them first.

## What Phase 11 adds

**Project calls and meetings.** Every project team (developers, QA, backend, the PM) can meet in one click.
The video stays in the team's own app (Google Meet, Microsoft Teams, Zoom or Jitsi): DevFlow keeps the link,
announces calls and schedules meetings with reminders. It does not host video.

- **Call link per project** (Settings › Projects, for whoever has `settings.manage_project`). Only https links
  to `meet.google.com`, `teams.microsoft.com`, `teams.live.com`, `zoom.us` (and `*.zoom.us`) and `meet.jit.si`
  are accepted, so nobody can plant a phishing link behind a button. The same check is used before any link
  is put in a button (`src/utils/meetingLink.js`, backend `MeetingLinks`, one shared test table).
- **Join call / Start call** in Team Chat (a strip under every project channel's and ticket discussion's
  header, with the next meeting: "Next: Daily standup · 9:30 AM", or "Now: ..." while it's on, and **Schedule
  meeting** for those who may schedule, in the same dialog as the Meetings page; from a ticket discussion the
  title starts as "WEB-147: Billing address ..."), on the project board (Join) and on the
  Meetings page. Both open the call in a new tab, or in the call's app on Android. Start call also tells the
  team: DevFlow Bot posts "Daniel started a call." with a Join button in the project group, it goes in the
  activity feed, and everyone online gets a toast with Join. One start per project every 3 minutes.
  DevFlow is honest about what it knows: who started a call and when, not who is still in it.
- **Meetings** (`/meetings/WEB`, its own module in the sidebar): schedule, edit and cancel meetings with a
  title, description, agenda (below), start in a time zone (yours by default), length, repeat (once, every
  weekday, every week), who's invited (the whole project, or chosen people) and an optional link of its own
  (else the project's). Repeats keep their local time in their own time zone, also when the clocks change: a
  9:30 standup in Berlin is at 9:30 in winter and summer (`src/utils/meetingOccurrences.js` and backend
  `MeetingOccurrences`, one shared test table with the daylight-saving cases). Cancelling cancels every
  occurrence.
- **Agenda:** a meeting can have an agenda: up to 20 items in order, each with a title, optional details and
  optional minutes (1 to 480). They're added, edited, removed and moved up or down in the same Schedule /
  Edit dialog (the Meetings page and Team Chat), and saved with the meeting as one list. Each meeting card
  shows "Agenda · 4 items · 55 min", open for the meeting you opened from a link, notification or reminder.
  The form says when the items add up to more than the meeting (it doesn't stop you). No agenda is fine.
  Whoever may schedule meetings (`meetings.manage`) edits the agenda; whoever sees Meetings reads it. Changing
  only the agenda notifies nobody (it's in the activity feed and updates live). The meeting's free-text
  field is now called "Description" (the API keeps its name, `agenda`). Same rules and messages in
  `src/utils/meetingValidation.js` and backend `MeetingValidator`.
- **Related Tasks & Issues:** an opened meeting (`/meetings/WEB?meeting=<id>`, or click a meeting's title)
  lists the tasks, stories and bugs it's about, with their key, status, priority or severity, assignee and due
  date; each opens its task (the board's drawer) or bug page. **Link Task** and **Link Issue / Bug** pick
  several existing items of the project (search, status and assignee filters); unlinking asks first and
  removes only the link, never the task. A task's drawer and a bug's page show its **Related meetings**,
  each opening the meeting. Whoever may schedule meetings (`meetings.manage`) links and unlinks; only work of
  the meeting's own project, and only what you can see (bugs need Issues & Bugs, for listing too). A newly
  linked item's assignee is notified ("Meetings and calls" setting). Online only, and not in demo mode
  (the demo data has no links).
- **Developer & QA meeting workflows:** a meeting now has a kind: a plain meeting, a **Daily Standup**, a **Bug
  Review** or a **Sprint Review** (about one of the project's existing sprints). New ones start with their kind's
  agenda; changing a meeting's kind never touches its agenda. The Meetings page has views: All meetings, My
  meetings, Daily Standups, Bug Reviews, Sprint Reviews. The opened meeting shows its kind's section:
  - *Daily Standup*: one standup day at a time (a weekday standup gets new updates each day). Each participant
    posts their own update (yesterday, today, dependencies, "I need help", and the existing tasks they
    completed or plan; naming a task never changes it), reports blockers (the task or bug, who can unblock it,
    a follow-up date) and records how they were resolved. A summary counts what was posted. Participants, the
    organizer and whoever may schedule meetings see the updates; others see the counts.
  - *Bug Review*: the bugs linked to the meeting are under review, with their details as the bug has them.
    Participants record a decision (confirmed, duplicate, cannot reproduce, deferred...) and what it proposes
    (severity, priority, developer, target date); someone who may triage bugs approves it; **Apply to bug**
    then changes the bug through its own rules and the applier's permissions. Nothing is closed from here.
  - *Sprint Review*: progress of the sprint's own tasks, completed and pending work, QA results from the QA
    Center (the pass rate counts executed tests only), blockers (standup blockers, open bugs, overdue work,
    failing tests), and **release readiness** assessments recorded and approved by people (kept as history;
    they never change a release or a deployment).
  - "Create task" in Related Tasks & Issues opens the board's new-task form and links the new task.
  New permission `meetings.participate` ("Take part in meetings": your standup update, proposing decisions),
  for everyone who works in the project; approving uses `bugs.triage` and `releases.manage`. Sprints are
  read-only in DevFlow (no sprint planning yet), so a Sprint Review needs a project with sprints. Online only,
  and not in demo mode (the demo app is unchanged).
- **Meeting attachments:** an opened meeting keeps its files: screenshots, specs, reports, slides and test
  evidence. Drag files in or choose them (images, videos, PDFs, text files, Word, Excel and PowerPoint; up to
  10 MB each, 6 at a time, 20 per meeting); each shows its progress and can be cancelled. Files are grouped
  by day, with a name search and a type filter. Images open in DevFlow's viewer and PDFs in the browser's;
  everything can be downloaded (Office files and CSV only ever are). Whoever sees the meeting sees its files;
  people who take part in it (or schedule meetings) attach; the uploader, the organizer or whoever schedules
  meetings removes. The server checks each file's type from its contents, not its name, and the same file
  can't be attached twice. People invited are notified ("Meetings and calls" setting). Stored in the database
  like bug attachments. Online only, not in demo mode; the Android app can't open files yet.
- **Minutes of Meeting:** each date a meeting met can have minutes, written in DevFlow or uploaded as a
  document (PDF, .docx or text; old .doc files must be saved as .docx or PDF). The editor starts from the
  meeting (title, times, organizer, who attended, its agenda) and records objectives, agenda notes,
  discussion points, observations, decisions, action items (owner, priority, due date, status, and a
  linked task: an existing one, or a new one from the board's form; nothing is created otherwise) and
  the next meeting. Draft → Published → Revised (a published version is never overwritten: revising works
  on a copy, and every revision stays viewable) → Archived. Export as PDF or Word, with DevFlow branding.
  Publishing tells the people invited, gives action item owners their items, and DevFlow Bot posts a link
  in the project group. The organizer and meetings managers publish; participants write drafts; an item's
  owner can mark its progress. Online only, not in demo mode.
- **Decision Log** (the Meetings page's Decisions tab): every decision of the project in one place, so none
  is lost in the minutes of one meeting. A decision says what was decided, why, when, who decided, the
  meeting it was decided in and the tasks and bugs it concerns. Published minutes add their decisions
  automatically (a revision that removes one marks it withdrawn; its text stays the minutes' own), and
  whoever schedules meetings records others by hand. Nothing is deleted: a decision that no longer holds is
  superseded (linked to the one that replaced it) or reversed (with the reason). Search and filters by
  status, source, meeting and date; the minutes link each decision to its entry. Online only, not in demo
  mode.
- **Notifications:** invites, time changes and cancellations notify the people invited, and a reminder goes
  out 10 minutes before each occurrence (once, however many servers run the job), as a notification and, on
  open pages, a toast with Join. Settings › Notifications has a "Meetings and calls" switch.
- **Follow-up reminders:** the action items of published minutes (with an owner and a due date, not done or
  cancelled; one linked to a task follows the task) and the open blockers of Daily Standups (with a
  follow-up date) are reminded about the day before they're due and the day after they passed, from 9:00 in
  the meeting's time zone. The owner is told (a blocker's responsible person, else its reporter); when it's
  overdue, the meeting's organizer too. Each reminder goes out once per date (a new date brings new ones),
  never for archived minutes or cancelled meetings, under the "Meetings and calls" switch. An action item's
  reminder opens its minutes.
- **Meeting history:** an opened meeting's "History" (closed until opened) lists what happened to it, newest
  first: scheduled, changed (and what changed: title, time, who is invited, agenda, call link, kind),
  cancelled, minutes, files, linked work, standup, review and readiness entries, and decisions. They're the
  meeting's entries of the project's activity feed (`activity.meeting_id`); entries from before V23 are
  linked when their title names exactly one meeting of the project, and every meeting shows when it was
  scheduled. The **Past meetings** tab lists the occurrences that are over, newest first, 30 days at a time,
  each with its minutes (drafts only for people who may write them), the decisions logged from them and its
  action items still open, and opens the meeting with that day's minutes. `meetings.view` for both; entries
  about a bug need `bugs.view`. Online only, not in demo mode.
- **Meeting templates:** a project's saved meeting setups (kind, title, description, agenda, length, repeat,
  usual start time and time zone, who's invited, link), so a recurring meeting is scheduled in a few clicks.
  The schedule form's "Start from" fills everything in but the date (people who left the project aren't
  invited); "Save as template" on a meeting starts one from it; the Templates tab lists, edits and deletes
  them. A meeting keeps no link to its template, so changing or deleting one changes no meeting. Whoever
  schedules meetings (`meetings.manage`) manages them; up to 50 per project, names unique in it. The
  built-in agenda of each kind stays the default. Online only, not in demo mode.
- **Dashboard:** "Today's meetings", across your projects, with Join for the one that's on or next.
- **Permissions** (role permission matrix, new "Meetings" group): `meetings.view` (see meetings and join calls)
  and `meetings.start_call` for every role, viewers included (starting a call changes nothing in the project,
  so it's the one action a read-only role keeps); `meetings.manage` (schedule, edit and cancel) for everyone
  who works in the project. Admins can change these per role, and leads can restrict them per member.
- **Android:** these features need the server, so they're hidden offline (the Meetings page says it needs a
  connection). Links to other sites are handed to Android, which opens the Meet, Teams or Zoom app if it's
  installed, else the browser.
- **Demo mode** (and the demo APK) answers the new endpoints from the demo data, recaptured from the API.

Later options, not in this phase: video inside DevFlow (a self-hosted Jitsi, "Option B"); Android
notifications when the app is closed (Capacitor local notifications); an `.ics` download for Google or Outlook
calendars; skipping one occurrence of a repeating meeting, and an end date for a series.

## What Phase 10 adds

**Delivery tracking: "Saan na?" (where is it now?) answered without asking anyone.** Built on the data Phase 9
already keeps (tasks, Git links, releases, deployments); one new table, for handoffs (migration
`V25__task_handoffs.sql`).

- **Task timeline** (task details, "Release & development"): one task's way to production as a short stepper:
  Started → Pull request → Code review → Release → Test environment → QA → Production, with "Where it is now"
  on top ("QA · Being tested on Staging"). The task's status decides where it is; Git links and deployments
  fill in the details, so teams without releases or GitHub still get a sensible timeline. While a task is in
  QA, what stops QA testing it is flagged: its release isn't on staging or UAT, that deployment failed, or the
  code was merged after the deployment. `src/utils/deliveryTimeline.js`.
- **Delivery page** (`/delivery/WEB`, sidebar "Delivery", same access as Releases: `releases.view`): a board by
  environment. Each column shows the release on that environment now (when, by whom or CI, the commit) and
  warns when the newest deployment there failed. A task sits in the furthest environment its release reached;
  production shows only the release on production now. "Waiting for a deployment" has work that is ready
  (in review, in QA, merged, or done in a release) but isn't deployed anywhere. Cards say **Ready to test**
  (in QA, on staging or UAT with its latest code), **Newer code not deployed**, and whether the developer
  wrote a **QA handoff**. Filters in the URL: `?show=ready` (for QA) and `?show=mine`. Online only: the Android
  app shows "needs a connection" here. `src/utils/deliveryBoard.js`.
- **Environments:** deployments can now go to **development, staging, UAT and production** (the Releases page,
  CI and the API). The readiness checklist's "Deployed for testing" counts staging or UAT.
- **Blocker radar** (dashboard, everyone): the project's work that has stopped moving, most serious first:
  failed deployments, tasks QA can't test yet, in review 2+ days or in QA 3+ days without a change, pull
  requests open 3+ days. "No change" is the task's last update, so it never claims more than it knows. Without
  `releases.view` it uses the tasks alone. The releases, deployments and Git links it uses load separately from
  the rest of the dashboard: if they fail, the radar falls back to the tasks (and says so, with Try again) and
  the other panels are unaffected. `src/utils/blockers.js`.
- **Dev → QA handoff** (task details, stories and tasks): what changed, how to test it, where (development,
  staging or UAT) and notes, written right in the panel by whoever may edit the task. "What changed" starts
  from the task's pull requests. One per task (writing it again replaces it); anyone who can see the task reads
  it, and it is flagged when a task in review or QA has none. Bugs have none: their report already says how to
  reproduce them. Not the QA Center's *bug handoff* (a failed test creating or linking a bug), which is
  unchanged. Live (`handoff.saved`) and in the activity feed ("handed over WEB-142 to QA"). Hidden offline in
  the Android app.
- **Tests:** unit tests for the timeline, the board, the blocker radar and the handoff rules; API tests for
  handoffs (`HandoffsIT`) and the new environments; the endpoint security list has the handoff endpoints.

## What Phase 9 adds

**Releases, Git integration, tests and deployment.**

- **Releases page** (`/releases/WEB`, `?release=2.14.0` opens one). For each project:
  - **Releases:** a version, an optional name, target date and notes. The list shows upcoming releases first,
    with progress bars.
  - **Readiness checklist:** all tasks done, no open bugs, the test cases linked to its tasks passing, and the
    latest staging or UAT deployment succeeded (Phase 10; it was staging only). Each line says what is left
    ("still open: WEB-131, WEB-147").
  - **Tasks:** added from the page ("Add tasks"; a task in another planned release moves) or removed. A release
    that has shipped keeps its tasks.
  - **Deployments:** development, staging, UAT and production (Phase 10 added development and UAT), recorded
    on the page or reported by CI. A successful production
    deployment marks the release as **released**.
  - **Release notes:** generated in Markdown from the finished tasks (New, Fixes, Improvements), with a Copy
    button.
  - **Who can do what:** managers and admins create releases and record deployments. Anyone who can work in the
    project plans tasks into planned releases. Viewers read.
- **Git integration (GitHub webhook):** commits and pull requests that mention a task key (in the message, PR
  title, description or branch name) are linked to the task. They show in the task's details ("Release &
  development") and on the Releases page, and update as pull requests are merged or closed. Deliveries must be
  signed with the webhook secret.
- **Deployment reporting from CI:** a token-protected endpoint your pipeline calls after deploying
  ([DEPLOY.md](../DEPLOY.md#reporting-deployments-from-ci)).
- **Live:** releases, deployments and Git links reach everyone's open pages like the rest of the app. The
  dashboard's activity feed shows releases and deployments; CI's are attributed to "CI".
- **Tests:**
  - Vitest unit tests for releases, validation, boards, permissions, QA, chat mentions, the HTTP client and
    the live connection's reconnect logic.
  - ESLint with the Vue rules.
  - New API tests for releases, the webhooks and serving the app.
- **Deployment:**
  - **One server:** with `DEVFLOW_STATIC_DIR` the API serves the built app on the same origin. Deep links work
    after a reload, hashed assets are cached for a year, and the app's pages get a strict Content-Security-Policy.
  - **Docker:** a `Dockerfile` (app and API in one image, non-root) and `docker-compose.yml` with MySQL.
  - **Health check:** `/api/health` for uptime checks.
  - **CI:** GitHub Actions.
  - **Guide:** [DEPLOY.md](../DEPLOY.md) covers the reverse proxy, upgrades, backups and a production checklist.

### Global search (top bar)

- **What it finds:** tasks, bugs, projects, people, QA test cases and releases, from the top bar. The searchable
  fields are:
  - **Tasks and bugs:** ID, title, description, assignee, status, and a bug's severity.
  - **Projects:** name, key and description.
  - **People:** name, email, job title and role.
  - **Test cases:** ID, title, suite and related ticket.
  - **Releases:** version, name and project.
- **Results:** grouped with icons and the matched text marked, at most 5 per group, exact IDs first. Choosing one
  opens it: a task on its board, a test case in QA, a release on Releases, a person on Team & roles for admins
  (or on a board filtered to them for everyone else).
- **Keyboard:** Ctrl+K (Cmd+K on a Mac) jumps to it; arrow keys and Enter choose; Escape clears, then closes.
- **Phones:** under 900px wide it's a search button that opens a full-width panel.
- **How it searches:** `GET /api/search` runs 300 ms after you stop typing, and a newer search cancels the older
  request. It's sign-in only, finds what everyone signed in may read, and leaves out deactivated and removed people.
- **Adding a module:** its category goes in `src/utils/search.js` and its query in the backend's `SearchService`.

### Account removal policy (Team & roles)

- **Tabs:** **Active**, **Deactivated** and **Removed**, with counts. You can search by name or email, filter
  by role, and on the Deactivated tab show only accounts that can be removed. The list shows 20 per page, and
  the tab, filters and page are kept in the URL.
- **Eligibility:** an account deactivated for at least 30 days, without interruption, shows "This account has
  been deactivated for over 30 days and is now eligible for removal." and its **Remove** button turns on. Before
  that, it shows the date it becomes removable. Reactivating restarts the 30 days.
- **Removing** asks first and is a soft deletion. The account moves to **Removed** and disappears from team
  lists and pickers (members, assignees, @mentions), but its tasks, comments, test runs and history stay.
  **Restore** brings it back as deactivated.
- **Enforced by the API:** removing yourself, removing too soon and non-admin access are all refused. Nothing
  is ever deleted automatically. Every account operation is in the audit log; the clock button on each row
  shows that person's history.

Not in Phase 9: GitLab or Bitbucket (only GitHub), changing task status automatically from Git (for example,
moving a task to Done when its pull request merges), deleting releases, a separate activity history page,
and running DevFlow on several servers (sessions and live connections are in memory).

## What Phase 8 adds

**Every module on the API, and live updates.**

- **No more mock data.** Projects, tasks, the Kanban board, My Tasks, the dashboard, QA Center (results and
  evidence files), Team Chat and notifications all read and save through the REST API, so changes are stored in
  MySQL and everyone sees the same data. `src/mocks/` is gone; the demo data comes from the backend's `demo`
  profile. Every role rule is now enforced by the API for everything, not only by the UI.
- **Live updates** over one WebSocket per tab (`/api/live`, see `src/services/liveService.js`). When anyone
  saves something, the API pushes it to everyone signed in, after it is committed:
  - **Boards and My Tasks:** cards move, appear and leave as others change them.
  - **Dashboard and Projects page:** they refresh in the background, without a loading flash.
  - **QA Center:** new cases, results and the bugs they create or close show up.
  - **Team Chat:** new messages appear in the open conversation, which counts as read once you can see it.
    Other conversations get unread and @mention counts, and new channels appear.
  - **Notifications:** the bell updates. Reading in one tab updates your other tabs.
  - **People and roles:** the Team page updates when another admin changes someone. A role change applies to that
    person's open pages at once: buttons appear or disappear, and a page they can no longer open sends them to
    the dashboard. Deactivating someone, or signing out, ends their live connection and shows the sign-in page.
- **Connection status** in the top bar: *Live*, or *Reconnecting…* while the connection is down. It reconnects
  by itself (sooner when the browser comes back online) and then reloads what the page shows, so nothing missed
  stays missing. Your own changes always save through the API, connected or not.

Not in Phase 8: editing conflicts (when two people edit the same task at once, the last save wins; the board
shows the newer version as soon as it arrives), "who's online" and typing indicators, and replaying missed
events (a reconnect reloads the page's data instead).

## What Phase 7 adds

**Sign-in, roles and protected pages**, enforced by the API and reflected in the UI.

- **Sign-in page** (`/login`). Every other page needs a signed-in session; you're sent to sign-in and brought
  back to the page you asked for afterwards (only pages of this app: a `?redirect=` to another site is ignored).
- **Server-side sessions**: the browser only holds an `HttpOnly`, `SameSite=Lax` session cookie that scripts
  can't read. Every change also needs a CSRF token (the `XSRF-TOKEN` cookie copied into the `X-XSRF-TOKEN`
  header by `src/services/http.js`). Signing in issues a new session ID and a new token.
- **Passwords** are stored only as salted BCrypt hashes. 10 to 64 characters, not your email. After 5 wrong
  passwords for an email, sign-in for it pauses for 15 minutes. Wrong email, wrong password and deactivated
  account all get the same answer, so the form doesn't reveal who has an account.
- **Four roles** (`src/constants/roles.js`): **admin** (everything, including people and roles), **manager**
  (creates and edits projects, works in every project), **member** (works in the projects they belong to),
  **viewer** (read-only). The API checks every change; the UI hides or disables what your role can't do and
  shows a "View only" note explaining why.
- **Team & roles** (`/team`, admins only): add people with a temporary password, change roles, deactivate and
  reactivate, reset passwords. There is always at least one active admin.
- **Your account** (user menu): see your role, change your password, sign out.
- **Sessions end at once** when someone is deactivated, has their password reset, or changes it on another
  device; the app asks you to sign in again (since Phase 8 right away, through the live connection).

Not in Phase 7: "forgot password" emails, two-factor sign-in, and per-project roles (a role applies to the
whole workspace).

## What Phase 6 adds

The **backend** in [`backend/`](../backend/): a Spring Boot 4.1 REST API (Java 21) that stores everything in
MySQL 8.4, with Flyway migrations. Setup, settings and the full API reference are in
[`backend/README.md`](../backend/README.md). In short: create a `devflow` database, then run
`SPRING_PROFILES_ACTIVE=dev,demo ./mvnw spring-boot:run` in `backend/` (only a JDK 21 is needed; the Maven
Wrapper downloads Maven).

- **Every endpoint the frontend services list** (projects, tasks, the current sprint, activity, QA summary,
  test cases, results, Team Chat, notifications), returning the same JSON shapes as `src/services/` do today.
  A check script compared all of them field by field against the mock services on the same data.
- **The mock database's jobs, done on the server and saved:** task and test case keys (WEB-153, TC-343),
  timestamps, activity entries, the QA bug handoff (create, link, reopen or close the bug in the same
  transaction as the result), @mention detection, notifications and per-user read markers.
- **Evidence files are stored** in MySQL and downloaded from the API. Their type comes from the file
  extension, and downloads are served so an uploaded file can never run as a page of the site.
- **The same validation as the forms**, with the same messages, returned as `{ fieldName: message }`.
- **Demo data:** the same people, projects, tasks, test runs and chat as the frontend's mock data had (removed
  in Phase 8), loaded on the first start.
- **Tests:** unit tests (`./mvnw test`) and integration tests on MySQL (`./mvnw verify`).

Not in Phase 6: sign-in and permissions (added in Phase 7), connecting the frontend and real-time updates
(Phase 8), deleting records.

## What Phase 5 adds

- **Team Chat** (`/chat/WEB/general`; `/chat` opens the project selected in the top bar). Tablet and wider:
  conversations on the left, the open one on the right, #general by default. Phones: the list, then the
  conversation with a Back button.
- **Channels** per project (`#general`, `#frontend`, ...). Anyone on the project can read and post. Create one
  with **+**: the name becomes lowercase-with-hyphens while you type and must be unique in the project.
- **Ticket discussions**: one conversation per task (`/chat/WEB/tickets/WEB-142`), opened from the task
  details panel (**Open discussion**). The header shows the task's status and assignee with a link back to it.
  Posting records a "commented on" entry in the project activity.
- **Messages**: grouped by day and author, a "New messages" divider where your unread messages start,
  task keys (WEB-142) link to the task. Enter sends, Shift+Enter adds a line, unsent text is kept per conversation.
- **@mentions**: typing `@` suggests project members (arrow keys, Enter or Tab to insert, Escape to close).
  Mentions are highlighted, and messages that mention you are marked.
- **Notifications** (bell): a mention, a reply in the discussion of a task assigned to you, or a task assigned
  to you creates one. Selecting a notification opens the message, task or test case; read state is saved
  (until reload) and "Mark all as read" works. Opening a conversation reads it and the notifications about it.
  Unread counts per conversation in the chat list (highlighted when they include a mention of you).
  After you post, the composer says who was notified.

Not in Phase 5: real-time delivery (Phase 8; teammates' messages only come from the seed data, and
notifications you create go to other people, so you see the "Notified ..." confirmation instead), editing or
deleting messages, threads, reactions, files in chat, direct messages, private channels, renaming or
archiving channels, notification preferences, @channel/@here.

## What Phase 4 adds

- **QA Center** (`/qa/WEB`; `/qa` opens the project selected in the top bar, and switching project there
  switches the QA Center too). Summary cards: pass rate, failed, ready for retest, blocked (+ not run).
- **Test cases**: title, suite, priority, the task or story it tests, preconditions and numbered steps,
  each with an expected result. Create and edit with validation and an unsaved-changes warning. Keys are
  per project (`TC-343`). The list is grouped by suite; filters (search, suite, last result incl.
  "Ready for retest") live in the URL.
- **Test case details** (`?case=TC-311`): current state, steps, and every result with its notes and evidence.
- **Results**: passed / failed / blocked. Failed and blocked need notes (actual result / what blocks it).
- **Evidence**: screenshots, recordings, PDFs and logs (up to 10 MB each) and http(s) links, up to 6 per
  result. Images show a thumbnail; everything opens in a new tab. SVG isn't accepted (it can contain scripts).
- **Failed-test handoff**: recording a failure can create a bug (steps, actual result and evidence
  links are copied into it) or link an existing bug. Bugs are tracked in Issues & Bugs (Phase 3).
- **Retesting**: a failed case is *Ready for retest* once its bug is In QA or Done. Running a failed case
  again is recorded as a retest: a pass can verify the fix (Phase 3 workflow), a new failure fails its QA or
  reopens it.
- Results add `test_passed` / `test_failed` / `test_blocked` entries to the activity feed, and the
  dashboard's *Awaiting QA* card now uses real results (the static QA summary mock is gone).

Not in Phase 4: deleting or reordering test cases or steps, test runs/cycles (a case's state is its newest
result), handing off an existing failed result without running the test again, editing or deleting results,
QA roles and permissions (Phase 7), storing evidence files (they live in browser memory until the UI uses
the backend in Phase 8; the backend stores them since Phase 6).

## What Phase 2 adds

- **Projects** (`/projects`): project cards with open tasks, open bugs, % done and members;
  create and edit projects (name, key, color, description, team members) with validation.
- **Project board** (`/projects/WEB`): Kanban columns To do → In progress → In review → In QA → Done.
  Drag cards with a mouse, or change status in the task details panel (keyboard and touch).
- **Task details** (`?task=WEB-142` in the URL): status, priority, assignee, due date, story points,
  sprint, reporter, description. Links to a task can be shared; Back closes the panel.
- **Create / edit tasks**: title, type, priority, status, assignee (project members), due date,
  story points, description. Inline validation, unsaved-changes warning, save errors shown in the form.
- **Filters** kept in the URL: search (title or ID), assignee (incl. "me" / unassigned), priority, type,
  and project on My Tasks. Invalid values in the URL are ignored.
- **My Tasks** (`/my-tasks`): your tasks across projects on the same board. Reassigning a task to
  someone else removes it with an explanation.
- Dashboard task titles link to the task on its board; the activity feed records your changes.

Not in Phase 2: deleting tasks, comments/attachments (Phase 3), sprint planning (new tasks go to the
backlog), manual ordering inside a column, moving tasks between projects, saving data across reloads.

## What Phase 1 includes

- **Sidebar:** Dashboard, My Tasks, Projects, Issues & Bugs, QA Center, Team Chat, Releases, Settings.
  Modules that aren't built yet open a "Planned · Phase X" page.
- **Top bar:** project selector (working, remembered per browser), search (disabled, marked
  "Coming soon"), notifications (read state is local only), profile menu (Sign out disabled until Phase 7).
- **Dashboard:** welcome section; summary cards for *Assigned to me*, *In progress*, *Open bugs*
  and *Awaiting QA*; My tasks with filters; Recent tasks table (ID, title, assignee, priority,
  status); current sprint; project activity feed; loading, empty and error states.

## Folder structure

The frontend is below. The backend lives in `backend/` (Maven project; its layout is in
[`backend/README.md`](../backend/README.md#code-layout)).

```
src/
  assets/styles/
    tokens.css          Design tokens: colors, type scale, spacing, radius, shadows, z-index
    base.css            Reset + shared classes (.btn, .icon-btn, .menu-panel, .skeleton, ...)
  components/
    base/               Generic building blocks: AppIcon, BaseBadge, BaseAvatar, AvatarStack, BasePanel,
                        BaseDialog (native <dialog>), FormField, PageHeader, ProgressBar, StateMessage, ToastRegion
    layout/             App shell: AppSidebar, SidebarNavItem, AppTopbar, ProjectSelector, NotificationMenu, UserMenu
    tasks/              Task pieces: status/priority/type/due date, TaskCard, KanbanBoard, KanbanColumn,
                        TaskFilters, TaskDetailsDrawer, TaskFormDialog, TaskKeyLink, TaskDevelopment (release + Git links)
    projects/           ProjectCard, ProjectFormDialog
    qa/                 QA Center: TestCaseTable, TestCaseFilters, TestCaseDetailsDrawer, TestResultHistory,
                        EvidenceList, TestResultBadge, BugHandoffNote, TestCaseFormDialog, TestResultFormDialog
    chat/               Team Chat: ChatSidebar, ConversationHeader, MessageList, MessageBody, MessageComposer,
                        ChannelFormDialog
    dashboard/          Dashboard panels: StatCard, MyTasksPanel, RecentTasksPanel, SprintPanel, ActivityFeed
    releases/           Releases: ReleaseList, ReleaseReadiness, ReleaseTaskList, DeploymentHistory, ReleaseNotes,
                        ReleaseFormDialog, DeploymentFormDialog, AddTasksDialog
  composables/
    useAsyncData.js     loading / success / error state for a request, ignores stale responses
    useDismissable.js   closes menus on outside click and Escape
    useMediaQuery.js    reactive media queries + the JS copy of the layout breakpoints
    useTaskList.js      a board's tasks + create / edit / move (optimistic, reverts on failure)
    useTaskFilters.js   filters read from and written to the URL query
    useTaskBoardActions.js  task details via ?task=, form state, status changes, feedback
    useProjectQa.js     a project's test cases, results and tasks + create / edit / record result
    useConversation.js  one channel's or ticket discussion's messages + sending + live messages
    useLiveEvents.js    run a handler for each live update while a component is mounted
    useProjectReleases.js  a project's releases, deployments, Git links, tasks and tests, live + actions
  constants/
    modules.js          The 11 modules: route, label, icon, roadmap phase. Drives sidebar and routes
    taskMeta.js         Labels and badge tones for task statuses, priorities and types
    qaMeta.js           Labels, tones and icons for test results; result filter options
    releaseMeta.js      Labels and tones for release statuses, environments, deployments, pull requests
  layouts/AppLayout.vue Sidebar + top bar + routed page, mobile drawer behavior, starts live updates
  router/index.js       Routes; unbuilt modules get an honest "planned" page
  services/             The only layer that talks to the API. Each file lists its endpoints
    http.js             fetch wrapper: same-origin /api, CSRF header, JSON or multipart, problem details
    liveService.js      the /api/live WebSocket: reconnects, notices dead connections, asks to resync
    *.test.js           unit tests (Vitest), next to the code they test
  stores/
    authStore.js        Who is signed in and what their role can do
    workspaceStore.js   Current user, users, projects (+ create/edit), selected project
    liveStore.js        This tab's live connection: status for the top bar, subscribe() for updates
    toastStore.js       Confirmation and error toasts
    notificationStore.js  Your notifications and unread count (bell menu + Team Chat)
  utils/
    dates.js            Date parsing/formatting with Intl (no date library)
    dashboardMetrics.js Pure functions: counts, pass rate, sprint progress, task lists
    taskFilters.js      Pure functions: filter tasks, group them into board columns
    taskValidation.js   Task form rules (mirrored by the backend's TaskValidator)
    projectValidation.js Project form rules, key suggestion, color palette
    qaMetrics.js        Pure functions: a test case's state, retest readiness, QA summary, filters, suites
    chatMessages.js     Conversation keys, @mention detection and suggestions, message pieces, day grouping
    channelValidation.js  Channel name rules and normalizing
    notifications.js    Where a notification leads (route), which conversation it is about
    testCaseValidation.js / testResultValidation.js  QA form rules, evidence file and link checks
    evidence.js         File sizes, link labels, which evidence URLs are safe to render
    releaseMetrics.js   Pure functions: version order, progress, readiness checklist, release notes
    releaseValidation.js  Release and deployment form rules (mirrored by the backend)
  views/                Route-level pages
```

## Data flow

```
workspaceStore (selected project)
      │
      ▼
services/dashboardService.fetchProjectDashboard(projectId)   → GET /api/projects/{id}/...
      │  raw entities: tasks, sprint, qaSummary, activity, members
      ▼
utils/dashboardMetrics.js  (pure functions, no Vue)
      │  counts, pass rate, sprint progress, filtered/sorted lists
      ▼
components/dashboard/*     (presentational: props in, markup out)
```

Changes always go through the REST API (`src/services/*`, all via `http.js`). The API decides keys
(WEB-153, TC-343), timestamps, activity entries, mentions, notifications, read markers and the QA bug
handoff, then announces what it saved over the live connection:

```
someone saves (REST) ──► API commits ──► /api/live pushes { type, projectId, data } to every open tab
                                                │
liveService.js (WebSocket, reconnects) ──► liveStore.subscribe / useLiveEvents(handler)
                                                │
          boards, QA, chat: merge `data` into what they show (an older version never replaces a newer one)
          dashboard, Projects page: refresh in the background (one request per burst of updates)
          after a reconnect: { type: 'resync' }, every page reloads its data quietly
```

The event types and who receives them are listed in [`backend/README.md`](../backend/README.md#live-updates).
Due dates use `YYYY-MM-DD` (what a Java `LocalDate` serializes to) and are parsed as **local** dates on
purpose: `new Date('2026-10-28')` is midnight UTC, which shows the previous day west of UTC.

## Dev-only preview switches

Add these to the URL while running `npm run dev` (ignored in production builds). They act on the real API's
responses in the browser, so nothing is changed on the server:

| URL                         | Shows                                              |
| --------------------------- | -------------------------------------------------- |
| `/?simulate=loading`        | Dashboard loading skeletons (request never resolves) |
| `/?simulate=error`          | Dashboard error state with a working "Try again"   |
| `?simulate=loading` / `?simulate=error` on `/projects`, `/projects/WEB`, `/my-tasks`, `/qa/WEB`, `/chat/WEB/general` | Same for those pages |
| `?simulate=save-error`      | Every create/edit/move/result/message fails: form errors, cards snapping back, unsent text kept |
| Select **Field Service App** | Empty states (a project with no tasks, sprint or test cases) |

QA demo data covers every state: `/qa/WEB` has a case ready for retest (TC-341), failures waiting for a fix
(TC-305, TC-331), a failure with no bug yet and evidence attached (TC-311), a blocked case, cases never run,
and a past retest that confirmed a fix (TC-340). On `/qa/PAY`, TC-88 is ready for retest (PAY-63 is In QA).

## Responsive layout

| Width        | Sidebar                            | Notes                                          |
| ------------ | ---------------------------------- | ---------------------------------------------- |
| `< 768px`    | Off-canvas drawer (hamburger)      | Esc / overlay / link click closes it; scroll locked while open |
| `768–1023px` | 72px icon rail, labels as tooltips |                                                |
| `>= 1024px`  | Full 248px sidebar                 |                                                |

Inside the page, the dashboard uses **container queries**, so it reacts to the space left
next to the sidebar rather than the window width. The Recent tasks table shows all five
columns on wide panels, switches to avatar-only assignees on medium panels, and on phones
turns each row into a stacked card (explicit ARIA table roles keep it readable by screen readers). Breakpoints used in JavaScript live in
`useMediaQuery.js`; keep them in sync with the CSS media queries.

## Conventions

- Components get data through props; only views and layout components talk to stores and services.
- Labels and tones for statuses and priorities come from `constants/taskMeta.js`, never hard-coded.
- Every async section handles loading, empty and error states.
- Interactive elements have hover, pressed (`:active`), keyboard focus (`:focus-visible`) and disabled styles.
- Controls for features that don't exist yet are disabled and labeled, or lead to a "planned" page.
- Icon-only buttons always have an `aria-label`; color is never the only signal (badges have text, priority has bars + label).
- `#0080D3` with white text is 4.2:1, just below WCAG AA for small text, so buttons and links use `--color-primary-600` (`#0070B8`, 5.2:1).

## Roadmap

| Phase | Scope                                                         | Status      |
| ----- | ------------------------------------------------------------- | ----------- |
| 1     | Foundation, app shell, design system, dashboard (mock data)   | Done        |
| 2     | Projects, tasks, Kanban, priorities, assignees, filters       | Done        |
| 3     | Issues and bug tracking: workflow, attachments, history       | Done        |
| 4     | QA center: test cases, results, failed-test handoff, retests  | Done        |
| 5     | Chat, channels, mentions, notifications                       | Done        |
| 6     | Spring Boot + MySQL backend, REST API                         | Done        |
| 7     | Authentication, roles and permissions, protected routes       | Done        |
| 8     | Connect frontend to backend, real-time updates                | Done        |
| 9     | Releases, Git integration, tests, deployment (activity history: dashboard feed only) | Done |
| 10    | Delivery tracking: task timeline, Delivery board by environment, blocker radar, Dev → QA handoff | In review |
| 11    | Project calls and meetings: call links, Start/Join call, scheduled meetings, reminders (video stays in Meet, Teams, Zoom or Jitsi) | In review |

Settings is in the navigation but not yet assigned to a phase. The sprint workflow (shown as a
dashboard panel) also has no phase yet; Phase 2 or 3 would be a natural fit.
