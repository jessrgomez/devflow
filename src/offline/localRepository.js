/*
 * Reading and writing the local database (database.js) for one signed-in user of one DevFlow
 * server. The only way the rest of the app will touch local data: no SQL outside this file.
 *
 *   const local = createLocalRepository(localDatabase, { workspace: apiBaseUrl() || location.origin, userId })
 *   await local.put('tasks', tasksFromTheApi)      // insert or replace, as the API returned them
 *   await local.list('tasks', { projectId })       // the API's objects again
 *
 * Every statement here is limited to this workspace and user, so the repository never returns or
 * changes another person's rows. That is a rule of this code, not a wall: the rows of everyone who
 * signed in on this phone share one encrypted file until it is cleaned up: forgetOtherUsers() when
 * someone signs in, clearAllLocalData() when they sign out, keepOnlyProjects() after each online
 * check (platform/offlineSession.js). Table and column names come from
 * the list below, never from the caller; values are always bound parameters.
 *
 * Payloads are kept as the API returned them, including fields worked out for the person at that
 * moment (a bug's availableActions, canEdit): they describe the past, never decide what is allowed.
 *
 * Used by My Tasks (platform/offlineTasks.js: the tasks assigned to the person), Issues & Bugs
 * (platform/offlineBugs.js: the bugs of the projects whose list was opened) and the QA Center
 * (platform/offlineQa.js: the test cases, results and tasks of the projects opened there), and the
 * changes made offline (pending_operations), waiting for Step 8 to send them. Nothing here talks
 * to the server.
 */
import { LocalDatabaseError } from './database.js'

/** What each cached kind of data keeps besides its payload: column -> value from the API object. */
const TABLES = {
  projects: {
    project: null, // a project is its own scope
    columns: { project_key: (p) => p.key },
  },
  tasks: {
    project: (t) => t.projectId,
    columns: {
      task_key: (t) => t.key,
      type: (t) => t.type,
      status: (t) => t.status,
      assignee_id: (t) => t.assigneeId ?? null,
      version: (t) => (Number.isInteger(t.version) ? t.version : null),
      server_updated_at: (t) => t.updatedAt ?? null,
    },
  },
  bugs: {
    project: (b) => b.projectId,
    columns: {
      bug_key: (b) => b.key,
      status: (b) => b.status,
      severity: (b) => b.severity ?? null,
      assignee_id: (b) => b.assigneeId ?? null,
      server_updated_at: (b) => b.updatedAt ?? null,
    },
  },
  test_cases: {
    project: (c) => c.projectId,
    columns: { case_key: (c) => c.key, server_updated_at: (c) => c.updatedAt ?? null },
  },
  test_results: {
    project: (r) => r.projectId,
    columns: { test_case_id: (r) => r.testCaseId, status: (r) => r.status, executed_at: (r) => r.executedAt ?? null },
  },
}

/** Every table holding this user's data (cleared together). */
const SCOPED_TABLES = [...Object.keys(TABLES), 'sync_state', 'pending_operations']

const SCOPE = 'workspace = ? AND user_id = ?'

/**
 * Not a record that a change waiting to be sent is about: the entity itself, or the test case a
 * result recorded offline belongs to (Step 7). Takes the scope's parameters twice.
 */
const UNSENT = ` AND id NOT IN (SELECT entity_id FROM pending_operations WHERE ${SCOPE})`
  + ` AND id NOT IN (SELECT json_extract(payload, '$.testCaseId') FROM pending_operations WHERE ${SCOPE}`
  + ` AND json_extract(payload, '$.testCaseId') IS NOT NULL)`

/** Columns list() can filter on, besides the project. */
const FILTERS = { assigneeId: 'assignee_id', bugKey: 'bug_key', testCaseId: 'test_case_id' }

const PENDING_COLUMNS = 'id, entity, entity_id AS entityId, operation, payload, base_version AS baseVersion, status,'
  + ' attempts, last_error AS lastError, created_at AS createdAt, updated_at AS updatedAt'
const pendingOf = (row) => ({ ...row, payload: JSON.parse(row.payload) })

/**
 * @param {ReturnType<import('./database.js').createLocalDatabase>} db
 * @param {{ workspace: string, userId: string }} scope  the server's address and the signed-in user
 * @param {{ now?: () => string }} [options]
 */
export function createLocalRepository(db, { workspace, userId } = {}, { now = () => new Date().toISOString() } = {}) {
  if (!isText(workspace) || !isText(userId)) {
    throw new LocalDatabaseError('invalid_scope', 'Local data needs a workspace and a signed-in user.')
  }
  const scope = [workspace, userId]

  function table(name) {
    const spec = Object.hasOwn(TABLES, name) ? TABLES[name] : null
    if (!spec) throw new LocalDatabaseError('unknown_table', `There is no local "${name}" data.`)
    return spec
  }

  function rowOf(spec, record, cachedAt) {
    if (!record || !isText(record.id)) {
      throw new LocalDatabaseError('invalid_record', 'A record to keep locally needs its server ID.')
    }
    const values = { id: record.id }
    if (spec.project) {
      const projectId = spec.project(record)
      if (!isText(projectId)) throw new LocalDatabaseError('invalid_record', `${record.id} has no project.`)
      values.project_id = projectId
    }
    for (const [column, read] of Object.entries(spec.columns)) values[column] = read(record) ?? null
    values.payload = JSON.stringify(record)
    values.cached_at = cachedAt
    return values
  }

  /**
   * Inserts rows or updates them in place (not delete + insert, as INSERT OR REPLACE does), so rows
   * that will refer to them keep their link.
   */
  async function upsert(tx, name, rows) {
    if (!rows.length) return
    const columns = ['workspace', 'user_id', ...Object.keys(rows[0])]
    const updates = columns.slice(3).map((column) => `${column} = excluded.${column}`).join(', ')
    const sql = `INSERT INTO ${name} (${columns.join(', ')}) VALUES (${columns.map(() => '?').join(', ')})`
      + ` ON CONFLICT (workspace, user_id, id) DO UPDATE SET ${updates}`
    for (const row of rows) await tx.run(sql, [...scope, ...Object.values(row)])
  }

  async function writeSyncState(tx, entity, { cursor = null, syncedAt = now() } = {}, scopeKey = '') {
    await tx.run(
      'INSERT INTO sync_state (workspace, user_id, entity, scope_key, cursor, synced_at) VALUES (?, ?, ?, ?, ?, ?)'
        + ' ON CONFLICT (workspace, user_id, entity, scope_key) DO UPDATE SET cursor = excluded.cursor, synced_at = excluded.synced_at',
      [...scope, entity, scopeKey, cursor, syncedAt],
    )
  }

  /** One entity's pending operation changed, in a transaction (see changePendingOperation). */
  async function changeOne(tx, { entity, entityId, decide }, newId) {
    if (!isText(entity) || !isText(entityId)) {
      throw new LocalDatabaseError('invalid_record', 'A pending change needs what it is about.')
    }
    const [row] = await tx.query(
      `SELECT ${PENDING_COLUMNS} FROM pending_operations WHERE ${SCOPE} AND entity = ? AND entity_id = ?`
        + ' ORDER BY rowid LIMIT 1',
      [...scope, entity, entityId],
    )
    const existing = row ? pendingOf(row) : null
    if (existing && (existing.status !== 'pending' || existing.attempts > 0)) {
      throw new LocalDatabaseError('operation_sending', 'This change has already been sent, or is being sent, to the server.')
    }
    const next = decide(existing)
    if (!next) {
      if (existing) await tx.run(`DELETE FROM pending_operations WHERE ${SCOPE} AND id = ?`, [...scope, existing.id])
      return null
    }
    if (!isText(next.operation) || next.payload === null || typeof next.payload !== 'object') {
      throw new LocalDatabaseError('invalid_record', 'A pending change needs an operation and its data.')
    }
    const time = now()
    const payload = JSON.stringify(next.payload)
    const baseVersion = Number.isInteger(next.baseVersion) ? next.baseVersion : null
    if (existing) {
      await tx.run(
        `UPDATE pending_operations SET operation = ?, payload = ?, base_version = ?, updated_at = ? WHERE ${SCOPE} AND id = ?`,
        [next.operation, payload, baseVersion, time, ...scope, existing.id],
      )
      return { ...existing, operation: next.operation, payload: next.payload, baseVersion, updatedAt: time }
    }
    const id = newId()
    await tx.run(
      'INSERT INTO pending_operations (id, workspace, user_id, entity, entity_id, operation, payload, base_version,'
        + ' created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
      [id, ...scope, entity, entityId, next.operation, payload, baseVersion, time, time],
    )
    return {
      id, entity, entityId, operation: next.operation, payload: next.payload, baseVersion,
      status: 'pending', attempts: 0, lastError: null, createdAt: time, updatedAt: time,
    }
  }

  return {
    workspace,
    userId,

    /** Inserts or replaces records (as the API returned them), all or none. Returns how many. */
    async put(name, records) {
      const spec = table(name)
      const cachedAt = now()
      const rows = records.map((record) => rowOf(spec, record, cachedAt))
      if (!rows.length) return 0
      await db.transaction((tx) => upsert(tx, name, rows))
      return rows.length
    },

    /**
     * My Tasks as the server just listed it (GET /api/tasks?assigneeId=: the whole list, not a
     * page), all or none: the tasks are kept; the ones no longer assigned to this user are
     * forgotten, unless a change of theirs is still waiting to be sent; and the time is noted
     * (sync state 'assigned_tasks'). Returns that time.
     */
    async replaceAssignedTasks(tasks) {
      const spec = table('tasks')
      const cachedAt = now()
      const rows = tasks.map((task) => rowOf(spec, task, cachedAt))
      await db.transaction(async (tx) => {
        await upsert(tx, 'tasks', rows)
        // Every task of this list was just written with cachedAt: an older row isn't in it any more.
        await tx.run(
          `DELETE FROM tasks WHERE ${SCOPE} AND assignee_id = ? AND cached_at <> ?`
            + ` AND id NOT IN (SELECT entity_id FROM pending_operations WHERE ${SCOPE} AND entity = 'task')`,
          [...scope, userId, cachedAt, ...scope],
        )
        await writeSyncState(tx, 'assigned_tasks', { syncedAt: cachedAt })
      })
      return cachedAt
    },

    /**
     * Records from the API merged into the ones kept, all or none: merge(existing, incoming) gives
     * the record to keep (existing is null for a new one). Issues & Bugs: the list sends summaries,
     * a bug's page the whole bug (offline/bugChanges.js cachedBug).
     *
     * `complete`: { projectIds, syncEntity, since }: the records are the whole list of those projects
     * (every page arrived), so the ones of those projects not among them are forgotten, unless a
     * change of theirs is still waiting to be sent; and each project's sync state `syncEntity` is
     * noted. `since` (ISO time, this phone's clock) is when the list was first asked for: a record
     * written on the phone after that (a bug reported while the list was read) is kept. Without
     * `complete` (a page, one record) nothing is forgotten. Returns when (ISO time).
     */
    async mergeRecords(name, records, merge, { complete = null } = {}) {
      return this.mergeRecordSets([{ name, records, merge }], { complete })
    },

    /**
     * Several kinds of records merged at once, all or none (mergeRecords for each): e.g. a
     * project's QA data, its test cases, results and tasks. With `complete`, each set is the whole
     * list of those projects, and one sync state `syncEntity` per project is noted.
     */
    async mergeRecordSets(sets, { complete = null } = {}) {
      const cachedAt = now()
      const projectIds = complete ? [...new Set(complete.projectIds.filter(isText))] : []
      for (const { name } of sets) {
        if (complete && (!table(name).project || !isText(complete.syncEntity))) {
          throw new LocalDatabaseError('invalid_filter', `Local "${name}" data can't be replaced per project.`)
        }
      }
      // Every record of the lists is written with cachedAt. A row last written before the lists
      // were asked for isn't in them any more (never later than cachedAt, if the clock went back).
      const before = isText(complete?.since) && complete.since < cachedAt ? complete.since : cachedAt
      await db.transaction(async (tx) => {
        for (const { name, records, merge } of sets) {
          const spec = table(name)
          const rows = []
          for (const record of records) {
            if (!record || !isText(record.id)) {
              throw new LocalDatabaseError('invalid_record', 'A record to keep locally needs its server ID.')
            }
            const [row] = await tx.query(`SELECT payload FROM ${name} WHERE ${SCOPE} AND id = ?`, [...scope, record.id])
            rows.push(rowOf(spec, merge(row ? JSON.parse(row.payload) : null, record), cachedAt))
          }
          await upsert(tx, name, rows)
          if (!projectIds.length) continue
          const list = projectIds.map(() => '?').join(', ')
          await tx.run(
            `DELETE FROM ${name} WHERE ${SCOPE} AND project_id IN (${list}) AND cached_at < ?${UNSENT}`,
            [...scope, ...projectIds, before, ...scope, ...scope],
          )
        }
        for (const projectId of projectIds) {
          await writeSyncState(tx, complete.syncEntity, { syncedAt: cachedAt }, projectId)
        }
      })
      return cachedAt
    },

    /**
     * Forgets the records of `name` (and its per-project sync state `syncEntity`) outside
     * `projectIds`, unless a change of theirs is still waiting to be sent: for a module the person
     * can no longer see in some projects (e.g. Issues & Bugs turned off for them there).
     */
    async keepOnlyProjectsOf(name, projectIds, syncEntity) {
      const spec = table(name)
      if (!spec.project || !isText(syncEntity)) {
        throw new LocalDatabaseError('invalid_filter', `Local "${name}" data can't be kept per project.`)
      }
      const keep = [...new Set(projectIds.filter(isText))]
      const outside = (column) => (keep.length ? ` AND ${column} NOT IN (${keep.map(() => '?').join(', ')})` : '')
      return db.transaction(async (tx) => {
        let removed = (await tx.run(
          `DELETE FROM ${name} WHERE ${SCOPE}${outside('project_id')}${UNSENT}`,
          [...scope, ...keep, ...scope, ...scope],
        )).changes
        removed += (await tx.run(
          `DELETE FROM sync_state WHERE ${SCOPE} AND entity = ? AND scope_key <> ''${outside('scope_key')}`,
          [...scope, syncEntity, ...keep],
        )).changes
        return removed
      })
    },

    /** One record as the API returned it, or null. */
    async get(name, id) {
      table(name)
      const [row] = await db.query(`SELECT payload FROM ${name} WHERE ${SCOPE} AND id = ?`, [...scope, id])
      return row ? JSON.parse(row.payload) : null
    },

    /** Records, optionally of one project or one assignee (tasks, bugs), oldest cached first. */
    async list(name, { projectId, ...filters } = {}) {
      const spec = table(name)
      if (projectId !== undefined && !spec.project) {
        throw new LocalDatabaseError('invalid_filter', `Local "${name}" data has no project to filter on.`)
      }
      const where = [SCOPE]
      const params = [...scope]
      if (projectId !== undefined) {
        where.push('project_id = ?')
        params.push(projectId)
      }
      for (const [filter, value] of Object.entries(filters)) {
        const column = Object.hasOwn(FILTERS, filter) ? FILTERS[filter] : null
        if (!column || !Object.hasOwn(spec.columns, column)) {
          throw new LocalDatabaseError('invalid_filter', `Local "${name}" data can't be filtered on "${filter}".`)
        }
        where.push(`${column} = ?`)
        params.push(value)
      }
      const rows = await db.query(`SELECT payload FROM ${name} WHERE ${where.join(' AND ')} ORDER BY cached_at, id`, params)
      return rows.map((row) => JSON.parse(row.payload))
    },

    /** Deletes one record; returns whether it was there. */
    async remove(name, id) {
      table(name)
      const { changes } = await db.run(`DELETE FROM ${name} WHERE ${SCOPE} AND id = ?`, [...scope, id])
      return changes > 0
    },

    /**
     * Forgets everything about projects this user no longer sees (removed from a project, or a
     * module turned off for them): project rows and every project-scoped record outside `projectIds`.
     */
    async keepOnlyProjects(projectIds) {
      const keep = [...new Set(projectIds.filter(isText))]
      const outside = (column) => (keep.length ? ` AND ${column} NOT IN (${keep.map(() => '?').join(', ')})` : '')
      // A record with a change still waiting to be sent stays (the server decides on it when it's sent).
      return db.transaction(async (tx) => {
        let removed = 0
        for (const [name, spec] of Object.entries(TABLES)) {
          const column = spec.project ? 'project_id' : 'id'
          removed += (await tx.run(`DELETE FROM ${name} WHERE ${SCOPE}${outside(column)}${UNSENT}`,
            [...scope, ...keep, ...scope, ...scope])).changes
        }
        // Per-project sync state of those projects too ('' is the overall one).
        removed += (await tx.run(`DELETE FROM sync_state WHERE ${SCOPE} AND scope_key <> ''${outside('scope_key')}`,
          [...scope, ...keep])).changes
        return removed
      })
    },

    /** Deletes all of this user's local data on this server (cache, sync state, pending changes). */
    async clear() {
      return db.transaction(async (tx) => {
        let removed = 0
        for (const name of SCOPED_TABLES) removed += (await tx.run(`DELETE FROM ${name} WHERE ${SCOPE}`, scope)).changes
        return removed
      })
    },

    /**
     * Deletes the local data of everyone else who used this phone (other users, other servers),
     * leaving this user's. For sign-in, once local data is used.
     */
    async forgetOtherUsers() {
      return db.transaction(async (tx) => {
        let removed = 0
        for (const name of SCOPED_TABLES) removed += (await tx.run(`DELETE FROM ${name} WHERE NOT (${SCOPE})`, scope)).changes
        return removed
      })
    },

    /** When `entity` (e.g. 'tasks') was last brought up to date, for one project or ('') overall. */
    async getSyncState(entity, scopeKey = '') {
      const [row] = await db.query(
        `SELECT cursor, synced_at AS syncedAt FROM sync_state WHERE ${SCOPE} AND entity = ? AND scope_key = ?`,
        [...scope, entity, scopeKey],
      )
      return row ?? null
    },

    async setSyncState(entity, state = {}, scopeKey = '') {
      await db.transaction((tx) => writeSyncState(tx, entity, state, scopeKey))
    },

    // ---------- Pending operations: changes made offline, waiting to be sent (Step 8) ----------

    /**
     * This user's pending operations (optionally of one kind of entity), in the order they were
     * first made: insertion order (rowid; a merge keeps the row), not the phone's clock.
     */
    async pendingOperations({ entity } = {}) {
      const rows = await db.query(
        `SELECT ${PENDING_COLUMNS} FROM pending_operations WHERE ${SCOPE}${entity ? ' AND entity = ?' : ''}`
          + ' ORDER BY rowid',
        entity ? [...scope, entity] : scope,
      )
      return rows.map(pendingOf)
    },

    /**
     * Changes the one pending operation of an entity, all or none. decide(existing) gets the current
     * operation (or null) and returns { operation, payload, baseVersion } to keep, or null to remove
     * it. A merged operation keeps its id and its place in the queue. Returns the operation as
     * kept, or null. An operation that sending has started on (Step 8: sending, failed, or tried
     * at least once) never changes: its id is the Idempotency-Key, and the server may have it.
     */
    async changePendingOperation(entity, entityId, decide, { newId = () => globalThis.crypto.randomUUID() } = {}) {
      return db.transaction((tx) => changeOne(tx, { entity, entityId, decide }, newId))
    },

    /**
     * Several entities' pending operations changed at once, all or none, in this order (each as
     * changePendingOperation): e.g. a bug report and the test result that links to it, so the bug
     * comes first in the queue. Returns the operations as kept.
     */
    async changePendingOperations(changes, { newId = () => globalThis.crypto.randomUUID() } = {}) {
      return db.transaction(async (tx) => {
        const kept = []
        for (const change of changes) kept.push(await changeOne(tx, change, newId))
        return kept
      })
    },
  }
}

/**
 * Deletes everyone's local data on this phone (cache, sync state, pending changes), all or none:
 * for signing out (Step 4 policy). The schema stays; returns how many rows went.
 */
export async function clearAllLocalData(db) {
  return db.transaction(async (tx) => {
    let removed = 0
    for (const name of SCOPED_TABLES) removed += (await tx.run(`DELETE FROM ${name}`)).changes
    return removed
  })
}

function isText(value) {
  return typeof value === 'string' && value.trim() !== ''
}
