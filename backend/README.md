# DevFlow backend

Spring Boot REST API with MySQL persistence for DevFlow (Phase 6). It serves everything the frontend's
mock database does today: users, projects, tasks, sprints, the QA Center (test cases, results, evidence
files, bug handoff), Team Chat (channels, ticket discussions, mentions, read state), notifications and
the activity feed. The frontend still uses its mock data; it switches to this API in Phase 8.

| Part        | Choice                                   |
| ----------- | ---------------------------------------- |
| Runtime     | Java 21 (LTS)                            |
| Framework   | Spring Boot 4.1 (Spring MVC, Spring Data JPA / Hibernate 7, Jackson 3) |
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

2. Start the API from this folder:

   ```bash
   ./mvnw spring-boot:run        # Windows: mvnw.cmd spring-boot:run
   ```

   It listens on http://localhost:8080. On the first start Flyway creates the tables and loads the demo
   data. Try http://localhost:8080/api/me or http://localhost:8080/api/projects.

3. Build a runnable jar instead: `./mvnw package`, then `java -jar target/devflow-backend-0.1.0.jar`.

### Settings

Set these environment variables to change the defaults:

| Variable                  | Default                 | What it is                                        |
| ------------------------- | ----------------------- | ------------------------------------------------- |
| `DEVFLOW_DB_HOST`         | `localhost`             | MySQL host                                        |
| `DEVFLOW_DB_PORT`         | `3306`                  | MySQL port                                        |
| `DEVFLOW_DB_NAME`         | `devflow`               | Database                                          |
| `DEVFLOW_DB_USER`         | `devflow`               | Database user                                     |
| `DEVFLOW_DB_PASSWORD`     | `devflow`               | Database password (set your own anywhere but your computer) |
| `DEVFLOW_PORT`            | `8080`                  | HTTP port                                         |
| `DEVFLOW_ADDRESS`         | `127.0.0.1`             | Address to listen on (this computer only, see below) |
| `DEVFLOW_CURRENT_USER_ID` | `u-1`                   | Who "you" are until sign-in exists                |
| `DEVFLOW_CORS_ORIGINS`    | `http://localhost:5173` | Browser origins allowed to call the API (comma-separated) |
| `DEVFLOW_TEST_DB_NAME`    | `devflow_test`          | Database the integration tests use (and wipe)     |

**There is no sign-in yet (Phase 7).** Every request acts as `DEVFLOW_CURRENT_USER_ID` (Alex Rivera in the
demo data), so the API only listens on 127.0.0.1. Don't expose it to a network before Phase 7.

### Demo data and an empty database

The `demo` profile is on by default and loads the same people, projects, tasks, test runs, chat and
notifications as the frontend's mock data. Its times are relative to when the migration runs, so a new
database looks current. For an empty database, start with another profile:
`./mvnw spring-boot:run -Dspring-boot.run.profiles=prod` (or `--spring.profiles.active=prod` for the jar).
Choose before the first start: Flyway won't add the demo data to a database that already has newer migrations.

To start over with fresh demo data, drop and recreate the database, then start the API.

## Tests

```bash
./mvnw test      # unit tests, no database needed
./mvnw verify    # unit tests + integration tests against MySQL
```

The integration tests (`*IT.java`) run the whole API against the `devflow_test` database: create it and grant
the `devflow` user access, like `devflow` above. **Each test deletes and recreates every table in it**, and the
tests refuse to run on a database whose name doesn't end in `_test`.

## API

All paths start with `/api`. Request and response bodies are JSON (one upload endpoint is multipart).
The shapes are the ones the frontend services return today. Each `src/services/*.js` file names the
endpoints it maps to.

| Method | Path | Returns / does | Frontend service |
| ------ | ---- | -------------- | ---------------- |
| GET    | `/me` | The signed-in user | `workspaceService.fetchCurrentUser` |
| GET    | `/users` | Everyone in the workspace, by name | `workspaceService.fetchUsers` |
| GET    | `/projects` | All projects, by name | `workspaceService.fetchProjects` |
| POST   | `/projects` | Creates a project (`{ name, key, description, color, memberIds }`), id `p-<key>` | `projectService.createProject` |
| PATCH  | `/projects/{projectId}` | Changes name, description, color or memberIds (the key can't change) | `projectService.updateProject` |
| GET    | `/projects/stats` | Task counts per project | `projectService.fetchProjectStats` |
| GET    | `/projects/{projectId}/members` | The project's members, in order | dashboard |
| GET    | `/projects/{projectId}/tasks` | The project's tasks | `taskService.fetchProjectTasks`, dashboard |
| GET    | `/tasks?assigneeId={userId}` | Tasks assigned to someone, in every project | `taskService.fetchAssignedTasks` |
| POST   | `/projects/{projectId}/tasks` | Creates a task with the next key (WEB-153) | `taskService.createTask` |
| PATCH  | `/tasks/{taskId}` | Changes any task form field | `taskService.updateTask` |
| GET    | `/projects/{projectId}/sprints/current` | The sprint running today, or **204** if none | dashboard |
| GET    | `/projects/{projectId}/activity?limit=20` | Activity feed, newest first (limit 1–100) | dashboard |
| GET    | `/projects/{projectId}/qa/summary` | Counts by each case's newest result, or **204** if nothing has run | dashboard |
| GET    | `/projects/{projectId}/test-cases` | Test cases with their steps | `qaService.fetchProjectQa` |
| GET    | `/projects/{projectId}/test-results` | Results with evidence, oldest first | `qaService.fetchProjectQa` |
| POST   | `/projects/{projectId}/test-cases` | Creates a test case with the next key (TC-343) | `qaService.createTestCase` |
| PATCH  | `/test-cases/{testCaseId}` | Changes any test case form field | `qaService.updateTestCase` |
| POST   | `/test-cases/{testCaseId}/results` | Records a result and does the bug handoff; returns `{ result, bugTask }` | `qaService.recordTestResult` |
| GET    | `/evidence/{evidenceId}/content` | Downloads an evidence file | evidence links |
| GET    | `/projects/{projectId}/channels` | Channels with your `messageCount`, `lastMessageAt`, `unreadCount`, `unreadMentionCount` | `chatService.fetchProjectChat` |
| POST   | `/projects/{projectId}/channels` | Creates a channel (`{ name, description }`) | `chatService.createChannel` |
| GET    | `/projects/{projectId}/discussions` | Tasks that have messages, with the same counts, most recent first | `chatService.fetchProjectChat` |
| GET    | `/channels/{channelId}/messages`, `/tasks/{taskId}/messages` | `{ messages, lastReadAt }` | `chatService.fetchConversation` |
| POST   | `/channels/{channelId}/messages`, `/tasks/{taskId}/messages` | Posts `{ body }`; returns `{ message, notifiedUserIds }` | `chatService.postMessage` |
| PUT    | `/channels/{channelId}/read`, `/tasks/{taskId}/read` | Marks the conversation (and your notifications about it) read; returns `{ lastReadAt }` | `chatService.markConversationRead` |
| GET    | `/notifications` | Your notifications, newest first, each with its `actor` | `notificationService.fetchNotifications` |
| PATCH  | `/notifications` | `{ ids, read: true }`; returns `{ ids }` that changed | `notificationService.markNotificationsRead` |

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

  Other statuses: 404 (no such project, task, ...), 403 (posting in a project you're not a member of),
  409 (two saves collided at the same moment), 413 (upload too large).
- **Recording a result** is `multipart/form-data` with a `result` part (JSON, `Content-Type: application/json`)
  holding `{ status, notes, links: [{ url, name }], handoff, closeBug }`, and one `files` part per evidence
  file. Without files it can also be sent as plain JSON. The file type comes from the extension (not what the
  browser says). Images, videos, PDFs and text logs up to 10 MB are accepted, with up to 6 items per result.
- **Evidence downloads** are sent with `X-Content-Type-Options: nosniff` and a sandboxing
  `Content-Security-Policy`, so an uploaded file can never run as a page of the site.

### Notes for Phase 8 (connecting the frontend)

- The current sprint and QA summary answer **204 No Content** when there is none: map that to `null`.
- A file's evidence `url` is an absolute download URL on the address the request came to. Behind a proxy it
  uses the proxy's address when the proxy sends `X-Forwarded-*` headers (for the Vite dev proxy: `xfwd: true`).
- New tasks are validated with the due date "not before yesterday (UTC)", because the server doesn't know the
  user's time zone. The form already enforces "not before today" in the user's own time.
- Server-side @mention detection follows the chat UI's highlighting: the longest name wins ("@Alex Rivera" doesn't
  also mention a user called "Alex"), and an `@` right after a letter or digit (`mail@Hana Kim`) is not a mention.
  The frontend's mock (`findMentionedUsers`) doesn't do either yet.
- A case's results never share an `executedAt`. A new result is always at least 1 ms after the previous one,
  so "the newest result" is never ambiguous.

## Code layout

```
src/main/java/com/devflow/
  DevflowApplication.java
  common/        Settings, the signed-in user (CurrentUser), time, IDs, error handling, PATCH bodies, text helpers
  user/          Users, /me
  project/       Projects, members, task counts, project form rules
  task/          Tasks: numbering, form rules, activity entries, assignment notifications
  sprint/        The current sprint
  activity/      The activity feed
  qa/            Test cases, results, evidence files, the bug handoff and its description, QA summary
  chat/          Channels, messages, read markers, mentions, channel rules
  notification/  Notifications and their read state
src/main/resources/
  application.yml           Settings (see the table above)
  application-demo.yml      Adds the demo data migration
  db/migration/V1__create_schema.sql   Tables, keys and indexes
  db/demo/V1_1__demo_data.sql          Demo data (from the frontend's src/mocks)
```

Each feature has an entity per table, a Spring Data repository, a service holding the rules (transactions,
validation, activity and notifications) and a controller that only maps HTTP to the service. The form rules
(`*Validator.java`, `EvidenceRules.java`, `ChannelValidator.java`) copy the frontend's `src/utils/*Validation.js`
with the same limits and messages. Keep the two in step when a rule changes.

Schema changes go in a new migration (`V2__....sql`); never edit one that has already run. Hibernate only
checks that the entities match the tables (`ddl-auto: validate`) and never changes the schema itself.

Not in Phase 6: sign-in, roles and permissions (Phase 7), connecting the frontend and real-time updates
(Phase 8), deleting anything, sprint planning, Issues & Bugs (Phase 3).
