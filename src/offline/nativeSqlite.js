/*
 * The database driver on the phone (database.js): @capacitor-community/sqlite with SQLCipher.
 * Imported only inside the Android app; the plugin is loaded when the database is first opened.
 *
 * Encryption: the database file is encrypted with SQLCipher. Its passphrase is made on the phone,
 * from crypto.getRandomValues, the first time a database is opened, and the plugin keeps it in
 * Android's EncryptedSharedPreferences, whose key lives in the Android Keystore. The passphrase is
 * never written anywhere else, and no key is in the app's code. If it is lost (app data cleared),
 * the encrypted file can't be read any more: opening fails with "unavailable".
 */
export const DATABASE_NAME = 'devflow'

let pluginPromise = null

function plugin() {
  if (!pluginPromise) {
    pluginPromise = import('@capacitor-community/sqlite').then(async ({ CapacitorSQLite, SQLiteConnection }) => {
      const sqlite = new SQLiteConnection(CapacitorSQLite)
      // A page that has just loaded holds no transaction yet. One still open belongs to the page
      // before (reloaded in the middle of it, as signing out does) and would keep that database
      // locked: undo every such transaction before any connection is checked or closed.
      const files = (await CapacitorSQLite.getDatabaseList().catch(() => null))?.values ?? []
      for (const file of files) {
        const name = String(file).replace(/SQLite\.db$/, '')
        await CapacitorSQLite.rollbackTransaction({ database: name, readonly: false }).catch(() => {})
      }
      if (!(await sqlite.isSecretStored()).result) {
        await sqlite.setEncryptionSecret(newPassphrase())
      }
      return sqlite
    }).catch((error) => {
      pluginPromise = null
      throw error
    })
  }
  return pluginPromise
}

/** 32 random bytes, hex. */
function newPassphrase() {
  const bytes = crypto.getRandomValues(new Uint8Array(32))
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
}

/** Opens (or reuses) the encrypted database `name` and returns a driver for database.js. */
export async function openNativeSqlite(name = DATABASE_NAME) {
  const sqlite = await plugin()
  // After the page reloads, the plugin may still hold native connections this page doesn't know
  // about (their transactions were undone above): the consistency check closes such leftovers,
  // then the connection is reused or made.
  const consistent = (await sqlite.checkConnectionsConsistency()).result
  const known = (await sqlite.isConnection(name, false)).result
  const db = consistent && known
    ? await sqlite.retrieveConnection(name, false)
    : await sqlite.createConnection(name, true, 'secret', 1, false)
  if (!(await db.isDBOpen()).result) await db.open()

  // Statements inside a transaction this driver began must not start their own (the plugin's
  // default): `false` everywhere, and begin/commit/rollback do it explicitly.
  return {
    query: async (sql, params) => (await db.query(sql, params)).values ?? [],
    run: async (sql, params) => ({ changes: (await db.run(sql, params, false)).changes?.changes ?? 0 }),
    execute: async (sql) => {
      await db.execute(sql, false)
    },
    begin: () => db.beginTransaction(),
    commit: () => db.commitTransaction(),
    rollback: () => db.rollbackTransaction(),
    // The plugin rejects (rather than answering false) when the native connection is gone.
    isOpen: () => db.isDBOpen().then((answer) => answer.result === true, () => false),
    close: () => sqlite.closeConnection(name, false),
    /** True when the file on the phone is SQLCipher-encrypted (checked by the device tests). */
    isEncrypted: async () => (await sqlite.isDatabaseEncrypted(name)).result === true,
    /** Deletes the database file and the connection (device tests: their own test database). */
    destroy: async () => {
      await db.delete()
      await sqlite.closeConnection(name, false).catch(() => {})
    },
  }
}
