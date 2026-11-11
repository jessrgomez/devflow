/*
 * The phone's own lock (Android app only): fingerprint or face, or the phone's PIN, pattern or
 * password. Offline access (offlineAccess.js) asks for it before showing anything, and is only kept
 * on a phone that has a screen lock (@aparajita/capacitor-biometric-auth).
 */

/** Why the phone's lock didn't unlock DevFlow. */
export const LOCK_FAILURES = {
  NO_LOCK: 'no-lock', // the phone has no screen lock
  CANCELLED: 'cancelled', // the person closed the prompt, or the app went to the background
  FAILED: 'failed', // anything else: locked out, the prompt couldn't open
}

const CANCELLED_CODES = new Set(['userCancel', 'appCancel', 'systemCancel', 'userFallback'])
const NO_LOCK_CODES = new Set(['passcodeNotSet', 'noDeviceCredential'])

export class DeviceLockError extends Error {
  constructor(reason, message) {
    super(message)
    this.name = 'DeviceLockError'
    this.reason = reason
  }
}

/** @param {() => Promise<{ checkBiometry: Function, authenticate: Function }>} loadPlugin */
export function createDeviceLock(loadPlugin) {
  /** Whether the phone has a screen lock (a PIN, pattern, password or biometrics). */
  async function isSecure() {
    try {
      const plugin = await loadPlugin()
      const result = await plugin.checkBiometry()
      return Boolean(result?.deviceIsSecure)
    } catch {
      return false // can't tell: no offline access, never the other way round
    }
  }

  /** Asks for the phone's lock; throws a DeviceLockError unless the person unlocked it. */
  async function verify() {
    if (!(await isSecure())) {
      throw new DeviceLockError(LOCK_FAILURES.NO_LOCK, 'This phone has no screen lock.')
    }
    const plugin = await loadPlugin()
    try {
      await plugin.authenticate({
        reason: 'Unlock DevFlow to use it offline',
        androidTitle: 'Unlock DevFlow',
        androidSubtitle: 'You’re offline. Use your phone’s screen lock to open your saved work.',
        allowDeviceCredential: true,
        androidConfirmationRequired: false,
      })
    } catch (error) {
      const code = error?.code
      if (CANCELLED_CODES.has(code)) throw new DeviceLockError(LOCK_FAILURES.CANCELLED, 'Unlocking was cancelled.')
      if (NO_LOCK_CODES.has(code)) throw new DeviceLockError(LOCK_FAILURES.NO_LOCK, 'This phone has no screen lock.')
      throw new DeviceLockError(LOCK_FAILURES.FAILED, 'The phone couldn’t confirm it’s you.')
    }
  }

  return { isSecure, verify }
}

let plugin = null
function loadBiometricPlugin() {
  // Loaded only in the app. A plain object, never the plugin itself: a Capacitor plugin answers
  // every property, `then` too, so a promise resolved with it would wait forever.
  plugin ??= import('@aparajita/capacitor-biometric-auth').then(({ BiometricAuth }) => ({
    checkBiometry: () => BiometricAuth.checkBiometry(),
    authenticate: (options) => BiometricAuth.authenticate(options),
  }))
  return plugin
}

export const deviceLock = createDeviceLock(loadBiometricPlugin)
