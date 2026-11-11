/*
 * The phone's secure storage (Android app only): values encrypted with a key in the Android
 * Keystore (@aparajita/capacitor-secure-storage). For the sign-in (deviceSession.js) and offline
 * access (offlineAccess.js); never for the local database's data.
 */
const KEY_PREFIX = 'devflow_'

let secureStorage = null

/** The storage as { getItem, setItem, removeItem }, loaded once (a separate chunk browsers never download). */
export function loadSecureStorage() {
  secureStorage ??= import('@aparajita/capacitor-secure-storage').then(async ({ SecureStorage }) => {
    await SecureStorage.setKeyPrefix(KEY_PREFIX)
    // A plain object, never the plugin itself: a Capacitor plugin answers every property, `then` too,
    // so a promise resolved with it waits forever for a native "then" call.
    return {
      getItem: (key) => SecureStorage.getItem(key),
      setItem: (key, value) => SecureStorage.setItem(key, value),
      removeItem: (key) => SecureStorage.removeItem(key),
    }
  })
  return secureStorage
}
