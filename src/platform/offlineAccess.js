/*
 * Offline access in the Android app: opening DevFlow without the server, for someone who signed in
 * on this phone while online (Step 4 policy, approved 2026-11-10).
 *
 * - Kept after each online check of the session: who signed in on which server, when the server
 *   last confirmed it, and a snapshot of what they could see and do then (their session and
 *   permissions, the people and projects of the workspace). In the phone's secure storage
 *   (Android Keystore, AES-GCM: unreadable and tamper-evident outside this app), never in the
 *   local database or localStorage. No password, no tokens.
 * - Works for 7 days after the server last confirmed the session. Not extended offline: only an
 *   online check renews it. A clock set back before the last use counts as expired.
 * - Opens only after the phone's own lock (fingerprint, face, PIN, pattern or password:
 *   deviceLock.js). A phone without a screen lock gets no offline access.
 * - It is the last thing the server said, not the server's permission: the server decides again
 *   on every request once the phone is back online. Nothing here talks to the server.
 *
 * Signing out, or the server ending the sign-in, removes it. Once expired it can't open anything;
 * only who it was for is kept, so the sign-in page can say why.
 */
import { DeviceLockError, LOCK_FAILURES } from './deviceLock.js'

const KEY = 'offlineAccess'
const FORMAT = 1
export const OFFLINE_ACCESS_DAYS = 7
export const OFFLINE_ACCESS_MS = OFFLINE_ACCESS_DAYS * 24 * 60 * 60 * 1000
/** How far the phone's clock may have moved back since the last use before it counts as tampering. */
const CLOCK_SLACK_MS = 5 * 60 * 1000

/** Why offline access isn't available. */
export const OFFLINE_PROBLEMS = {
  NONE: 'none', // never signed in on this phone (or signed out): the first sign-in needs the internet
  EXPIRED: 'expired', // more than 7 days since the server last confirmed it
  NO_LOCK: LOCK_FAILURES.NO_LOCK,
  CANCELLED: LOCK_FAILURES.CANCELLED,
  FAILED: LOCK_FAILURES.FAILED,
}

export class OfflineAccessError extends Error {
  constructor(problem) {
    super(`Offline access unavailable: ${problem}`)
    this.name = 'OfflineAccessError'
    this.problem = problem
  }
}

const isText = (value) => typeof value === 'string' && value.length > 0
const isTime = (value) => Number.isFinite(value) && value > 0
const isPlainObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/**
 * Only what the app's screens need offline: the session as the server sent it, the people of the
 * workspace without their emails, the projects' members and roles, and the person's permissions in each.
 */
export function snapshotOf({ session, users = [], projects = [], permissionsByProject = {}, workspaceName = null }) {
  return {
    session: { authenticated: true, user: session.user, permissions: [...(session.permissions ?? [])] },
    users: users.map(({ id, name, initials, title, avatarColor, role, active, removed, canWork }) => ({
      id, name, initials, title, avatarColor, role, active, removed, canWork,
    })),
    projects: projects.map(({ id, key, name, color, memberIds, memberRoles, memberRestrictions }) => ({
      id, key, name, color, memberIds, memberRoles, memberRestrictions,
    })),
    permissionsByProject: Object.fromEntries(
      Object.entries(permissionsByProject).map(([projectId, keys]) => [projectId, [...keys]]),
    ),
    workspaceName,
  }
}

function isSnapshot(snapshot, userId) {
  return (
    isPlainObject(snapshot) &&
    snapshot.session?.authenticated === true &&
    snapshot.session.user?.id === userId &&
    Array.isArray(snapshot.session.permissions) &&
    Array.isArray(snapshot.users) &&
    Array.isArray(snapshot.projects) &&
    isPlainObject(snapshot.permissionsByProject)
  )
}

/**
 * @param {Object} options
 * @param {string} options.server  the API's address: offline access is for this server only
 * @param {() => Promise<{ getItem: Function, setItem: Function, removeItem: Function }>} options.storage
 * @param {{ isSecure: () => Promise<boolean>, verify: () => Promise<void> }} options.deviceLock
 * @param {() => number} [options.now]
 */
export function createOfflineAccess({ server, storage, deviceLock, now = Date.now }) {
  async function remove() {
    const store = await storage()
    await store.removeItem(KEY).catch(() => {})
  }

  async function write(entry) {
    const store = await storage()
    await store.setItem(KEY, JSON.stringify(entry))
  }

  /** The kept entry, checked; a damaged, foreign or unreadable one is removed (null). */
  async function read() {
    const store = await storage()
    let raw
    try {
      raw = await store.getItem(KEY)
    } catch {
      raw = undefined // the Keystore can't read it any more (e.g. restored onto another phone)
    }
    if (raw === null) return null
    try {
      const entry = JSON.parse(raw)
      if (entry?.format === FORMAT && entry.server === server && isText(entry.userId)) {
        if (entry.expired === true) return { format: FORMAT, server, userId: entry.userId, expired: true }
        if (entry.noLock === true) return { format: FORMAT, server, userId: entry.userId, noLock: true }
        const valid =
          isTime(entry.verifiedAt) &&
          isTime(entry.lastUsedAt) &&
          entry.expiresAt === entry.verifiedAt + OFFLINE_ACCESS_MS &&
          isSnapshot(entry.snapshot, entry.userId)
        if (valid) return entry
      }
    } catch {
      // damaged
    }
    await remove()
    return null
  }

  function hasRunOut(entry, time) {
    return time >= entry.expiresAt || time < entry.lastUsedAt - CLOCK_SLACK_MS || time < entry.verifiedAt - CLOCK_SLACK_MS
  }

  /** Expired: keep only whose it was (for the sign-in page's message), never the snapshot. */
  async function markExpired(entry) {
    await write({ format: FORMAT, server, userId: entry.userId, expired: true }).catch(() => remove())
  }

  /**
   * After the server confirmed the session (at `verifiedAt`): keeps offline access for 7 days from
   * then, with this snapshot. Returns false on a phone without a screen lock: then only who signed
   * in is kept, so the sign-in page can say a screen lock is needed.
   */
  async function remember({ verifiedAt, ...state }) {
    if (!isTime(verifiedAt)) throw new TypeError('verifiedAt must be a time')
    const snapshot = snapshotOf(state)
    const userId = snapshot.session.user?.id
    if (!isText(userId)) throw new TypeError('The session has no user')
    if (!(await deviceLock.isSecure())) {
      await write({ format: FORMAT, server, userId, noLock: true }).catch(() => remove())
      return false
    }
    await write({
      format: FORMAT,
      server,
      userId,
      verifiedAt,
      expiresAt: verifiedAt + OFFLINE_ACCESS_MS,
      lastUsedAt: Math.max(now(), verifiedAt),
      snapshot,
    })
    return true
  }

  /**
   * Whether offline access could open now, without asking for the phone's lock:
   * { state: 'available' | 'expired' | 'no-lock' | 'none', userId?, verifiedAt?, expiresAt? }
   */
  async function status() {
    const entry = await read()
    if (!entry) return { state: OFFLINE_PROBLEMS.NONE }
    if (entry.noLock) return { state: OFFLINE_PROBLEMS.NO_LOCK, userId: entry.userId }
    if (entry.expired) return { state: OFFLINE_PROBLEMS.EXPIRED, userId: entry.userId }
    if (hasRunOut(entry, now())) {
      await markExpired(entry)
      return { state: OFFLINE_PROBLEMS.EXPIRED, userId: entry.userId }
    }
    return { state: 'available', userId: entry.userId, verifiedAt: entry.verifiedAt, expiresAt: entry.expiresAt }
  }

  /**
   * Opens offline access: asks for the phone's lock, then returns
   * { snapshot, verifiedAt, expiresAt }. Throws an OfflineAccessError (`problem`) otherwise.
   */
  async function unlock() {
    const before = await status()
    if (before.state !== 'available') throw new OfflineAccessError(before.state)
    try {
      await deviceLock.verify()
    } catch (error) {
      throw new OfflineAccessError(error instanceof DeviceLockError ? error.reason : OFFLINE_PROBLEMS.FAILED)
    }
    // Read again: the prompt may have stayed open past the end, or the entry changed meanwhile.
    const entry = await read()
    if (!entry || entry.expired || entry.noLock || entry.userId !== before.userId) {
      throw new OfflineAccessError(OFFLINE_PROBLEMS.NONE)
    }
    if (hasRunOut(entry, now())) {
      await markExpired(entry)
      throw new OfflineAccessError(OFFLINE_PROBLEMS.EXPIRED)
    }
    await touch(entry)
    return { snapshot: entry.snapshot, verifiedAt: entry.verifiedAt, expiresAt: entry.expiresAt }
  }

  /** Records the latest use, so setting the clock back later can't stretch the 7 days. */
  async function touch(entry) {
    const time = now()
    if (time > entry.lastUsedAt) await write({ ...entry, lastUsedAt: time }).catch(() => {})
  }

  /** While offline: still valid? Records the use; false once it ran out (then marked expired). */
  async function stillValid() {
    const entry = await read()
    if (!entry || entry.expired || entry.noLock) return false
    if (hasRunOut(entry, now())) {
      await markExpired(entry)
      return false
    }
    await touch(entry)
    return true
  }

  /** Signing out, or the server ended the sign-in: no offline access any more. */
  async function forget() {
    await remove()
  }

  return { remember, status, unlock, stillValid, forget }
}
