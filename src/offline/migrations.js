/*
 * The Android app's local database schema (SQLite, see database.js), one entry per version.
 *
 * Adding a migration: append { version: <last + 1>, statements: [...] }. Never edit or remove one
 * that has shipped: phones that already ran it keep its result, and only the new versions run.
 * A migration runs in one transaction, together with the schema version update, so it either
 * applies completely or not at all. Use plain SQL with no parameters (DDL); data goes through the
 * repository (localRepository.js), always with bound parameters.
 *
 * Conventions:
 *   - Every row belongs to one workspace (the DevFlow server's address, e.g. https://devflow.acme.com)
 *     and one user (their server ID): part of every primary key, and every read and write is scoped
 *     to both.
 *   - IDs are the server's (t-…, p-…). Keys like WEB-142 are kept for display and lookups.
 *   - payload is the server's JSON for the record, as the API returned it. The other columns copy
 *     only what queries filter or sort on.
 *   - Times are text in UTC with milliseconds, as the API sends them (2026-11-09T07:12:00.000Z);
 *     dates are YYYY-MM-DD. cached_at is when the row was last written on the phone.
 *   - STRICT tables: SQLite refuses a value of the wrong type.
 */
export const MIGRATIONS = [
  {
    version: 1,
    description: 'Cached projects, tasks, bugs, test cases and results; sync state; pending operations',
    statements: [
      `CREATE TABLE projects (
        workspace   TEXT NOT NULL,
        user_id     TEXT NOT NULL,
        id          TEXT NOT NULL,
        project_key TEXT NOT NULL,
        payload     TEXT NOT NULL CHECK (json_valid(payload)),
        cached_at   TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, id)
      ) STRICT`,

      // The board's tasks, bugs included (type 'bug'), as GET /api/projects/{id}/tasks returns them.
      `CREATE TABLE tasks (
        workspace         TEXT NOT NULL,
        user_id           TEXT NOT NULL,
        id                TEXT NOT NULL,
        project_id        TEXT NOT NULL,
        task_key          TEXT NOT NULL,
        type              TEXT NOT NULL,
        status            TEXT NOT NULL,
        assignee_id       TEXT,
        version           INTEGER,
        server_updated_at TEXT,
        payload           TEXT NOT NULL CHECK (json_valid(payload)),
        cached_at         TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, id)
      ) STRICT`,
      'CREATE INDEX idx_tasks_project ON tasks (workspace, user_id, project_id)',
      'CREATE INDEX idx_tasks_assignee ON tasks (workspace, user_id, assignee_id)',

      // Issues & Bugs: the bug workflow's view of a bug (status, severity), as GET /api/bugs returns it.
      `CREATE TABLE bugs (
        workspace         TEXT NOT NULL,
        user_id           TEXT NOT NULL,
        id                TEXT NOT NULL,
        project_id        TEXT NOT NULL,
        bug_key           TEXT NOT NULL,
        status            TEXT NOT NULL,
        severity          TEXT,
        assignee_id       TEXT,
        server_updated_at TEXT,
        payload           TEXT NOT NULL CHECK (json_valid(payload)),
        cached_at         TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, id)
      ) STRICT`,
      'CREATE INDEX idx_bugs_project ON bugs (workspace, user_id, project_id)',

      // QA Center: test cases (with their steps in payload) and their results.
      `CREATE TABLE test_cases (
        workspace         TEXT NOT NULL,
        user_id           TEXT NOT NULL,
        id                TEXT NOT NULL,
        project_id        TEXT NOT NULL,
        case_key          TEXT NOT NULL,
        server_updated_at TEXT,
        payload           TEXT NOT NULL CHECK (json_valid(payload)),
        cached_at         TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, id)
      ) STRICT`,
      'CREATE INDEX idx_test_cases_project ON test_cases (workspace, user_id, project_id)',

      `CREATE TABLE test_results (
        workspace    TEXT NOT NULL,
        user_id      TEXT NOT NULL,
        id           TEXT NOT NULL,
        project_id   TEXT NOT NULL,
        test_case_id TEXT NOT NULL,
        status       TEXT NOT NULL,
        executed_at  TEXT,
        payload      TEXT NOT NULL CHECK (json_valid(payload)),
        cached_at    TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, id)
      ) STRICT`,
      'CREATE INDEX idx_test_results_project ON test_results (workspace, user_id, project_id)',
      'CREATE INDEX idx_test_results_case ON test_results (workspace, user_id, test_case_id, executed_at)',

      // When each kind of data was last brought up to date (scope_key: a project ID, or '' for all).
      `CREATE TABLE sync_state (
        workspace TEXT NOT NULL,
        user_id   TEXT NOT NULL,
        entity    TEXT NOT NULL,
        scope_key TEXT NOT NULL DEFAULT '',
        cursor    TEXT,
        synced_at TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, entity, scope_key)
      ) STRICT`,

      // Changes made offline, waiting to be sent (later steps; nothing writes here yet).
      // id is a client UUID, also sent as the Idempotency-Key; base_version is the server version
      // the change was made from (If-Match).
      `CREATE TABLE pending_operations (
        id           TEXT NOT NULL PRIMARY KEY,
        workspace    TEXT NOT NULL,
        user_id      TEXT NOT NULL,
        entity       TEXT NOT NULL,
        entity_id    TEXT NOT NULL,
        operation    TEXT NOT NULL,
        payload      TEXT NOT NULL CHECK (json_valid(payload)),
        base_version INTEGER,
        status       TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'sending', 'failed')),
        attempts     INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
        last_error   TEXT,
        created_at   TEXT NOT NULL,
        updated_at   TEXT NOT NULL
      ) STRICT`,
      'CREATE INDEX idx_pending_operations_queue ON pending_operations (workspace, user_id, status, created_at)',
    ],
  },
]
