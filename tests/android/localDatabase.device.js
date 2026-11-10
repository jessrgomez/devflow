/*
 * Device checks for the local SQLite database, run inside the Android app on an emulator or phone
 * (debug build, pages from the Vite dev server). Not part of the app: a test runner imports this
 * file into the app's page through Chrome DevTools and calls one phase at a time:
 *
 *   const m = await import('/tests/android/localDatabase.device.js')
 *   await m.beforeRestart()          // then:
 *   await m.leaveTransactionOpen()   // and reload the page right away (as signing out does)
 *   await m.afterReload()            // then close the app completely and open it again
 *   await m.afterRestart()           // reopens, checks what was kept, deletes the test database
 *
 * They use their own database (devflow_selftest) with made-up records, never the app's database
 * or anyone's data, except to read the app database's schema version and encryption.
 * Each phase returns [{ name, ok, detail }].
 */
import { createLocalDatabase, LocalDatabaseError } from '../../src/offline/database.js'
import { createLocalRepository } from '../../src/offline/localRepository.js'
import { localDatabase } from '../../src/offline/localDatabase.js'
import { MIGRATIONS } from '../../src/offline/migrations.js'
import { openNativeSqlite } from '../../src/offline/nativeSqlite.js'

const TEST_DATABASE = 'devflow_selftest'
const WORKSPACE = 'https://selftest.devflow.invalid'
const TABLES = ['bugs', 'pending_operations', 'projects', 'sync_state', 'tasks', 'test_cases', 'test_results']
const MARKER = { id: 't-selftest-1', key: 'TEST-1', projectId: 'p-selftest', type: 'task', status: 'todo', version: 0, title: 'Kept across restarts' }

function checks() {
  const results = []
  const check = (name, ok, detail = '') => results.push({ name, ok: Boolean(ok), detail: String(detail) })
  return { results, check }
}

let drivers = 0
const testDatabase = () =>
  createLocalDatabase(async () => {
    drivers++
    return openNativeSqlite(TEST_DATABASE)
  })
const tableNames = async (db) =>
  (await db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' ORDER BY name"))
    .map((row) => row.name)

/** Phase 1: a fresh test database; every operation; leaves one record for after the restart. */
export async function beforeRestart() {
  const { results, check } = checks()

  // The app's own database, opened at start-up.
  await localDatabase.init()
  check('App database: opened at start-up, schema up to date', (await localDatabase.schemaVersion()) === MIGRATIONS.length,
    `version ${await localDatabase.schemaVersion()}`)
  const appDriver = await openNativeSqlite()
  check('App database: encrypted (SQLCipher)', await appDriver.isEncrypted())

  // Start from nothing.
  try {
    await (await openNativeSqlite(TEST_DATABASE)).destroy()
  } catch { /* wasn't there */ }

  drivers = 0
  const db = testDatabase()
  await Promise.all([db.init(), db.init(), db.schemaVersion()])
  check('First open creates the schema (once, however often asked)', drivers === 1 && (await db.schemaVersion()) === MIGRATIONS.length,
    `${drivers} open(s), version ${await db.schemaVersion()}`)
  const created = await tableNames(db)
  check('All tables created', JSON.stringify(created) === JSON.stringify(TABLES), created.join(', '))
  check('Test database: encrypted (SQLCipher)', await (await openNativeSqlite(TEST_DATABASE)).isEncrypted())

  // A second instance on the same file: migrations don't run again.
  const again = testDatabase()
  await again.init()
  check('Opening again is idempotent (no duplicate tables, same version)',
    JSON.stringify(await tableNames(again)) === JSON.stringify(TABLES) && (await again.schemaVersion()) === MIGRATIONS.length)

  // Repository: create, read, update, delete, scoped to a user.
  const alex = createLocalRepository(db, { workspace: WORKSPACE, userId: 'u-test-1' })
  const sofia = createLocalRepository(db, { workspace: WORKSPACE, userId: 'u-test-2' })
  await alex.put('tasks', [MARKER, { ...MARKER, id: 't-selftest-2', key: 'TEST-2', title: 'Second' }])
  check('Insert', (await alex.list('tasks')).length === 2)
  check('Read returns the stored record', (await alex.get('tasks', MARKER.id))?.title === MARKER.title)
  await alex.put('tasks', [{ ...MARKER, id: 't-selftest-2', key: 'TEST-2', title: 'Second, edited', status: 'qa', version: 1 }])
  const edited = await alex.get('tasks', 't-selftest-2')
  check('Update', edited?.title === 'Second, edited' && edited?.version === 1)
  check('Delete', (await alex.remove('tasks', 't-selftest-2')) && (await alex.get('tasks', 't-selftest-2')) === null)

  const hostile = "t-x'); DROP TABLE tasks; --"
  await alex.put('tasks', [{ ...MARKER, id: hostile }])
  check('Parameterized: a hostile value is stored as a value', (await alex.get('tasks', hostile))?.id === hostile &&
    (await tableNames(db)).includes('tasks'))
  await alex.remove('tasks', hostile)

  check('Isolation: another user sees none of it', (await sofia.list('tasks')).length === 0 && (await sofia.get('tasks', MARKER.id)) === null)
  check('Isolation: another server sees none of it',
    (await createLocalRepository(db, { workspace: 'https://other.devflow.invalid', userId: 'u-test-1' }).list('tasks')).length === 0)

  // Transactions.
  await db.transaction(async (tx) => {
    await tx.run("INSERT INTO sync_state (workspace, user_id, entity, synced_at) VALUES (?, ?, 'kept', ?)", [WORKSPACE, 'u-test-1', 'now'])
  })
  const rolledBack = await db.transaction(async (tx) => {
    await tx.run("INSERT INTO sync_state (workspace, user_id, entity, synced_at) VALUES (?, ?, 'undone', ?)", [WORKSPACE, 'u-test-1', 'now'])
    throw new Error('stop')
  }).catch((error) => error.message)
  const entities = (await db.query('SELECT entity FROM sync_state WHERE workspace = ? ORDER BY entity', [WORKSPACE])).map((r) => r.entity)
  check('Transaction: committed work kept, failed work rolled back', rolledBack === 'stop' && JSON.stringify(entities) === '["kept"]', entities.join(', '))

  // Controlled errors.
  const bad = await db.query('SELECT * FROM no_such_table').catch((error) => error)
  check('Invalid SQL: controlled error', bad instanceof LocalDatabaseError && bad.code === 'query_failed', `${bad?.code}`)
  const badJson = await db.run("INSERT INTO tasks (workspace, user_id, id, project_id, task_key, type, status, payload, cached_at) VALUES (?, ?, 'x', 'p', 'k', 'task', 'todo', 'not json', 'now')", [WORKSPACE, 'u-test-1'])
    .catch((error) => error)
  check('Schema constraint (JSON payload): controlled error', badJson?.code === 'query_failed')
  const unknown = await alex.list('users').catch((error) => error)
  check('Unknown local data: controlled error', unknown?.code === 'unknown_table')
  check('Still usable after errors', (await db.query('SELECT 1 AS one'))[0]?.one === 1)

  // Close and reopen.
  await db.close()
  check('Close, then reopen on next use', (await alex.get('tasks', MARKER.id))?.id === MARKER.id)

  // For after the restart: MARKER stays.
  return results
}

/** Starts a transaction on the test database that never finishes; the page is reloaded meanwhile. */
export async function leaveTransactionOpen() {
  const db = testDatabase()
  await db.init()
  let wrote = false
  db.transaction(async (tx) => {
    await tx.run("INSERT INTO sync_state (workspace, user_id, entity, synced_at) VALUES (?, ?, 'unfinished', ?)", [WORKSPACE, 'u-test-1', 'now'])
    wrote = true
    await new Promise(() => {}) // never finishes: the reload cuts it off
  }).catch(() => {})
  for (let i = 0; i < 50 && !wrote; i++) await new Promise((resolve) => setTimeout(resolve, 20))
  return [{ name: 'Transaction left open before the reload', ok: wrote, detail: '' }]
}

/** After a reload in the middle of a transaction: the database isn't left locked, nothing half-written stays. */
export async function afterReload() {
  const { results, check } = checks()
  await localDatabase.init()
  check('App database usable after the reload', (await localDatabase.schemaVersion()) === MIGRATIONS.length)
  const db = testDatabase()
  const writable = await db.init()
    .then(() => db.run("INSERT INTO sync_state (workspace, user_id, entity, synced_at) VALUES (?, ?, 'after-reload', ?)", [WORKSPACE, 'u-test-1', 'now']))
    .then(() => true, (error) => `${error?.code} ${error?.message}`)
  check('Test database writable after a reload mid-transaction (not left locked)', writable === true, writable)
  const entities = (await db.query('SELECT entity FROM sync_state WHERE workspace = ? ORDER BY entity', [WORKSPACE]).catch(() => []))
    .map((r) => r.entity)
  check('The unfinished transaction left nothing behind', !entities.includes('unfinished'), entities.join(', '))
  await db.run("DELETE FROM sync_state WHERE workspace = ? AND entity = 'after-reload'", [WORKSPACE]).catch(() => {})
  check('Earlier data still there after the reload', (await createLocalRepository(db, { workspace: WORKSPACE, userId: 'u-test-1' }).get('tasks', MARKER.id))?.id === MARKER.id)
  return results
}

/** Phase 2 (after the app was closed and opened again): what was kept, then the test database goes. */
export async function afterRestart() {
  const { results, check } = checks()
  await localDatabase.init()
  check('App database: reopened after restart, same version', (await localDatabase.schemaVersion()) === MIGRATIONS.length)

  drivers = 0
  const db = testDatabase()
  await db.init()
  check('Test database reopened after restart (no migration re-run, no duplicate tables)',
    drivers === 1 && (await db.schemaVersion()) === MIGRATIONS.length && JSON.stringify(await tableNames(db)) === JSON.stringify(TABLES))
  const alex = createLocalRepository(db, { workspace: WORKSPACE, userId: 'u-test-1' })
  const kept = await alex.get('tasks', MARKER.id)
  check('Records kept across the restart', kept?.title === MARKER.title, JSON.stringify(kept))
  check('Sync state kept across the restart',
    (await db.query('SELECT entity FROM sync_state WHERE workspace = ?', [WORKSPACE])).map((r) => r.entity).join() === 'kept')
  const integrity = (await db.query('PRAGMA integrity_check'))[0]
  check('Integrity check after restart', Object.values(integrity ?? {})[0] === 'ok', JSON.stringify(integrity))

  await db.close()
  await (await openNativeSqlite(TEST_DATABASE)).destroy()
  const gone = testDatabase()
  await gone.init()
  check('Test database deleted (a new one starts empty)', (await createLocalRepository(gone, { workspace: WORKSPACE, userId: 'u-test-1' }).list('tasks')).length === 0)
  await gone.close()
  await (await openNativeSqlite(TEST_DATABASE)).destroy()
  return results
}
