/*
 * Unit tests only (Vitest, in Node): a database.js driver on Node's built-in SQLite, so the
 * migrations and the repository run against a real SQLite engine. Never imported by the app.
 * node:sqlite needs Node 22.13 or later; on older Node the tests that use it are skipped.
 */

/** True when this Node has node:sqlite. */
export const nodeSqliteAvailable = () => import('node:sqlite').then(() => true, () => false)

/** Opens `path` (':memory:' or a file). */
export async function openNodeSqlite(path = ':memory:') {
  const { DatabaseSync } = await import('node:sqlite')
  const db = new DatabaseSync(path)
  db.exec('PRAGMA foreign_keys = ON')
  let open = true
  return {
    query: async (sql, params = []) => db.prepare(sql).all(...params).map((row) => ({ ...row })),
    run: async (sql, params = []) => ({ changes: Number(db.prepare(sql).run(...params).changes) }),
    execute: async (sql) => {
      db.exec(sql)
    },
    begin: async () => db.exec('BEGIN'),
    commit: async () => db.exec('COMMIT'),
    rollback: async () => db.exec('ROLLBACK'),
    isOpen: async () => open,
    close: async () => {
      if (open) db.close()
      open = false
    },
  }
}
