/*
 * The Android app's local SQLite database: one connection, opened once and reused, with the schema
 * brought up to date (migrations.js) before anything else runs. Pages don't use it directly: data
 * goes through the repository (localRepository.js), which scopes everything to a user.
 *
 * The SQLite engine is a "driver" (nativeSqlite.js on the phone; node:sqlite in the unit tests):
 *   query(sql, params) -> rows     run(sql, params) -> { changes }     execute(sql)  (no parameters)
 *   begin() / commit() / rollback()     isOpen() -> boolean     close()
 *
 * Statements run one at a time, in order: a transaction's statements never interleave with others.
 * The schema version is SQLite's PRAGMA user_version.
 */
import { MIGRATIONS } from './migrations.js'

/** A local database failure with a stable code: unavailable, newer_schema, migration_failed, query_failed... */
export class LocalDatabaseError extends Error {
  constructor(code, message, cause) {
    super(message)
    this.name = 'LocalDatabaseError'
    this.code = code
    if (cause) this.cause = cause
  }
}

/**
 * A transaction that takes longer than this is undone and reported (transaction_timeout), so a
 * mistake can't hold the database forever. Local transactions take milliseconds.
 */
export const TRANSACTION_TIMEOUT_MS = 30_000

/**
 * @param {() => Promise<object>} openDriver  opens (or reconnects to) the database
 * @param {{ migrations?: Array<{ version: number, statements: string[] }>, transactionTimeoutMs?: number }} [options]
 */
export function createLocalDatabase(openDriver, { migrations = MIGRATIONS, transactionTimeoutMs = TRANSACTION_TIMEOUT_MS } = {}) {
  checkMigrations(migrations)
  const latestVersion = migrations.length ? migrations[migrations.length - 1].version : 0

  let driver = null
  let opening = null
  let queue = Promise.resolve()

  /** Runs tasks one after the other, whatever happened to the previous one. */
  function exclusive(task) {
    const result = queue.then(task, task)
    queue = result.catch(() => {})
    return result
  }

  /** Opens the database and migrates it, once; a failed attempt is retried by the next call. */
  function init() {
    if (!opening) {
      opening = open().catch((error) => {
        opening = null
        throw error
      })
    }
    return opening
  }

  async function open() {
    let opened
    try {
      opened = await openDriver()
    } catch (error) {
      throw new LocalDatabaseError('unavailable', `The local database couldn't be opened: ${error?.message ?? error}`, error)
    }
    try {
      await exclusive(() => migrate(opened))
    } catch (error) {
      await opened.close().catch(() => {})
      throw error
    }
    driver = opened
    return true
  }

  async function migrate(db) {
    const current = await readVersion(db)
    if (current > latestVersion) {
      throw new LocalDatabaseError('newer_schema',
        `The local database is version ${current}, newer than this app (${latestVersion}). Update the app.`)
    }
    for (const migration of migrations) {
      if (migration.version <= current) continue
      await db.begin()
      try {
        for (const statement of migration.statements) await db.execute(statement)
        // Integer from the list above (checked), not user input: PRAGMA takes no parameters.
        await db.execute(`PRAGMA user_version = ${migration.version}`)
        await db.commit()
      } catch (error) {
        await db.rollback().catch(() => {})
        throw new LocalDatabaseError('migration_failed',
          `Updating the local database to version ${migration.version} failed: ${error?.message ?? error}`, error)
      }
    }
  }

  /** The open driver; reopens it (once, for all callers) when the connection was closed meanwhile. */
  let reopening = null
  async function ready() {
    await init()
    const db = driver
    if (db && (await db.isOpen())) return db
    if (!reopening) {
      reopening = (async () => {
        if (driver === db) {
          driver = null
          opening = null
        }
        await init()
      })().finally(() => {
        reopening = null
      })
    }
    await reopening
    return driver
  }

  /** The operation, with database failures turned into LocalDatabaseError('query_failed'). */
  function guarded(operation) {
    return async (...args) => {
      try {
        return await operation(...args)
      } catch (error) {
        if (error instanceof LocalDatabaseError) throw error
        throw new LocalDatabaseError('query_failed', `A local database operation failed: ${error?.message ?? error}`, error)
      }
    }
  }

  /** A transaction's statements; refused once the transaction has ended (e.g. timed out). */
  const statements = (db, isOpen) => {
    const checked = (operation) => guarded((sql, params = []) => {
      if (!isOpen()) throw new LocalDatabaseError('transaction_closed', 'This transaction has already ended.')
      return operation(sql, params)
    })
    return { query: checked((sql, params) => db.query(sql, params)), run: checked((sql, params) => db.run(sql, params)) }
  }

  return {
    init,

    /** True once the database is open and up to date. */
    isReady: () => driver !== null,

    latestVersion,

    /** The schema version stored in the database. */
    schemaVersion: guarded(async () => {
      const db = await ready()
      return exclusive(() => readVersion(db))
    }),

    /** Rows of a SELECT. Values go in params (bound, never concatenated into sql). */
    query: guarded(async (sql, params = []) => {
      const db = await ready()
      return exclusive(() => db.query(sql, params))
    }),

    /** An INSERT, UPDATE or DELETE; returns { changes }. */
    run: guarded(async (sql, params = []) => {
      const db = await ready()
      return exclusive(() => db.run(sql, params))
    }),

    /**
     * Runs work(tx) in one transaction: everything it wrote is kept if it finishes, and undone if
     * it throws. Its own errors are passed on as they are; a failing statement or commit becomes a
     * LocalDatabaseError. tx has query and run; nothing else runs in between.
     *
     * Inside work, use tx only: this database's own query/run/transaction wait for the transaction
     * to end, so awaiting them there would wait forever; the timeout then undoes it.
     */
    async transaction(work) {
      const db = await guarded(ready)()
      return exclusive(async () => {
        await guarded(() => db.begin())()
        let open = true
        let timer
        const timeout = new Promise((resolve, reject) => {
          timer = setTimeout(() => reject(new LocalDatabaseError('transaction_timeout',
            `A local database transaction took more than ${transactionTimeoutMs / 1000} s and was undone.`)), transactionTimeoutMs)
        })
        try {
          const result = await Promise.race([work(statements(db, () => open)), timeout])
          open = false
          await guarded(() => db.commit())()
          return result
        } catch (error) {
          open = false
          await db.rollback().catch(() => {})
          throw error
        } finally {
          clearTimeout(timer)
        }
      })
    },

    /** Closes the connection (after an open still in progress); the next operation opens it again. */
    close: guarded(async () => {
      await opening?.catch(() => {})
      if (!driver) return
      const db = driver
      driver = null
      opening = null
      await exclusive(() => db.close())
    }),
  }
}

async function readVersion(db) {
  const [row] = await db.query('PRAGMA user_version', [])
  return Number(row?.user_version ?? 0)
}

function checkMigrations(migrations) {
  migrations.forEach((migration, index) => {
    if (migration.version !== index + 1 || !Number.isInteger(migration.version)) {
      throw new Error(`Local database migrations must be numbered 1, 2, 3... in order (found ${migration.version} at ${index}).`)
    }
    if (!Array.isArray(migration.statements) || migration.statements.length === 0) {
      throw new Error(`Local database migration ${migration.version} has no statements.`)
    }
    // The Android plugin rewrites SQL text: it drops "--" to the end of a line (even inside quotes),
    // splits on ";", and turns DELETE into an UPDATE on tables with sql_deleted/last_modified columns.
    for (const statement of migration.statements) {
      if (/--|;|\bsql_deleted\b|\blast_modified\b/i.test(statement)) {
        throw new Error(`Local database migration ${migration.version}: one statement per entry, no "--" comments, `
          + 'and no sql_deleted or last_modified columns (the Android plugin rewrites those).')
      }
    }
  })
}
