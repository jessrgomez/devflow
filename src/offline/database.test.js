import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { afterEach, describe, expect, it } from 'vitest'
import { createLocalDatabase, LocalDatabaseError } from './database.js'
import { MIGRATIONS } from './migrations.js'
import { nodeSqliteAvailable, openNodeSqlite } from './nodeSqliteDriver.js'

const sqlite = await nodeSqliteAvailable()

const TABLES = [
  'bugs',
  'discarded_operations',
  'id_map',
  'meeting_snapshots',
  'pending_operations',
  'projects',
  'sync_state',
  'tasks',
  'test_cases',
  'test_results',
]

const dirs = []
function tempFile() {
  const dir = mkdtempSync(join(tmpdir(), 'devflow-db-'))
  dirs.push(dir)
  return join(dir, 'local.db')
}
afterEach(() => {
  for (const dir of dirs.splice(0)) rmSync(dir, { recursive: true, force: true })
})

const tables = (db) =>
  db.query("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").then((rows) => rows.map((r) => r.name))

describe.skipIf(!sqlite)('local database: opening and migrations', () => {
  it('creates the schema on first open and records its version', async () => {
    const db = createLocalDatabase(() => openNodeSqlite())
    expect(db.isReady()).toBe(false)
    await db.init()
    expect(db.isReady()).toBe(true)
    expect(await db.schemaVersion()).toBe(MIGRATIONS.length)
    expect(await tables(db)).toEqual(TABLES)
  })

  it('opens once however often and however concurrently it is asked', async () => {
    let opened = 0
    const db = createLocalDatabase(async () => {
      opened++
      return openNodeSqlite()
    })
    await Promise.all([db.init(), db.init(), db.query('SELECT 1 AS one'), db.schemaVersion()])
    await db.init()
    expect(opened).toBe(1)
  })

  it('reopens an existing database without running migrations again (data kept)', async () => {
    const file = tempFile()
    const first = createLocalDatabase(() => openNodeSqlite(file))
    await first.run("INSERT INTO sync_state (workspace, user_id, entity, synced_at) VALUES ('w', 'u', 'tasks', 'x')")
    await first.close()

    const again = createLocalDatabase(() => openNodeSqlite(file))
    expect(await again.schemaVersion()).toBe(MIGRATIONS.length)
    expect(await tables(again)).toEqual(TABLES)
    expect(await again.query('SELECT entity FROM sync_state')).toEqual([{ entity: 'tasks' }])
    await again.close()
  })

  it('upgrades a phone from version 2 to the Meetings snapshots (Step 1A), keeping what it had', async () => {
    const file = tempFile()
    const v2 = createLocalDatabase(() => openNodeSqlite(file), { migrations: MIGRATIONS.slice(0, 2) })
    await v2.run("INSERT INTO sync_state (workspace, user_id, entity, synced_at) VALUES ('w', 'u', 'tasks', 'x')")
    expect(await v2.schemaVersion()).toBe(2)
    expect(await tables(v2)).not.toContain('meeting_snapshots')
    await v2.close()

    const v3 = createLocalDatabase(() => openNodeSqlite(file))
    expect(await v3.schemaVersion()).toBe(MIGRATIONS.length)
    expect(await tables(v3)).toContain('meeting_snapshots')
    expect(await v3.query('SELECT entity FROM sync_state')).toEqual([{ entity: 'tasks' }])
    await v3.close()
  })

  it('applies only the newer migrations, in order, keeping the data', async () => {
    const file = tempFile()
    const v1 = createLocalDatabase(() => openNodeSqlite(file))
    await v1.run("INSERT INTO sync_state (workspace, user_id, entity, synced_at) VALUES ('w', 'u', 'tasks', 'x')")
    await v1.close()

    const v2 = createLocalDatabase(() => openNodeSqlite(file), {
      migrations: [...MIGRATIONS, { version: MIGRATIONS.length + 1, statements: ['ALTER TABLE sync_state ADD COLUMN note TEXT'] }],
    })
    expect(await v2.schemaVersion()).toBe(MIGRATIONS.length + 1)
    expect(await v2.query('SELECT entity, note FROM sync_state')).toEqual([{ entity: 'tasks', note: null }])
    await v2.close()
  })

  it('undoes a failed migration completely, reports it, and tries again next time', async () => {
    const file = tempFile()
    const broken = [...MIGRATIONS, {
      version: MIGRATIONS.length + 1,
      statements: ['CREATE TABLE half_done (id TEXT)', 'THIS IS NOT SQL'],
    }]
    const db = createLocalDatabase(() => openNodeSqlite(file), { migrations: broken })
    const error = await db.init().catch((e) => e)
    expect(error).toBeInstanceOf(LocalDatabaseError)
    expect(error.code).toBe('migration_failed')
    expect(db.isReady()).toBe(false)

    const check = createLocalDatabase(() => openNodeSqlite(file))
    expect(await check.schemaVersion()).toBe(MIGRATIONS.length) // the shipped versions stayed, the new one left nothing behind
    expect(await tables(check)).not.toContain('half_done')
    await check.close()

    // The next attempt runs it again (fixed here).
    const fixed = createLocalDatabase(() => openNodeSqlite(file), {
      migrations: [...MIGRATIONS, { version: MIGRATIONS.length + 1, statements: ['CREATE TABLE half_done (id TEXT)'] }],
    })
    expect(await fixed.schemaVersion()).toBe(MIGRATIONS.length + 1)
    await fixed.close()
  })

  it('refuses a database made by a newer version of the app, without touching it', async () => {
    const file = tempFile()
    const newer = createLocalDatabase(() => openNodeSqlite(file), {
      migrations: [...MIGRATIONS, { version: MIGRATIONS.length + 1, statements: ['CREATE TABLE later (id TEXT)'] }],
    })
    await newer.init()
    await newer.close()

    const older = createLocalDatabase(() => openNodeSqlite(file))
    await expect(older.init()).rejects.toMatchObject({ code: 'newer_schema' })
  })

  it('reports a database that can\'t be opened, and opens it once it can', async () => {
    let fail = true
    const db = createLocalDatabase(async () => {
      if (fail) throw new Error('plugin not ready')
      return openNodeSqlite()
    })
    await expect(db.init()).rejects.toMatchObject({ code: 'unavailable' })
    fail = false
    await expect(db.init()).resolves.toBe(true)
  })

  it('reopens by itself when the connection was closed under it', async () => {
    let opened = 0
    let current
    const db = createLocalDatabase(async () => {
      opened++
      current = await openNodeSqlite()
      return current
    })
    await db.init()
    await current.close() // as if Android closed it
    expect(await db.query('SELECT 1 AS one')).toEqual([{ one: 1 }])
    expect(opened).toBe(2)
  })

  it('rejects badly numbered migrations, and SQL the Android plugin would rewrite', () => {
    const make = (migrations) => () => createLocalDatabase(async () => openNodeSqlite(), { migrations })
    expect(make([{ version: 2, statements: ['x'] }])).toThrow(/numbered 1, 2, 3/)
    expect(make([{ version: 1, statements: ['CREATE TABLE a (id TEXT) -- note'] }])).toThrow(/no "--" comments/)
    expect(make([{ version: 1, statements: ['CREATE TABLE a (id TEXT); CREATE TABLE b (id TEXT)'] }])).toThrow(/one statement/)
    expect(make([{ version: 1, statements: ['CREATE TABLE a (id TEXT, sql_deleted INTEGER)'] }])).toThrow(/sql_deleted/)
  })

  it('closes an open still in progress instead of leaving it open', async () => {
    let release
    const gate = new Promise((resolve) => (release = resolve))
    let driver
    const db = createLocalDatabase(async () => {
      await gate
      driver = await openNodeSqlite()
      return driver
    })
    const opening = db.init()
    const closing = db.close()
    release()
    await opening
    await closing
    expect(db.isReady()).toBe(false)
    expect(await driver.isOpen()).toBe(false)
  })
})

describe.skipIf(!sqlite)('local database: statements and transactions', () => {
  const fresh = () => createLocalDatabase(() => openNodeSqlite())
  const row = (id) => ['w', 'u', id, 'p-1', 'WEB-1', 'task', 'todo', '{}', 'now']
  const insert = 'INSERT INTO tasks (workspace, user_id, id, project_id, task_key, type, status, payload, cached_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)'

  it('keeps everything a transaction wrote, or nothing when it fails', async () => {
    const db = fresh()
    await db.transaction(async (tx) => {
      await tx.run(insert, row('t-1'))
      await tx.run(insert, row('t-2'))
    })
    const own = new Error('stop')
    const passedOn = await db.transaction(async (tx) => {
      await tx.run(insert, row('t-3'))
      throw own
    }).catch((error) => error)
    expect(passedOn).toBe(own) // the caller's own error, as it was
    await expect(db.transaction(async (tx) => {
      await tx.run(insert, row('t-4'))
      await tx.run(insert, row('t-1')) // duplicate key
    })).rejects.toMatchObject({ code: 'query_failed' })
    expect((await db.query('SELECT id FROM tasks ORDER BY id')).map((r) => r.id)).toEqual(['t-1', 't-2'])
  })

  it('undoes a transaction that runs too long, and frees the database', async () => {
    const db = createLocalDatabase(() => openNodeSqlite(), { transactionTimeoutMs: 50 })
    let lateWrite
    const stuck = db.transaction(async (tx) => {
      await tx.run(insert, row('t-1'))
      // A mistake: the outer API inside the transaction waits for the transaction itself.
      await db.query('SELECT 1')
      lateWrite = tx.run(insert, row('t-9')).catch((error) => error.code)
    })
    await expect(stuck).rejects.toMatchObject({ code: 'transaction_timeout' })
    expect(await db.query('SELECT id FROM tasks')).toEqual([]) // undone
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(await lateWrite).toBe('transaction_closed') // the ended transaction can't write any more
    expect(await db.query('SELECT id FROM tasks')).toEqual([])
  })

  it('never interleaves a transaction with other statements', async () => {
    const db = fresh()
    await db.init()
    const slow = db.transaction(async (tx) => {
      await tx.run(insert, row('t-1'))
      await new Promise((resolve) => setTimeout(resolve, 20))
      throw new Error('undo')
    })
    const outside = db.run(insert, row('t-2'))
    await expect(slow).rejects.toThrow('undo')
    await outside
    // t-2 ran after the transaction ended, so the rollback didn't take it with it.
    expect((await db.query('SELECT id FROM tasks')).map((r) => r.id)).toEqual(['t-2'])
  })

  it('binds values instead of pasting them into SQL', async () => {
    const db = fresh()
    const hostile = "t-1'); DROP TABLE tasks; --"
    await db.run(insert, row(hostile))
    expect(await db.query('SELECT id FROM tasks WHERE id = ?', [hostile])).toEqual([{ id: hostile }])
    expect(await tables(db)).toContain('tasks')
  })

  it('turns failures into controlled errors and enforces the schema', async () => {
    const db = fresh()
    await expect(db.query('SELECT * FROM no_such_table')).rejects.toMatchObject({ name: 'LocalDatabaseError', code: 'query_failed' })
    // STRICT and CHECK constraints: wrong type, invalid JSON, unknown status.
    await expect(db.run("INSERT INTO tasks (workspace, user_id, id, project_id, task_key, type, status, version, payload, cached_at) VALUES ('w', 'u', 't', 'p', 'k', 'task', 'todo', 'three', '{}', 'now')"))
      .rejects.toMatchObject({ code: 'query_failed' })
    await expect(db.run(insert, ['w', 'u', 't', 'p', 'k', 'task', 'todo', 'not json', 'now'])).rejects.toMatchObject({ code: 'query_failed' })
    await expect(db.run("INSERT INTO pending_operations (id, workspace, user_id, entity, entity_id, operation, payload, status, created_at, updated_at) VALUES ('o', 'w', 'u', 'task', 't', 'update', '{}', 'whatever', 'now', 'now')"))
      .rejects.toMatchObject({ code: 'query_failed' })
    // Still usable afterwards.
    expect(await db.query('SELECT 1 AS one')).toEqual([{ one: 1 }])
  })
})

describe.skipIf(!sqlite)('local database: version 2 (Step 8) keeps the changes waiting to be sent', () => {
  it('moves the queue to the new table in order, with its states and projects, and nothing else changes', async () => {
    const file = tempFile()
    const v1 = createLocalDatabase(() => openNodeSqlite(file), { migrations: MIGRATIONS.slice(0, 1) })
    const insert = 'INSERT INTO pending_operations (id, workspace, user_id, entity, entity_id, operation, payload, base_version,'
      + ' status, attempts, last_error, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
    await v1.run("INSERT INTO tasks (workspace, user_id, id, project_id, task_key, type, status, payload, cached_at) VALUES ('w', 'u', 't-1', 'p-pay', 'PAY-1', 'task', 'todo', '{}', 'x')")
    // Inserted out of id order: the queue order is the insertion order.
    await v1.run(insert, ['op-b', 'w', 'u', 'task', 't-1', 'update', '{"changes":{"title":"A"}}', 3, 'pending', 0, null, 't1', 't1'])
    await v1.run(insert, ['op-a', 'w', 'u', 'task', 'local-1', 'create', '{"projectId":"p-web","input":{}}', null, 'sending', 0, null, 't2', 't2'])
    await v1.run(insert, ['op-c', 'w', 'u', 'bug', 't-9', 'update', '{"changes":{}}', null, 'failed', 2, 'no answer', 't3', 't3'])
    await v1.close()

    const v2 = createLocalDatabase(() => openNodeSqlite(file), { migrations: MIGRATIONS.slice(0, 2) })
    expect(await v2.schemaVersion()).toBe(2)
    const rows = await v2.query('SELECT id, project_id, status, attempts, base_version, progress, conflict, last_error FROM pending_operations ORDER BY rowid')
    expect(rows).toEqual([
      { id: 'op-b', project_id: 'p-pay', status: 'pending', attempts: 0, base_version: 3, progress: '{}', conflict: null, last_error: null },
      { id: 'op-a', project_id: 'p-web', status: 'pending', attempts: 0, base_version: null, progress: '{}', conflict: null, last_error: null },
      { id: 'op-c', project_id: null, status: 'failed_retryable', attempts: 2, base_version: null, progress: '{}', conflict: null, last_error: 'no answer' },
    ])
    // The new states only.
    await expect(v2.run("UPDATE pending_operations SET status = 'sending' WHERE id = 'op-a'")).rejects.toMatchObject({ code: 'query_failed' })
    await v2.close()
  })
})
