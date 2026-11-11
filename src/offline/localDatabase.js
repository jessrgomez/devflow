/*
 * The Android app's local database (one per app install). Imported only in the app
 * (platform/nativeApp.js), which opens it at start-up; only the cleanup on signing in and out uses it
 * yet (platform/offlineSession.js).
 */
import { createLocalDatabase } from './database.js'
import { openNativeSqlite } from './nativeSqlite.js'

export const localDatabase = createLocalDatabase(() => openNativeSqlite())
