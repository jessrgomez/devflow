<div align="center">

# DevFlow

**One workspace for software teams: tasks, bugs, QA, releases, team chat and meetings, in one place.**

A full-stack project management app built with **Vue 3** and **Spring Boot**, with real-time updates,
role-based access control and an **offline-first Android app**.

[![CI](https://github.com/jessrgomez/devflow/actions/workflows/ci.yml/badge.svg)](https://github.com/jessrgomez/devflow/actions/workflows/ci.yml)

[Try the demo](#try-it-in-a-minute) · [Screenshots](#screenshots) · [Engineering highlights](#engineering-highlights) · [Developer guide](docs/developer-guide.md)

![DevFlow dashboard](docs/screenshots/dashboard.png)

</div>

## Why DevFlow

Development teams usually spread their work across a task board, a bug tracker, a test spreadsheet, a chat
app and a calendar. DevFlow puts that whole loop in one place: a task is planned on the board, a tester's
failed test becomes a bug with the steps already filled in, the developer fixes it, QA verifies it, and the
release page shows when everything is ready to ship. The team talks about each item next to it, and every
change appears live for everyone.

## Features

| Area | What it does |
| --- | --- |
| **Dashboard** | Open work, unassigned work, open bugs, tests awaiting QA, team workload, the current sprint, today's meetings and a **blocker radar** (work that has stopped moving) |
| **Projects & Kanban** | Boards with drag and drop, filters, priorities, story points, due dates and a strict status workflow |
| **Issues & Bugs** | Open → Triaged → In progress → Ready for QA → QA testing → Verified → Closed; the server decides who may take each step (a developer can't verify their own fix) |
| **QA Center** | Test cases and suites, run history, pass rate; a failed test hands off to a new or existing bug, and a passing retest verifies the fix |
| **Releases** | Plan versions, link tasks and commits, record deployments, and a readiness check (tasks done, no open bugs, tests passing, deployed for testing on staging or UAT) |
| **Delivery** | "Where is it now?": a board by environment (development, staging, UAT, production), what QA can test now, what is waiting for a deployment, a timeline on every task and a **Dev → QA handoff** (what changed, how to test it, where) |
| **Team Chat** | Project groups, channels, private channels and a discussion per ticket, with @mentions, unread counts and notifications |
| **Meetings** | Scheduling with time zones and repeats, call links (Meet, Teams, Zoom, Jitsi), agendas, attachments, linked work items and **Minutes of Meeting** with revisions, action items and PDF / Word export; reminders for action items and standup blockers when they're due or overdue; **meeting history** (what happened to each meeting, and past meetings with their minutes, decisions and open action items); **meeting templates** to schedule recurring meetings in a few clicks |
| **Decision Log** | Every decision of a project in one place: what, why, when and who decided, linked to its meeting and work items. Published minutes add their decisions automatically; nothing is deleted, a decision is superseded or reversed |
| **Access control** | Workspace and project roles with module-level permissions, enforced on every API endpoint |
| **Android app** | The same app on Android (Capacitor), signed in with secure tokens; My Tasks, Issues & Bugs and the QA Center work **offline** and sync when the phone is back online; **Meetings** can be read offline (read-only: the upcoming meetings and the sections of the soonest ones, Past meetings, the Decision Log and templates, as last saved on the phone) |

## Screenshots

| | |
| --- | --- |
| ![Kanban board](docs/screenshots/board.png) **Kanban board**: tasks and bugs by status | ![Bug page](docs/screenshots/bug.png) **Bug page**: workflow bar, reproduction steps and QA verification |
| ![QA Center](docs/screenshots/qa-center.png) **QA Center**: test cases, results and bug handoff | ![Releases](docs/screenshots/releases.png) **Releases**: readiness checks before shipping |
| ![Team Chat](docs/screenshots/team-chat.png) **Team Chat**: channels, ticket discussions, call controls and bot posts | ![Minutes of Meeting](docs/screenshots/meeting-minutes.png) **Minutes of Meeting**: published, revisable, exportable |

<p align="center">
  <img src="docs/screenshots/mobile-board.png" alt="DevFlow on a phone" width="260"><br>
  <em>Responsive down to phone width; the same app runs as the Android app.</em>
</p>

## Tech stack

| Layer | Technology |
| --- | --- |
| Frontend | Vue 3 (Composition API, `<script setup>`), Vue Router, Pinia, Vite, plain CSS with design tokens |
| Backend | Java 21, Spring Boot 4 (Spring MVC, Spring Data JPA, Spring Security, WebSocket) |
| Database | MySQL 8.4 with Flyway versioned migrations |
| Mobile | Capacitor 8 (Android), encrypted SQLite for offline data, Android Keystore for tokens |
| Documents | Apache PDFBox (PDF export) and a small in-house Word (.docx) writer |
| Testing | Vitest (frontend), JUnit 5 + MockMvc against a real MySQL (backend) |
| Delivery | GitHub Actions CI, one Docker image (app + API) with Docker Compose |

## Architecture

```mermaid
flowchart LR
  subgraph Clients
    W[Browser<br/>Vue 3 SPA]
    A[Android app<br/>Capacitor + offline SQLite]
  end
  subgraph Server[Spring Boot API]
    R[REST controllers]
    S[Services<br/>permissions, workflows, validation]
    L[Live updates<br/>WebSocket]
  end
  DB[(MySQL 8.4<br/>Flyway)]

  W -- REST + session cookie, CSRF --> R
  A -- REST + bearer token --> R
  R --> S --> DB
  S -- after commit --> L
  L -- push changes --> W
  L -- push changes --> A
```

Every change goes through the REST API. The server assigns keys and timestamps, checks permissions and
workflow rules, writes the activity history and notifications, then pushes the saved change to every open
tab. Pages merge it in, and an older version never replaces a newer one.

## Engineering highlights

- **Server-side authorization everywhere.** Roles and module-level permissions per project, checked in the
  API, never only in the UI. An endpoint security test lists every API endpoint and fails when a new one is
  added without access rules. It checks 401s without a session, no access to other projects, viewers
  changing nothing, and that ids or roles sent by the client are never trusted.
- **Workflows the server enforces.** Bug and task status changes follow explicit state machines with rules
  about who may take each step (for example, the assignee can't verify their own fix), shared between the
  API and the UI.
- **Real-time collaboration.** A WebSocket channel announces each committed change. Clients merge updates by
  version and quietly resync after a reconnect.
- **Offline-first mobile.**
  - **On the phone:** offline changes go into a pending-operations queue in encrypted SQLite. Offline access
    is protected by the phone's screen lock and expires after 7 days.
  - **Meetings offline (read-only):** copies of the Meetings pages saved on this phone ahead of time for the
    projects whose Meetings you may see. Each says "Saved on this phone" with when it was saved. Nothing can be
    changed offline and nothing is sent back: these copies are never synced. Never shown once 7 days old, and
    removed when that access goes. File attachments are kept as metadata only.
  - **Sync:** each request carries an `Idempotency-Key`, so a retry after a crash never creates anything
    twice. `If-Match` optimistic concurrency detects conflicting edits, and local draft ids are mapped to
    server ids.
- **Secure by default.**
  - **Accounts:** BCrypt password hashing, session cookies with CSRF protection, login lockout after
    repeated failures.
  - **Mobile tokens:** short-lived access tokens and rotating refresh tokens with reuse detection.
  - **Files:** uploads checked by content, not by name (Office files are checked for macros), and
    downloads served with a sandboxed CSP.
  - **Meeting links:** only https links to known meeting providers.
- **No silent overwrites.** Edits carry the version they started from. Published meeting minutes are
  immutable revisions, and a revision never replaces the published version until it is published itself.
- **Tested end to end.** More than 500 frontend unit tests and more than 450 backend tests, including
  integration tests on a real MySQL, run in CI on every push and pull request, along with lint, the build
  and the Docker image.
- **Accessible and responsive.** Keyboard navigation and visible focus, ARIA where needed, WCAG AA contrast,
  and layouts built with container queries from phone to desktop.

## Try it in a minute

**Demo mode** runs the whole frontend with sample data in the browser. No backend or database is needed.

```bash
git clone https://github.com/jessrgomez/devflow.git
cd devflow
npm install
npm run dev:demo
```

Open the address Vite prints and click **Enter Demo** on the sign-in page. Changes stay in your browser
only.

**The full stack** (Node 22.12+, Java 21, MySQL 8.4): set up the database once as described in
[docs/environments/development-setup.md](docs/environments/development-setup.md), then:

```bash
npm run backend:dev   # Spring Boot API on http://127.0.0.1:8080
npm run dev           # web app on http://localhost:5173
```

Tests: `npm test` and `npm run lint` for the frontend; `./mvnw verify` in `backend/` for the API.

## Project structure

```
src/                 Vue app: views, components, stores (Pinia), services (REST), utils, offline sync
src/demo/            In-browser mock server and sample data for demo mode
backend/             Spring Boot API: controllers, services, security, Flyway migrations, tests
android/             Capacitor Android project
docs/                Developer guide, environments, release process, screenshots
.github/workflows/   CI: lint, unit tests, build, API tests on MySQL, Docker image
```

## Documentation

- [Developer guide](docs/developer-guide.md): every feature and design decision in detail, phase by phase
- [Backend README](backend/README.md): API endpoints, live events, code layout
- [Environments](docs/environments/environment-architecture.md): DEV, UAT and production setup
- [Deployment](DEPLOY.md): running DevFlow with Docker on a server
- [Android releases](docs/release/release-checklist.md): building, signing and releasing the app

## Author

Built by **Jessica Gomez**: [GitHub](https://github.com/jessrgomez) ·
[Portfolio](https://jessicargomez-portfolio.vercel.app/)
