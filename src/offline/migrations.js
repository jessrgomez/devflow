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
  {
    version: 2,
    description: 'Sending changes (Step 8): sync states and progress, local-to-server ids, discarded changes',
    statements: [
      // pending_operations again, with what sending needs (SQLite can't change a CHECK in place).
      // Rows are copied in queue order (rowid), so the queue keeps its order. project_id: the
      // payload's, or the kept task's or bug's an update is about.
      //   status: pending (waiting) | syncing (being sent; back to pending if the app stopped) |
      //     failed_retryable (no answer, retried later) | conflict (changed on the server meanwhile) |
      //     blocked_authorization (the server refused it to this person) | blocked_dependency (a
      //     change it needs couldn't be sent) | failed_permanent (the server refused it otherwise).
      //     A change sent completely is deleted, in the transaction that keeps the server's answer.
      //   progress: the requests prepared so far ({ round, steps: [...], done, ... }): a retry sends
      //     exactly the same request (same Idempotency-Key and body); see offline/syncPlan.js.
      //   conflict: the server's copy when it said the record had changed (for the conflict screen).
      //   last_error: a message to show (never the payload); last_error_code: the server's code.
      `CREATE TABLE pending_operations_v2 (
        id              TEXT NOT NULL PRIMARY KEY,
        workspace       TEXT NOT NULL,
        user_id         TEXT NOT NULL,
        entity          TEXT NOT NULL,
        entity_id       TEXT NOT NULL,
        project_id      TEXT,
        operation       TEXT NOT NULL,
        payload         TEXT NOT NULL CHECK (json_valid(payload)),
        base_version    INTEGER,
        status          TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'syncing', 'failed_retryable',
                          'conflict', 'blocked_authorization', 'blocked_dependency', 'failed_permanent')),
        attempts        INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
        next_attempt_at TEXT,
        progress        TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(progress)),
        conflict        TEXT CHECK (conflict IS NULL OR json_valid(conflict)),
        last_error      TEXT,
        last_error_code TEXT,
        created_at      TEXT NOT NULL,
        updated_at      TEXT NOT NULL
      ) STRICT`,
      `INSERT INTO pending_operations_v2 (id, workspace, user_id, entity, entity_id, project_id, operation, payload,
        base_version, status, attempts, last_error, created_at, updated_at)
      SELECT p.id, p.workspace, p.user_id, p.entity, p.entity_id,
        COALESCE(json_extract(p.payload, '$.projectId'),
          (SELECT t.project_id FROM tasks t WHERE t.workspace = p.workspace AND t.user_id = p.user_id AND t.id = p.entity_id),
          (SELECT b.project_id FROM bugs b WHERE b.workspace = p.workspace AND b.user_id = p.user_id AND b.id = p.entity_id)),
        p.operation, p.payload, p.base_version,
        CASE p.status WHEN 'failed' THEN 'failed_retryable' ELSE 'pending' END,
        p.attempts, p.last_error, p.created_at, p.updated_at
      FROM pending_operations p ORDER BY p.rowid`,
      'DROP TABLE pending_operations',
      'ALTER TABLE pending_operations_v2 RENAME TO pending_operations',
      'CREATE INDEX idx_pending_operations_queue ON pending_operations (workspace, user_id, status)',
      'CREATE INDEX idx_pending_operations_entity ON pending_operations (workspace, user_id, entity, entity_id)',

      // A record created offline, once the server has it: its local id (local-…) and the server's
      // id and key, so references to the draft (a bug's related task, a result's bug, a link to
      // DRAFT-…) find the record the server made.
      `CREATE TABLE id_map (
        workspace  TEXT NOT NULL,
        user_id    TEXT NOT NULL,
        local_id   TEXT NOT NULL,
        entity     TEXT NOT NULL,
        server_id  TEXT NOT NULL,
        server_key TEXT,
        mapped_at  TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, local_id)
      ) STRICT`,

      // Changes the person chose to discard (keep the server's version), kept 30 days so a
      // mistake can be recovered; only this person's, removed with the rest of their data.
      `CREATE TABLE discarded_operations (
        id           TEXT NOT NULL PRIMARY KEY,
        workspace    TEXT NOT NULL,
        user_id      TEXT NOT NULL,
        entity       TEXT NOT NULL,
        entity_id    TEXT NOT NULL,
        project_id   TEXT,
        operation    TEXT NOT NULL,
        payload      TEXT NOT NULL CHECK (json_valid(payload)),
        reason       TEXT NOT NULL,
        created_at   TEXT NOT NULL,
        discarded_at TEXT NOT NULL
      ) STRICT`,
      'CREATE INDEX idx_discarded_operations_user ON discarded_operations (workspace, user_id, discarded_at)',
    ],
  },
  {
    version: 3,
    description: 'Meetings read-only offline (Step 1A): what the Meetings pages loaded, to show it offline',
    statements: [
      // One row per API answer the Meetings pages read (a project's meetings, its Decision Log, a
      // meeting's minutes of a date...), as the server sent it for this person: read-only, never
      // changed offline. resource: the kind of answer; scope_key: what it was for (a project ID, a
      // meeting ID, "<meeting ID>|<date>"). project_id: the project it belongs to, so a project the
      // person no longer sees (or whose Meetings they no longer see) takes its rows with it.
      `CREATE TABLE meeting_snapshots (
        workspace  TEXT NOT NULL,
        user_id    TEXT NOT NULL,
        resource   TEXT NOT NULL,
        scope_key  TEXT NOT NULL,
        project_id TEXT NOT NULL,
        payload    TEXT NOT NULL CHECK (json_valid(payload)),
        cached_at  TEXT NOT NULL,
        PRIMARY KEY (workspace, user_id, resource, scope_key)
      ) STRICT`,
      'CREATE INDEX idx_meeting_snapshots_project ON meeting_snapshots (workspace, user_id, project_id, cached_at)',
    ],
  },
]
