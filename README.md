# DevFlow

One workspace for development and QA teams: tasks, issues, QA, team chat and releases in one place.

> **Status: Phases 1, 2 and 4 to 9 done (dashboard, projects, tasks, Kanban, QA Center, Team Chat,
> Spring Boot + MySQL backend, sign-in and roles, live updates, releases and deployment).** Phase 3 (Issues &
> Bugs) hasn't started. **Everything runs on the real API** in [`backend/`](backend/) and is saved in MySQL, so
> the backend must be running. Changes your teammates make appear live, without reloading.
> To put DevFlow on a server, see [DEPLOY.md](DEPLOY.md).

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
| Deployment    | One Docker image (app + API), Compose with MySQL | One origin: no CORS or WebSocket proxy rules ([DEPLOY.md](DEPLOY.md)) |
| CI            | GitHub Actions (`.github/workflows/ci.yml`) | Lint, unit tests, build, API tests on MySQL, image build |

Frontend runtime dependencies: `vue`, `vue-router`, `pinia`. Dev dependencies: `vite`, `@vitejs/plugin-vue`,
`vitest`, `eslint`, `@eslint/js`, `eslint-plugin-vue`, `globals`. The backend's dependencies are in `backend/pom.xml`.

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

Since Phase 7 you sign in, so **start the backend first** (MySQL, then `mvnw spring-boot:run` in `backend/`,
see [`backend/README.md`](backend/README.md)). The dev server passes every `/api` request to it
(`http://127.0.0.1:8080`, or set `DEVFLOW_API_URL`). The demo accounts (`firstname.lastname@devflow.example`)
all use the password `DevFlow-demo-2026`. To list them on the sign-in page while developing, create `.env.local`
with `VITE_SHOW_DEMO_ACCOUNTS=true` and restart `npm run dev` (they never show in a production build).

The backend has its own tests (`mvnw verify` in `backend/`). CI runs all of them, and builds the Docker image,
on every push to `main` and every pull request.

## What Phase 9 adds

**Releases, Git integration, tests and deployment.**

- **Releases page** (`/releases/WEB`, `?release=2.14.0` opens one). For each project:
  - **Releases:** a version, an optional name, target date and notes. The list shows upcoming releases first,
    with progress bars.
  - **Readiness checklist:** all tasks done, no open bugs, the test cases linked to its tasks passing, and the
    latest staging deployment succeeded. Each line says what is left ("still open: WEB-131, WEB-147").
  - **Tasks:** added from the page ("Add tasks"; a task in another planned release moves) or removed. A release
    that has shipped keeps its tasks.
  - **Deployments:** staging and production, recorded on the page or reported by CI. A successful production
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
  ([DEPLOY.md](DEPLOY.md#reporting-deployments-from-ci)).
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
  - **Guide:** [DEPLOY.md](DEPLOY.md) covers the reverse proxy, upgrades, backups and a production checklist.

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

The **backend** in [`backend/`](backend/): a Spring Boot 4.1 REST API (Java 21) that stores everything in
MySQL 8.4, with Flyway migrations. Setup, settings and the full API reference are in
[`backend/README.md`](backend/README.md). In short: create a `devflow` database, then run
`./mvnw spring-boot:run` in `backend/` (only a JDK 21 is needed; the Maven Wrapper downloads Maven).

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
- **Failed-test handoff**: recording a failure can create a bug task (steps, actual result and evidence
  links are copied into its description) or link an existing bug. Because Issues & Bugs (Phase 3) isn't
  built, bugs are tasks of type Bug on the project board.
- **Retesting**: a failed case is *Ready for retest* once its bug is In QA or Done. Running a failed case
  again is recorded as a retest: a pass can close the bug (move it to Done), a new failure can reopen it
  (back to To do).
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
[`backend/README.md`](backend/README.md#code-layout)).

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
    modules.js          The 8 modules: route, label, icon, roadmap phase. Drives sidebar and routes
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

The event types and who receives them are listed in [`backend/README.md`](backend/README.md#live-updates).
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
| 3     | Issues and bug tracking                                       | Not started |
| 4     | QA center: test cases, results, failed-test handoff, retests  | Done        |
| 5     | Chat, channels, mentions, notifications                       | Done        |
| 6     | Spring Boot + MySQL backend, REST API                         | Done        |
| 7     | Authentication, roles and permissions, protected routes       | Done        |
| 8     | Connect frontend to backend, real-time updates                | Done        |
| 9     | Releases, Git integration, tests, deployment (activity history: dashboard feed only) | Done |

Settings is in the navigation but not yet assigned to a phase. The sprint workflow (shown as a
dashboard panel) also has no phase yet; Phase 2 or 3 would be a natural fit.
