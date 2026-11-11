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
 * Not used by any page yet: no caching, offline editing or sync in this step.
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

  return {
    workspace,
    userId,

    /** Inserts or replaces records (as the API returned them), all or none. Returns how many. */
    async put(name, records) {
      const spec = table(name)
      const cachedAt = now()
      const rows = records.map((record) => rowOf(spec, record, cachedAt))
      if (!rows.length) return 0
      const columns = ['workspace', 'user_id', ...Object.keys(rows[0])]
      // An update in place (not delete + insert, as INSERT OR REPLACE does), so rows that will refer to
      // this one keep their link.
      const updates = columns.slice(3).map((column) => `${column} = excluded.${column}`).join(', ')
      const sql = `INSERT INTO ${name} (${columns.join(', ')}) VALUES (${columns.map(() => '?').join(', ')})`
        + ` ON CONFLICT (workspace, user_id, id) DO UPDATE SET ${updates}`
      await db.transaction(async (tx) => {
        for (const row of rows) await tx.run(sql, [...scope, ...Object.values(row)])
      })
      return rows.length
    },

    /** One record as the API returned it, or null. */
    async get(name, id) {
      table(name)
      const [row] = await db.query(`SELECT payload FROM ${name} WHERE ${SCOPE} AND id = ?`, [...scope, id])
      return row ? JSON.parse(row.payload) : null
    },

    /** Records, optionally of one project, oldest cached first. */
    async list(name, { projectId } = {}) {
      const spec = table(name)
      if (projectId !== undefined && !spec.project) {
        throw new LocalDatabaseError('invalid_filter', `Local "${name}" data has no project to filter on.`)
      }
      const byProject = projectId !== undefined
      const rows = await db.query(
        `SELECT payload FROM ${name} WHERE ${SCOPE}${byProject ? ' AND project_id = ?' : ''} ORDER BY cached_at, id`,
        byProject ? [...scope, projectId] : scope,
      )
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
      return db.transaction(async (tx) => {
        let removed = 0
        for (const [name, spec] of Object.entries(TABLES)) {
          const column = spec.project ? 'project_id' : 'id'
          removed += (await tx.run(`DELETE FROM ${name} WHERE ${SCOPE}${outside(column)}`, [...scope, ...keep])).changes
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

    async setSyncState(entity, { cursor = null, syncedAt = now() } = {}, scopeKey = '') {
      await db.run(
        'INSERT INTO sync_state (workspace, user_id, entity, scope_key, cursor, synced_at) VALUES (?, ?, ?, ?, ?, ?)'
          + ' ON CONFLICT (workspace, user_id, entity, scope_key) DO UPDATE SET cursor = excluded.cursor, synced_at = excluded.synced_at',
        [...scope, entity, scopeKey, cursor, syncedAt],
      )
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
