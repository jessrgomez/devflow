# DevFlow

One workspace for development and QA teams: tasks, issues, QA, team chat and releases in one place.

> **Status: Phases 1, 2 and 4 done (dashboard, projects, tasks, Kanban, QA Center).** Phase 3
> (Issues & Bugs) hasn't started. There is no backend yet. Data comes from an in-memory mock
> database in `src/mocks/`: you can create and edit projects, tasks and test cases and record test
> results, but **changes (including attached evidence files) reset when you reload the page**. The
> sidebar footer and the dashboard's "Demo data" badge say so in the UI too.

## Tech stack

| Layer         | Choice                                  | Why                                                      |
| ------------- | --------------------------------------- | -------------------------------------------------------- |
| UI framework  | Vue 3 (Composition API, `<script setup>`) | Project standard                                       |
| Routing       | Vue Router 5                            | Official router; same `createRouter` API as v4           |
| Shared state  | Pinia (one store)                       | Selected project and current user are used app-wide      |
| Build tool    | Vite 8 + `@vitejs/plugin-vue`           | Official Vue tooling, fast dev server                    |
| Styling       | Plain CSS with design tokens            | No UI framework or CSS library needed                    |
| Icons         | Inline SVG (`AppIcon.vue`)              | Paths adapted from Lucide (ISC), no icon package         |

Runtime dependencies: `vue`, `vue-router`, `pinia`. Dev dependencies: `vite`, `@vitejs/plugin-vue`.

## Getting started

Requires Node.js `^20.19` or `>=22.12`.

```bash
npm install
npm run dev       # http://localhost:5173
npm run build     # production build into dist/
npm run preview   # serve the production build locally
```

There are no lint or test scripts yet; `npm run build` is the compile check. ESLint and
Vitest are planned for Phase 9 (or earlier if you want them sooner).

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
QA roles and permissions (Phase 7), storing evidence files (they live in browser memory until Phase 6).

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
                        TaskFilters, TaskDetailsDrawer, TaskFormDialog, TaskKeyLink
    projects/           ProjectCard, ProjectFormDialog
    qa/                 QA Center: TestCaseTable, TestCaseFilters, TestCaseDetailsDrawer, TestResultHistory,
                        EvidenceList, TestResultBadge, BugHandoffNote, TestCaseFormDialog, TestResultFormDialog
    dashboard/          Dashboard panels: StatCard, MyTasksPanel, RecentTasksPanel, SprintPanel, ActivityFeed
  composables/
    useAsyncData.js     loading / success / error state for a request, ignores stale responses
    useDismissable.js   closes menus on outside click and Escape
    useMediaQuery.js    reactive media queries + the JS copy of the layout breakpoints
    useTaskList.js      a board's tasks + create / edit / move (optimistic, reverts on failure)
    useTaskFilters.js   filters read from and written to the URL query
    useTaskBoardActions.js  task details via ?task=, form state, status changes, feedback
    useProjectQa.js     a project's test cases, results and tasks + create / edit / record result
  constants/
    modules.js          The 8 modules: route, label, icon, roadmap phase. Drives sidebar and routes
    taskMeta.js         Labels and badge tones for task statuses, priorities and types
    qaMeta.js           Labels, tones and icons for test results; result filter options
  layouts/AppLayout.vue Sidebar + top bar + routed page, mobile drawer behavior
  mocks/                MOCK DATA ONLY. Seed files + mockDatabase.js (in-memory, resets on reload).
                        Never imported by components
  router/index.js       Routes; unbuilt modules get an honest "planned" page
  services/             The only layer that reads mocks. Becomes REST calls later
  stores/
    workspaceStore.js   Current user, users, projects (+ create/edit), selected project
    toastStore.js       Confirmation and error toasts
  utils/
    dates.js            Date parsing/formatting with Intl (no date library)
    dashboardMetrics.js Pure functions: counts, pass rate, sprint progress, task lists
    taskFilters.js      Pure functions: filter tasks, group them into board columns
    taskValidation.js   Task form rules (mirrored by the backend later)
    projectValidation.js Project form rules, key suggestion, color palette
    qaMetrics.js        Pure functions: a test case's state, retest readiness, QA summary, filters, suites
    testCaseValidation.js / testResultValidation.js  QA form rules, evidence file and link checks
    evidence.js         File sizes, link labels, which evidence URLs are safe to render
  views/                Route-level pages
```

## Data flow

```
workspaceStore (selected project)
      │
      ▼
services/dashboardService.fetchProjectDashboard(projectId)   ← mock data today, REST later
      │  raw entities: tasks, sprint, qaSummary, activity, members
      ▼
utils/dashboardMetrics.js  (pure functions, no Vue)
      │  counts, pass rate, sprint progress, filtered/sorted lists
      ▼
components/dashboard/*     (presentational: props in, markup out)
```

### Replacing mock data with the API (Phase 8)

Only the files in `src/services/` change. Each one documents the endpoint it maps to, for example:

```js
// src/services/dashboardService.js (today)
export function fetchProjectDashboard(projectId) {
  return mockResponse(() => buildProjectDashboard(projectId), { scenarioAware: true })
}
```

Keep the function names and return shapes, swap the body for HTTP calls, then delete `src/mocks/`.
`mockDatabase.js` also does the jobs the backend will own: generating IDs and task keys
(WEB-153) and test case keys (TC-343), timestamps, activity entries, rejecting duplicate project keys,
and the QA handoff (creating, reopening or closing the bug in the same step as saving a result, and
writing the bug description). Evidence files are kept as `blob:` URLs in browser memory; with the API,
`recordTestResult` becomes a multipart POST and the backend returns a download URL in the same `url` field.
Mock dates are generated relative to "now" so the demo never looks stale. Due dates use
`YYYY-MM-DD` (what a Java `LocalDate` serializes to) and are parsed as **local** dates on purpose:
`new Date('2026-10-28')` is midnight UTC, which shows the previous day west of UTC.

## Dev-only preview switches

Add these to the URL while running `npm run dev` (ignored in production builds):

| URL                         | Shows                                              |
| --------------------------- | -------------------------------------------------- |
| `/?mock=loading`            | Dashboard loading skeletons (request never resolves) |
| `/?mock=error`              | Dashboard error state with a working "Try again"   |
| `?mock=loading` / `?mock=error` on `/projects`, `/projects/WEB`, `/my-tasks`, `/qa/WEB` | Same for those pages |
| `?mock=save-error`          | Every create/edit/move/result fails: form errors, cards snapping back |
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
| 5     | Chat, channels, mentions, notifications                       | Not started |
| 6     | Spring Boot + MySQL backend, REST API                         | Not started |
| 7     | Authentication, roles and permissions, protected routes       | Not started |
| 8     | Connect frontend to backend, real-time updates                | Not started |
| 9     | Releases, Git integrations, activity history, tests, deploy   | Not started |

Settings is in the navigation but not yet assigned to a phase. The sprint workflow (shown as a
dashboard panel) also has no phase yet; Phase 2 or 3 would be a natural fit.
