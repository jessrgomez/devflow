/*
 * The Android app's sign-in (Android app only; browsers keep their session cookie). The app's pages
 * aren't on the API's origin, so instead of a cookie it holds two tokens from the API
 * (backend auth/DeviceSessions.java):
 *
 * - The access token: sent with every request (http.js), works for 15 minutes. Kept in memory only.
 * - The refresh token: gets a new pair of tokens, and is replaced each time. Kept in the phone's
 *   secure storage (Android Keystore, @aparajita/capacitor-secure-storage), never in the local
 *   database, localStorage or the device log. The phone stays signed in for up to 30 days, as long
 *   as it gets new tokens at least once a week.
 *
 * Signing out tells the server (both tokens stop working) and forgets the tokens here, even when
 * the server can't be reached; the server then lets them run out.
 */
import { ENVIRONMENT } from '@/config/environment.js'
import { ApiError, UNREACHABLE_MESSAGE, api, useTokenAuth } from '@/services/http.js'
import { useLiveAddress } from '@/services/liveService.js'
import { apiBaseUrl } from './platform.js'
import { loadSecureStorage } from './secureStorage.js'
import { ENVIRONMENT_MISMATCH, createServerCheck } from './serverIdentity.js'

const SIGN_IN_KEY = 'signIn'
/** Renew a little before the access token runs out, not with the request that finds out. */
const RENEW_EARLY_MS = 30_000
const SIGNED_OUT = { authenticated: false, user: null, permissions: [] }
/** A request to the server that hangs (a captive portal, a dead connection) gives up after this long. */
const REQUEST_TIMEOUT_MS = 15_000
const KEEP_FAILED_MESSAGE = 'DevFlow couldn’t keep you signed in on this phone. Try again, or restart the app.'

const timeout = () => AbortSignal.timeout(REQUEST_TIMEOUT_MS)

/** The phone's model from the WebView's user agent ("Pixel 8"), for the server's list of signed-in phones. */
export function deviceName(userAgent) {
  const model = /Android [\d.]+; ([^;)]+?)(?: Build\/[^;)]*)?[;)]/.exec(userAgent ?? '')?.[1]?.trim()
  return model && model !== 'K' ? model.slice(0, 100) : 'Android device'
}

/**
 * @param {Object} options
 * @param {string} options.baseUrl  The API's address ('' for this origin).
 * @param {() => Promise<Object>} options.storage  The secure storage plugin (getItem, setItem, removeItem).
 * @param {typeof fetch} [options.fetch]
 * @param {() => number} [options.now]
 * @param {string} [options.userAgent]
 * @param {() => Promise<void>} [options.verifyServer]  Rejects when the server isn't this build's
 *   environment (serverIdentity.js); asked before anything with a password or token is sent: sign-in,
 *   renewing, the session check. Default: no check.
 */
export function createDeviceSession({
  baseUrl,
  storage,
  fetch = globalThis.fetch.bind(globalThis),
  now = Date.now,
  userAgent,
  verifyServer = async () => {},
}) {
  let access = null // { token, expiresAt }
  let renewing = null
  // Bumped by signing in and out: a renewal that started before then drops its answer instead of
  // writing an old sign-in back over the new one.
  let generation = 0

  /**
   * Before a token goes out (renewing, the session check): the wrong environment's server is treated
   * like no server, so the phone keeps its sign-in and offline access, and nothing is sent to it.
   * Renewing asks afresh, never from the kept answer: it follows a 401, which is what a server swapped
   * in at the same address answers, and the refresh token must not reach that one.
   */
  async function verifyServerForTokens({ fresh = false } = {}) {
    try {
      await verifyServer({ fresh })
    } catch (error) {
      if (error?.code === ENVIRONMENT_MISMATCH) throw new ApiError(error.message, { status: 0, code: ENVIRONMENT_MISMATCH })
      throw error
    }
  }

  /**
   * The stored sign-in for this server, or null. A damaged or foreign entry, or one the Keystore
   * can't read any more, is removed (the next sign-in then starts with a fresh key).
   */
  async function readSignIn() {
    const store = await storage()
    let raw
    try {
      raw = await store.getItem(SIGN_IN_KEY)
    } catch {
      raw = undefined
    }
    if (raw === null) return null
    try {
      const signIn = JSON.parse(raw)
      if (signIn?.server === baseUrl && typeof signIn.refreshToken === 'string' && signIn.refreshToken) return signIn
    } catch {
      // damaged or unreadable: treated as signed out
    }
    await store.removeItem(SIGN_IN_KEY).catch(() => {})
    return null
  }

  /** Keeps new tokens: the access token in memory (first, so this run works even if storage fails), the refresh token stored. */
  async function keep(tokens) {
    access = { token: tokens.accessToken, expiresAt: now() + tokens.expiresIn * 1000 }
    const store = await storage()
    await store.setItem(SIGN_IN_KEY, JSON.stringify({ server: baseUrl, refreshToken: tokens.refreshToken }))
  }

  async function forget() {
    access = null
    const store = await storage()
    await store.removeItem(SIGN_IN_KEY).catch(() => {})
  }

  /** Tells the server a refresh token is done with; quietly, since nothing here depends on the answer. */
  function revokeQuietly(refreshToken) {
    return api.post('/auth/device/logout', { body: { refreshToken }, signal: timeout() }).catch(() => {})
  }

  /**
   * New tokens from the refresh token. False: the phone must sign in again. Throws when the server
   * can't be reached. `staleToken`: the access token a request was refused with; when another renewal
   * has replaced it meanwhile, nothing is renewed (that would replace the token other requests just got).
   */
  function renew(staleToken) {
    if (renewing) return renewing
    if (staleToken && access && access.token !== staleToken) return Promise.resolve(true)
    const started = generation
    renewing = (async () => {
      const signIn = await readSignIn()
      if (!signIn) {
        if (started === generation) access = null
        return false
      }
      await verifyServerForTokens({ fresh: true })
      let response
      try {
        response = await fetch(`${baseUrl}/api/auth/device/refresh`, {
          method: 'POST',
          headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
          body: JSON.stringify({ refreshToken: signIn.refreshToken }),
          credentials: 'omit',
          signal: timeout(),
        })
      } catch {
        throw new ApiError(UNREACHABLE_MESSAGE, { status: 0 })
      }
      if (started !== generation) return access !== null // signed in or out meanwhile: that one counts
      if (response.status === 401 || response.status === 400) {
        await forget()
        return false
      }
      if (!response.ok) throw new ApiError(UNREACHABLE_MESSAGE, { status: response.status })
      const tokens = await response.json()
      try {
        await keep(tokens)
      } catch {
        // Couldn't store the new refresh token: this run goes on with the access token, and the
        // next start finds the old one (which the server then refuses: sign in again).
      }
      return true
    })().finally(() => {
      renewing = null
    })
    return renewing
  }

  /** The access token for the next request (renewed when it is about to run out), or null when signed out. */
  async function accessToken() {
    if (access && now() < access.expiresAt - RENEW_EARLY_MS) return access.token
    if (!(await renew())) return null
    return access?.token ?? null
  }

  /** Whether this phone has a sign-in kept (it may still turn out to be signed out by the server). */
  async function hasSignIn() {
    return (await readSignIn()) !== null
  }

  /** Same shape as GET /api/auth/session. Signed out without asking the server when nothing is kept. */
  async function fetchSession() {
    if (!(await hasSignIn())) return SIGNED_OUT
    await verifyServerForTokens()
    try {
      return await api.get('/auth/session', { quietUnauthorized: true, signal: timeout() })
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        await forget()
        return SIGNED_OUT
      }
      throw error
    }
  }

  /** Email and password; throws an ApiError (wrong password, too many attempts...) for the form. */
  async function signIn(email, password) {
    // The DEV and UAT apps sign in only on their own environment's server: the password isn't sent otherwise.
    await verifyServer()
    const before = await readSignIn()
    const answer = await api.post('/auth/device/login', {
      body: { email, password, deviceName: deviceName(userAgent) },
      quietUnauthorized: true,
    })
    generation += 1
    try {
      await keep(answer)
    } catch {
      access = null
      revokeQuietly(answer.refreshToken)
      throw new ApiError(KEEP_FAILED_MESSAGE, { status: 0 })
    }
    // The sign-in this phone had before (another person, or the same one again) ends on the server too.
    if (before) revokeQuietly(before.refreshToken)
    return answer.session
  }

  async function signOut() {
    generation += 1
    const signIn = await readSignIn().catch(() => null)
    // Forgotten here first, then the server is told (offline it can't be: it lets the tokens run out).
    await forget().catch(() => {})
    if (signIn) await revokeQuietly(signIn.refreshToken)
  }

  /** The live connection's address: a one-time ticket, since a WebSocket can't send the token. */
  async function liveAddress() {
    const { ticket } = await api.post('/auth/device/live-ticket', { signal: timeout() })
    const base = baseUrl ? new URL(baseUrl) : new URL(window.location.href)
    const scheme = base.protocol === 'https:' ? 'wss:' : 'ws:'
    return `${scheme}//${base.host}/api/live?ticket=${encodeURIComponent(ticket)}`
  }

  /**
   * Which sign-in the phone is on: changes with every sign-in and sign-out. Sending changes made
   * offline (offlineSync.js) stops when it changed, so no request goes with someone else's token.
   */
  const signInGeneration = () => generation

  return { accessToken, renew, hasSignIn, fetchSession, signIn, signOut, liveAddress, signInGeneration, verifyServer }
}

export const deviceSession = createDeviceSession({
  baseUrl: apiBaseUrl(),
  storage: loadSecureStorage,
  userAgent: typeof navigator === 'undefined' ? '' : navigator.userAgent,
  verifyServer: createServerCheck({ baseUrl: apiBaseUrl(), expected: ENVIRONMENT.name }),
})

/** Called once at start-up in the app, before the first request: requests and live updates use the tokens. */
export function useDeviceSignIn() {
  useTokenAuth({ baseUrl: apiBaseUrl(), accessToken: deviceSession.accessToken, renew: deviceSession.renew })
  useLiveAddress(deviceSession.liveAddress)
}
