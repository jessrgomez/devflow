/*
 * The Android app's local database (one per app install). Imported only in the app
 * (platform/nativeApp.js), which opens it at start-up; nothing reads or writes it yet.
 */
import { createLocalDatabase } from './database.js'
import { openNativeSqlite } from './nativeSqlite.js'

export const localDatabase = createLocalDatabase(() => openNativeSqlite())
