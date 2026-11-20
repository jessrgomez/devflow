/*
 * Sign-in and sessions. These talk to the real API (backend/) since Phase 7:
 * the backend checks passwords and keeps the session, the browser only holds
 * an HttpOnly session cookie it can't read.
 *
 *   fetchSession()                -> GET  /api/auth/session   { authenticated, user, permissions }
 *   signIn(email, password)       -> POST /api/auth/login     same shape
 *   signOut()                     -> POST /api/auth/logout    204
 *   changePassword(current, next) -> PUT  /api/auth/password  204
 *   signOutOtherDevices()         -> POST /api/auth/device/sign-out-others  { signedOut }
 *
 * The Android app signs in with tokens instead (platform/deviceSession.js): same answers, other
 * endpoints. It can also open offline, for someone who signed in on the phone before
 * (platform/offlineSession.js): the `offline` functions below, which do nothing in a browser.
 * Browsers never load that code.
 */
import { isNativeApp } from '@/platform/platform.js'
import { ApiError, api } from './http.js'

const device = () => import('@/platform/deviceSession.js').then((module) => module.deviceSession)
const offline = () => import('@/platform/offlineSession.js')

export async function fetchSession() {
  if (isNativeApp()) return (await device()).fetchSession()
  return api.get('/auth/session')
}

/**
 * Android app: someone else's changes saved on this phone haven't been sent, and signing in would
 * delete them. Nothing was deleted and the new sign-in was undone; sign in again with
 * `discardOthersChanges` to go ahead.
 */
export class UnsentChangesError extends Error {
  /** @param {number|null} count  null when the phone couldn't tell (there may be some) */
  constructor(count) {
    super(
      count === null
        ? 'DevFlow couldn’t check this phone for changes saved by someone else that haven’t been sent. Signing in deletes any.'
        : count === 1
          ? 'This phone has 1 change saved by someone else that hasn’t been sent to the server. Signing in deletes it.'
          : `This phone has ${count} changes saved by someone else that haven’t been sent to the server. Signing in deletes them.`,
    )
    this.name = 'UnsentChangesError'
    this.code = 'others_unsent_changes'
    this.count = count
  }
}

export async function signIn(email, password, { discardOthersChanges = false } = {}) {
  if (isNativeApp()) {
    const deviceSession = await device()
    const session = await deviceSession.signIn(email, password)
    const local = await offline()
    if (!discardOthersChanges) {
      // Couldn't be counted: there may be some, so ask too (never delete without asking).
      const others = await local.othersPendingCount(session.user.id).catch(() => null)
      if (others === null || others > 0) {
        await deviceSession.signOut().catch(() => {})
        throw new UnsentChangesError(others)
      }
    }
    await local.afterSignIn(session.user.id)
    return session
  }
  // A wrong password is a 401 too, but it isn't "your session ended".
  return api.post('/auth/login', { body: { email, password }, quietUnauthorized: true })
}

export async function signOut() {
  if (isNativeApp()) {
    // Everything on the phone goes at once (tokens, offline access, local data); telling the server
    // may take a while offline, and the app could be closed meanwhile.
    const [session, cleanup] = await Promise.allSettled([
      device().then((deviceSession) => deviceSession.signOut()),
      offline().then((module) => module.afterSignOut()),
    ])
    if (cleanup.status === 'rejected') throw cleanup.reason
    if (session.status === 'rejected') throw session.reason
    return
  }
  return api.post('/auth/logout')
}

export function changePassword(currentPassword, newPassword) {
  return api.put('/auth/password', { body: { currentPassword, newPassword } })
}

/** Signs out the person's phones (in the Android app: all but this one). */
export function signOutOtherDevices() {
  return api.post('/auth/device/sign-out-others')
}

/** The server couldn't be reached, or couldn't answer (offline, or the API is down). */
export function isUnreachable(error) {
  return error instanceof ApiError && (error.status === 0 || error.status >= 500)
}

/**
 * Android app: opens offline access after the phone's lock. Resolves to
 * { snapshot, verifiedAt, expiresAt }; rejects with an OfflineAccessError (`problem`).
 */
export async function unlockOffline() {
  if (!isNativeApp()) throw new Error('Offline access is for the Android app only.')
  return (await offline()).offlineAccess.unlock()
}

/** Android app: whether offline access could open now (without asking for the phone's lock). */
export async function offlineStatus() {
  if (!isNativeApp()) return { state: 'none' }
  return (await offline()).offlineAccess.status()
}

/** Android app, while offline: whether offline access is still within its 7 days. */
export async function offlineStillValid() {
  if (!isNativeApp()) return false
  return (await offline()).offlineStillValid()
}

/** Android app, after the server confirmed the session: renews offline access with what it said. */
export async function rememberOffline(state) {
  if (!isNativeApp()) return
  await (await offline()).afterOnlineCheck(state)
}

/** Android app: the server ended the sign-in, so offline access goes too. */
export async function forgetOffline() {
  if (!isNativeApp()) return
  await (await offline()).afterSessionEnded()
}
