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
 * changes made offline (pending_operations), which platform/offlineSync.js sends (Step 8): their
 * progress, the server's answers and the drafts' server ids (id_map) are written here, each
 * answer in one transaction with what it changes. Nothing here talks to the server.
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
const SCOPED_TABLES = [
  ...Object.keys(TABLES),
  'sync_state',
  'pending_operations',
  'id_map',
  'discarded_operations',
  'meeting_snapshots',
]

/**
 * Meetings offline (Step 1A): the kinds of snapshot kept, one per API answer the Meetings pages read
 * (offline/meetingSnapshots.js says what each is for). Any other name is refused, reading or writing.
 */
export const MEETING_SNAPSHOT_RESOURCES = Object.freeze([
  'meetings',
  'meeting',
  'past',
  'decisions',
  'templates',
  'work_items',
  'attachments',
  'minutes_overview',
  'minutes',
  'minutes_revision',
  'history',
  'standup',
  'bug_review',
  'sprint_review',
])
/**
 * The most snapshots kept per project; saving one more forgets the oldest (by when they were
 * kept), so a long-used phone doesn't keep every minutes it ever opened.
 */
export const MEETING_SNAPSHOTS_PER_PROJECT = 300
/** The largest snapshot accepted, in UTF-8 bytes of its JSON: a whole Decision Log of 500 fits. */
export const MEETING_SNAPSHOT_MAX_BYTES = 2_000_000

const utf8 = new TextEncoder()

/** The resource name, or a LocalDatabaseError when it isn't one of MEETING_SNAPSHOT_RESOURCES. */
function meetingResource(resource) {
  if (!MEETING_SNAPSHOT_RESOURCES.includes(resource)) {
    throw new LocalDatabaseError('unknown_resource', `There is no local "${String(resource)}" meeting data.`)
  }
  return resource
}

/** What sending a pending operation keeps about it (Step 8), column -> its name in JS. */
const SYNC_FIELDS = {
  status: 'status',
  attempts: 'attempts',
  next_attempt_at: 'nextAttemptAt',
  progress: 'progress',
  conflict: 'conflict',
  last_error: 'lastError',
  last_error_code: 'lastErrorCode',
}
const JSON_SYNC_COLUMNS = new Set(['progress', 'conflict'])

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

const PENDING_COLUMNS = 'id, entity, entity_id AS entityId, project_id AS projectId, operation, payload,'
  + ' base_version AS baseVersion, status, attempts, next_attempt_at AS nextAttemptAt, progress, conflict,'
  + ' last_error AS lastError, last_error_code AS lastErrorCode, created_at AS createdAt, updated_at AS updatedAt'
const pendingOf = (row) => ({
  ...row,
  payload: JSON.parse(row.payload),
  progress: JSON.parse(row.progress ?? '{}'),
  conflict: row.conflict ? JSON.parse(row.conflict) : null,
})

/** Whether sending has started on an operation (Step 8): it then never changes (see changePendingOperation). */
export const sendingStarted = (op) =>
  op.status !== 'pending' || op.attempts > 0 || (op.progress?.steps?.length ?? 0) > 0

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
    if (existing && sendingStarted(existing)) {
      throw new LocalDatabaseError(
        'operation_sending',
        'This record has a change that is being sent to the server, or that needs your attention under Sync. Finish that first.',
      )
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
    // The project: the payload's (a create, a test result), or the kept task's or bug's (an update).
    const projectId = isText(next.payload.projectId) ? next.payload.projectId : await keptProjectOf(tx, entityId)
    await tx.run(
      'INSERT INTO pending_operations (id, workspace, user_id, entity, entity_id, project_id, operation, payload,'
        + ' base_version, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
      [id, ...scope, entity, entityId, projectId, next.operation, payload, baseVersion, time, time],
    )
    return {
      id, entity, entityId, projectId, operation: next.operation, payload: next.payload, baseVersion,
      status: 'pending', attempts: 0, nextAttemptAt: null, progress: {}, conflict: null,
      lastError: null, lastErrorCode: null, createdAt: time, updatedAt: time,
    }
  }

  async function keptProjectOf(tx, id) {
    for (const name of ['tasks', 'bugs']) {
      const [row] = await tx.query(`SELECT project_id FROM ${name} WHERE ${SCOPE} AND id = ?`, [...scope, id])
      if (row) return row.project_id
    }
    return null
  }

  /** A record from the server kept as it is, unless the one kept is newer (a late answer). */
  async function keepRecord(tx, { name, record, merge = null }, cachedAt) {
    const spec = table(name)
    const [row] = await tx.query(`SELECT payload FROM ${name} WHERE ${SCOPE} AND id = ?`, [...scope, record.id])
    const existing = row ? JSON.parse(row.payload) : null
    const kept = merge ? merge(existing, record) : newer(existing, record)
    await upsert(tx, name, [rowOf(spec, kept, cachedAt)])
  }

  async function writeSync(tx, id, fields) {
    const sets = []
    const params = []
    for (const [column, key] of Object.entries(SYNC_FIELDS)) {
      if (!Object.hasOwn(fields, key)) continue
      sets.push(`${column} = ?`)
      const value = fields[key]
      params.push(JSON_SYNC_COLUMNS.has(column) ? (value === null ? (column === 'progress' ? '{}' : null) : JSON.stringify(value)) : value)
    }
    if (!sets.length) return 0
    return (await tx.run(`UPDATE pending_operations SET ${sets.join(', ')} WHERE ${SCOPE} AND id = ?`, [...params, ...scope, id])).changes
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
            + ` AND id NOT IN (SELECT entity_id FROM pending_operations WHERE ${SCOPE})`, // a task's or a bug's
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
        // And what their Meetings pages showed (Step 1A).
        removed += (await tx.run(`DELETE FROM meeting_snapshots WHERE ${SCOPE}${outside('project_id')}`,
          [...scope, ...keep])).changes
        return removed
      })
    },

    // ---------- Meetings, read-only (Step 1A) ----------

    /**
     * Keeps one answer of the Meetings pages (`resource` for `scopeKey`, of `projectId`), replacing
     * the one kept before; then forgets the project's oldest beyond MEETING_SNAPSHOTS_PER_PROJECT.
     * Resolves to when it was kept. Only called with what the server just sent (a failed request
     * keeps nothing, so what was kept before stays).
     */
    async putMeetingSnapshot(resource, scopeKey, projectId, payload) {
      // Everything is checked before anything is written: a refused snapshot leaves the one kept before.
      meetingResource(resource)
      if (!isText(scopeKey) || !isText(projectId)) {
        throw new LocalDatabaseError('invalid_record', 'A meeting snapshot needs what it is for and its project.')
      }
      const json = payload === undefined ? undefined : JSON.stringify(payload)
      if (json === undefined) throw new LocalDatabaseError('invalid_record', 'A meeting snapshot needs the answer to keep.')
      if (utf8.encode(json).length > MEETING_SNAPSHOT_MAX_BYTES) {
        throw new LocalDatabaseError('too_large', 'This answer is too large to keep on the phone.')
      }
      const cachedAt = now()
      await db.transaction(async (tx) => {
        await tx.run(
          'INSERT INTO meeting_snapshots (workspace, user_id, resource, scope_key, project_id, payload, cached_at)'
            + ' VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (workspace, user_id, resource, scope_key)'
            + ' DO UPDATE SET project_id = excluded.project_id, payload = excluded.payload, cached_at = excluded.cached_at',
          [...scope, resource, scopeKey, projectId, json, cachedAt],
        )
        // The newest stay; the one just kept is never the one forgotten.
        await tx.run(
          `DELETE FROM meeting_snapshots WHERE ${SCOPE} AND project_id = ? AND rowid IN (`
            + `SELECT rowid FROM meeting_snapshots WHERE ${SCOPE} AND project_id = ?`
            + ' AND NOT (resource = ? AND scope_key = ?) ORDER BY cached_at DESC, rowid DESC LIMIT -1 OFFSET ?)',
          [...scope, projectId, ...scope, projectId, resource, scopeKey, MEETING_SNAPSHOTS_PER_PROJECT - 1],
        )
      })
      return cachedAt
    },

    /** One kept answer as { payload, projectId, cachedAt }, or null. */
    async getMeetingSnapshot(resource, scopeKey) {
      meetingResource(resource)
      const [row] = await db.query(
        `SELECT project_id AS projectId, payload, cached_at AS cachedAt FROM meeting_snapshots WHERE ${SCOPE}`
          + ' AND resource = ? AND scope_key = ?',
        [...scope, resource, scopeKey],
      )
      return row ? { projectId: row.projectId, payload: JSON.parse(row.payload), cachedAt: row.cachedAt } : null
    },

    /**
     * The kept answers of one kind, optionally of one project, as [{ scopeKey, projectId, payload,
     * cachedAt }], newest first (e.g. every page of Past meetings kept, every minutes of a meeting).
     */
    async listMeetingSnapshots(resource, { projectId } = {}) {
      meetingResource(resource)
      const where = [SCOPE, 'resource = ?']
      const params = [...scope, resource]
      if (projectId !== undefined) {
        where.push('project_id = ?')
        params.push(projectId)
      }
      const rows = await db.query(
        'SELECT scope_key AS scopeKey, project_id AS projectId, payload, cached_at AS cachedAt FROM meeting_snapshots'
          + ` WHERE ${where.join(' AND ')} ORDER BY cached_at DESC, rowid DESC`,
        params,
      )
      return rows.map((row) => ({ ...row, payload: JSON.parse(row.payload) }))
    },

    /** Forgets one kept answer (e.g. a meeting the server says no longer exists); returns whether it was there. */
    async removeMeetingSnapshot(resource, scopeKey) {
      meetingResource(resource)
      const { changes } = await db.run(
        `DELETE FROM meeting_snapshots WHERE ${SCOPE} AND resource = ? AND scope_key = ?`,
        [...scope, resource, scopeKey],
      )
      return changes > 0
    },

    /**
     * Forgets the kept Meetings answers of every project outside `projectIds`: the projects whose
     * Meetings the person sees now. Call it only with the list from a successful server answer (the
     * workspace's permissions, loaded online): an empty list forgets every project's, so a failed or
     * missing answer must never be passed as one. Returns how many went.
     */
    async keepOnlyMeetingProjects(projectIds) {
      if (!Array.isArray(projectIds)) {
        throw new LocalDatabaseError('invalid_filter', 'Keeping Meetings data needs the list of projects the server confirmed.')
      }
      const keep = [...new Set(projectIds.filter(isText))]
      const outside = keep.length ? ` AND project_id NOT IN (${keep.map(() => '?').join(', ')})` : ''
      const { changes } = await db.run(`DELETE FROM meeting_snapshots WHERE ${SCOPE}${outside}`, [...scope, ...keep])
      return changes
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

    // ---------- Sending pending operations (Step 8: platform/offlineSync.js) ----------

    /** One pending operation by its id, or null. */
    async pendingOperation(id) {
      const [row] = await db.query(`SELECT ${PENDING_COLUMNS} FROM pending_operations WHERE ${SCOPE} AND id = ?`, [...scope, id])
      return row ? pendingOf(row) : null
    },

    /**
     * Operations left 'syncing' when the app stopped (closed, killed, the phone restarted) go back
     * to 'pending'. Safe: what they sent, or will send, keeps its Idempotency-Key (progress).
     */
    async resetInterrupted() {
      return (await db.run(`UPDATE pending_operations SET status = 'pending' WHERE ${SCOPE} AND status = 'syncing'`, scope)).changes
    },

    /**
     * Writes what sending an operation found (any of status, attempts, nextAttemptAt, progress,
     * conflict, lastError, lastErrorCode). The change itself (payload) never changes here.
     * Returns whether the operation was there.
     */
    async updateSync(id, fields) {
      return (await db.transaction((tx) => writeSync(tx, id, fields))) > 0
    },

    /**
     * A request of an operation answered, all or none: the server's records kept (each
     * { name, record, merge? }; a newer one kept on the phone stays), the progress written, and
     * when `done`, the operation deleted. `mapping` ({ localId, entity, serverId, serverKey }): a
     * draft the server now has; it's noted (id_map) and `rewrite(op)` gets each other operation
     * that may refer to it, returning its new payload (or null to leave it).
     */
    async recordStep(id, { progress, records = [], done = false, mapping = null, rewrite = null }) {
      const cachedAt = now()
      return db.transaction(async (tx) => {
        for (const entry of records) await keepRecord(tx, entry, cachedAt)
        if (mapping) {
          await tx.run(
            'INSERT INTO id_map (workspace, user_id, local_id, entity, server_id, server_key, mapped_at) VALUES (?, ?, ?, ?, ?, ?, ?)'
              + ' ON CONFLICT (workspace, user_id, local_id) DO UPDATE SET server_id = excluded.server_id,'
              + ' server_key = excluded.server_key, mapped_at = excluded.mapped_at',
            [...scope, mapping.localId, mapping.entity, mapping.serverId, mapping.serverKey ?? null, cachedAt],
          )
          if (rewrite) {
            const others = await tx.query(
              `SELECT ${PENDING_COLUMNS} FROM pending_operations WHERE ${SCOPE} AND id <> ? AND instr(payload, ?) > 0`,
              [...scope, id, mapping.localId],
            )
            for (const other of others.map(pendingOf)) {
              const payload = rewrite(other)
              if (payload) {
                await tx.run(`UPDATE pending_operations SET payload = ? WHERE ${SCOPE} AND id = ?`,
                  [JSON.stringify(payload), ...scope, other.id])
              }
            }
          }
        }
        if (done) {
          const { changes } = await tx.run(`DELETE FROM pending_operations WHERE ${SCOPE} AND id = ?`, [...scope, id])
          if (!changes) throw new LocalDatabaseError('not_found', 'This change isn’t on this phone any more.')
        } else if (!(await writeSync(tx, id, { progress }))) {
          throw new LocalDatabaseError('not_found', 'This change isn’t on this phone any more.')
        }
      })
    },

    /** The server's id and key of a draft it has (local-…), or null. */
    async serverIdOf(localId) {
      const [row] = await db.query(
        `SELECT entity, server_id AS serverId, server_key AS serverKey FROM id_map WHERE ${SCOPE} AND local_id = ?`,
        [...scope, localId],
      )
      return row ?? null
    },

    /** Every draft the server now has: [{ localId, entity, serverId, serverKey }]. */
    async idMappings() {
      return db.query(
        `SELECT local_id AS localId, entity, server_id AS serverId, server_key AS serverKey FROM id_map WHERE ${SCOPE} ORDER BY mapped_at`,
        scope,
      )
    },

    /**
     * The person chose to drop a change (keep the server's version, or a change the server can't
     * take): it moves to discarded_operations (kept 30 days, see pruneDiscarded), all or none.
     * Returns the operation as it was, or null if it wasn't there.
     */
    async discardOperation(id, reason) {
      return db.transaction(async (tx) => {
        const [row] = await tx.query(`SELECT ${PENDING_COLUMNS} FROM pending_operations WHERE ${SCOPE} AND id = ?`, [...scope, id])
        if (!row) return null
        const op = pendingOf(row)
        await tx.run(
          'INSERT INTO discarded_operations (id, workspace, user_id, entity, entity_id, project_id, operation, payload, reason,'
            + ' created_at, discarded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
            + ' ON CONFLICT (id) DO UPDATE SET reason = excluded.reason, discarded_at = excluded.discarded_at',
          [op.id, ...scope, op.entity, op.entityId, op.projectId, op.operation, row.payload, reason, op.createdAt, now()],
        )
        await tx.run(`DELETE FROM pending_operations WHERE ${SCOPE} AND id = ?`, [...scope, id])
        return op
      })
    },

    /**
     * The person resolved a conflict: the operation becomes `payload` (made against the server's
     * record as it is now, `baseVersion`) and waits to be sent again, with `progress` (a new round,
     * so new Idempotency-Keys). The change as it was before is kept in discarded_operations, all or
     * none. `payload` null keeps the change as it is (e.g. a result sent anyway).
     */
    async resolveOperation(id, { payload = null, baseVersion = null, progress }) {
      return db.transaction(async (tx) => {
        const [row] = await tx.query(`SELECT ${PENDING_COLUMNS} FROM pending_operations WHERE ${SCOPE} AND id = ?`, [...scope, id])
        if (!row) throw new LocalDatabaseError('not_found', 'This change isn’t on this phone any more.')
        const op = pendingOf(row)
        if (op.status !== 'conflict') {
          throw new LocalDatabaseError('not_conflict', 'This change has no conflict to resolve any more.')
        }
        if (payload) {
          await tx.run(
            'INSERT INTO discarded_operations (id, workspace, user_id, entity, entity_id, project_id, operation, payload, reason,'
              + ' created_at, discarded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING',
            [`${op.id}:r${progress?.round ?? 0}`, ...scope, op.entity, op.entityId, op.projectId, op.operation, row.payload,
              'conflict_resolution', op.createdAt, now()],
          )
          await tx.run(`UPDATE pending_operations SET payload = ?, base_version = ? WHERE ${SCOPE} AND id = ?`,
            [JSON.stringify(payload), Number.isInteger(baseVersion) ? baseVersion : null, ...scope, id])
        }
        await writeSync(tx, id, {
          status: 'pending', attempts: 0, nextAttemptAt: null, progress, conflict: null, lastError: null, lastErrorCode: null,
        })
      })
    },

    /** The person asked to try a change again: back to pending, with what it already prepared (same keys). */
    async retryOperation(id) {
      return this.updateSync(id, { status: 'pending', attempts: 0, nextAttemptAt: null, lastError: null, lastErrorCode: null })
    },

    /** Discarded changes of this person, newest first. */
    async discardedOperations() {
      const rows = await db.query(
        'SELECT id, entity, entity_id AS entityId, project_id AS projectId, operation, payload, reason,'
          + ` created_at AS createdAt, discarded_at AS discardedAt FROM discarded_operations WHERE ${SCOPE} ORDER BY discarded_at DESC`,
        scope,
      )
      return rows.map((row) => ({ ...row, payload: JSON.parse(row.payload) }))
    },

    /** Forgets discarded changes older than `before` (ISO time). Returns how many. */
    async pruneDiscarded(before) {
      return (await db.run(`DELETE FROM discarded_operations WHERE ${SCOPE} AND discarded_at < ?`, [...scope, before])).changes
    },

    /** How many changes of other people (or other servers) wait on this phone: signing in as this user deletes them. */
    async othersPendingCount() {
      const [row] = await db.query(`SELECT COUNT(*) AS n FROM pending_operations WHERE NOT (${SCOPE})`, scope)
      return row?.n ?? 0
    },
  }
}

/** The newer of two copies of a record (by updatedAt; the API's times compare as text). */
function newer(existing, incoming) {
  if (existing?.updatedAt && incoming.updatedAt && incoming.updatedAt < existing.updatedAt) return existing
  return incoming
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
