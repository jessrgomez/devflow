/*
 * What went wrong, said the same way everywhere (Android Step 9): an error from the API (http.js
 * ApiError), the phone's database (offline/database.js LocalDatabaseError) or DevFlow's own rules,
 * turned into a category and a message safe to show. Technical details (SQL, stack traces) never
 * reach the screen: logDiagnostic writes the error's code and message to the console (logcat in
 * the app) for developers, never a payload or a token.
 */

export const ERROR_CATEGORIES = {
  NETWORK: 'network',
  BACKEND_UNAVAILABLE: 'backend_unavailable',
  AUTH_EXPIRED: 'auth_expired',
  ACCESS_DENIED: 'access_denied',
  VALIDATION: 'validation',
  CONFLICT: 'conflict',
  LOCAL_STORAGE: 'local_storage',
  OTHER: 'other',
}

export const ERROR_MESSAGES = {
  network: 'No usable network connection. Your supported changes are saved on this device.',
  backendUnavailable: 'DevFlow can’t reach the server right now. Try again in a moment.',
  /** No answer, and the device has no network (any page, offline-capable or not). */
  noInternet: 'No internet connection. Check your connection and try again.',
  timeout: 'DevFlow’s server took too long to answer. Try again.',
  notFound: 'This item wasn’t found. It may have been deleted or moved.',
  authExpired: 'Your session ended. Sign in again to continue.',
  accessDenied: 'You don’t have permission to do this.',
  conflict: 'This record was modified on the server. Review the differences before continuing.',
  localSaveFailed: 'This couldn’t be saved on this phone, so nothing changed. Try again, or reopen DevFlow.',
  localLoadFailed: 'Saved data could not be loaded. Try reopening the application.',
  unexpected: 'Something went wrong. Try again.',
}

/** Phone-database failures whose message is written for people (the rest are technical). */
const READABLE_LOCAL_CODES = new Set(['not_found', 'operation_sending', 'signed_out', 'not_conflict', 'invalid_record'])

/** A JavaScript engine's own message (a bug, not a rule written for people). */
const ENGINE_MESSAGE = /cannot read prop|cannot set prop|is not a function|is not defined|is not iterable|of undefined|of null|unexpected token|maximum call stack/i

const networkUp = () => typeof navigator === 'undefined' || navigator.onLine !== false

/**
 * { category, message } for an error, the message safe to show as is.
 * @param {*} error
 * @param {{ online?: boolean }} [options]  whether the phone has a network (default: navigator.onLine)
 */
export function describeError(error, { online = networkUp() } = {}) {
  const { NETWORK, BACKEND_UNAVAILABLE, AUTH_EXPIRED, ACCESS_DENIED, VALIDATION, CONFLICT, LOCAL_STORAGE, OTHER } = ERROR_CATEGORIES
  if (error?.name === 'LocalDatabaseError') {
    const readable = READABLE_LOCAL_CODES.has(error.code)
    return { category: LOCAL_STORAGE, message: readable ? error.message : ERROR_MESSAGES.localSaveFailed }
  }
  if (error?.name === 'ApiError') {
    const { status, code } = error
    if (status === 0 && code === 'timeout') return { category: BACKEND_UNAVAILABLE, message: ERROR_MESSAGES.timeout }
    if (status === 0) {
      return online
        ? { category: BACKEND_UNAVAILABLE, message: ERROR_MESSAGES.backendUnavailable }
        : { category: NETWORK, message: ERROR_MESSAGES.network }
    }
    if (status === 401) return { category: AUTH_EXPIRED, message: ERROR_MESSAGES.authExpired }
    if (status === 403) return { category: ACCESS_DENIED, message: error.message || ERROR_MESSAGES.accessDenied }
    if (status === 409 && code === 'version_conflict') return { category: CONFLICT, message: ERROR_MESSAGES.conflict }
    if (status >= 500) return { category: BACKEND_UNAVAILABLE, message: ERROR_MESSAGES.backendUnavailable }
    if (status === 400 || status === 422) {
      const fields = Object.values(error.errors ?? {}).filter(Boolean)
      return { category: VALIDATION, message: [error.message, ...fields].filter(Boolean).join(' ') }
    }
    return { category: OTHER, message: error.message || ERROR_MESSAGES.unexpected }
  }
  const message = typeof error?.message === 'string' ? error.message.trim() : ''
  if (!message || ENGINE_MESSAGE.test(message)) return { category: OTHER, message: ERROR_MESSAGES.unexpected }
  return { category: OTHER, message } // DevFlow's own rules (e.g. "Move it one step at a time")
}

/**
 * Saving on the phone failed: the message to show (nothing was saved). The rule that refused it, or
 * a readable reason, follows; a technical failure is only described in general.
 */
export function localSaveMessage(error) {
  const { category, message } = describeError(error)
  if (category === ERROR_CATEGORIES.LOCAL_STORAGE && message === ERROR_MESSAGES.localSaveFailed) return message
  if (message === ERROR_MESSAGES.unexpected) return ERROR_MESSAGES.localSaveFailed
  return `Couldn’t save this on your phone, so nothing changed. ${message}`
}

export const SIGN_IN_MESSAGES = {
  offline: 'Connect to the internet to sign in to DevFlow.',
  serverUnavailable: 'Your device is connected, but DevFlow cannot reach the server. Try signing in again in a moment.',
}

/**
 * Signing in got no answer (the Android app): no network on the phone, or a network but no answer
 * from DevFlow's server. Never "connect to the internet" when the phone is connected.
 */
export function unreachableSignInMessage(online = networkUp()) {
  return online ? SIGN_IN_MESSAGES.serverUnavailable : SIGN_IN_MESSAGES.offline
}

/**
 * The message of an API error that came without one of its own (http.js): no answer (worded by
 * whether the device has a network), too slow, or a status the server sent no explanation for.
 * Nothing technical: never a status code, a URL or what was sent.
 */
export function requestFailureMessage({ status = 0, code = null, online = networkUp() } = {}) {
  if (status === 0) {
    if (code === 'timeout') return ERROR_MESSAGES.timeout
    return online ? ERROR_MESSAGES.backendUnavailable : ERROR_MESSAGES.noInternet
  }
  if (status === 401) return ERROR_MESSAGES.authExpired
  if (status === 403) return ERROR_MESSAGES.accessDenied
  if (status === 404) return ERROR_MESSAGES.notFound
  if (status >= 500) return ERROR_MESSAGES.backendUnavailable
  return ERROR_MESSAGES.unexpected
}

/** For developers (console, logcat): what failed, the error's code and message. Never shown, never a payload. */
export function logDiagnostic(what, error) {
  console.warn(`${what}:`, error?.name ?? 'Error', error?.code ?? '', error?.message ?? String(error))
}
