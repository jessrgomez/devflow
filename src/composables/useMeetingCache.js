/*
 * The Meetings pages' data with the Android app's local copy, read-only (Step 1A).
 *
 *   const cache = useMeetingCache()
 *   const { data, cachedAt, fromCache } = await cache.read({
 *     resource: MEETING_RESOURCES.DECISIONS,
 *     scopeKey: snapshotKeys.project(projectId),
 *     projectId,
 *     fetch: () => fetchDecisions(projectId),
 *   })
 *
 * - In a browser: `fetch` is the answer, as before. Nothing is kept or read on the device.
 * - In the app, online: `fetch` is the answer; it's then kept on the phone in the background (a
 *   failure to keep it only logs). A request that fails keeps nothing, so what was kept before stays.
 *   When the server can't be reached at all (no answer, or a timeout), the copy kept is shown instead
 *   (fromCache, with `error`), if there is one; the server's refusals (403, 404, 409...) are thrown as
 *   they are, never hidden behind an old copy.
 * - In the app, offline: the copy kept, and no request at all. No copy: OFFLINE_NO_DATA, whose message
 *   says the page has to be opened online once. A copy of a project whose Meetings the person no longer
 *   sees (the permissions last confirmed online), or of no project, isn't shown (OFFLINE_NOT_ALLOWED).
 * - A copy kept 7 days ago or more (or at a time that can't be read, or ahead of the clock) is never
 *   shown, offline or when the server can't be reached: OFFLINE_EXPIRED (isSnapshotCurrent). Another
 *   person's copy is never read: every read and write is for the person signed in (withLocalData), and
 *   their copies are removed when someone else signs in.
 *
 * Only reading: changes to meetings, minutes, decisions, templates, files and workflow entries all go
 * to the server (the pages hide them offline, from Step 4 on). An answer from the phone is a read-only
 * copy (readOnlyCopy): every change flag in it (canManage, canEdit, canSubmit...) is false.
 *
 * Requests are numbered as they start: an answer is kept only if no answer of a later request for the
 * same thing (person, kind, scope) was kept already, so a slow, older answer never replaces a newer one.
 */
import { computed } from 'vue'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { isMeetingResource, isSnapshotCurrent, readOnlyCopy } from '@/offline/meetingSnapshots.js'
import { isNativeApp } from '@/platform/platform.js'
import { useAuthStore } from '@/stores/authStore.js'
import { ERROR_MESSAGES, logDiagnostic } from '@/utils/errorMessages.js'

export const MEETING_CACHE_ERRORS = Object.freeze({
  OFFLINE_NO_DATA: 'offline_no_data',
  OFFLINE_NOT_ALLOWED: 'offline_not_allowed',
  OFFLINE_EXPIRED: 'offline_expired',
})

export const OFFLINE_NO_DATA_MESSAGE =
  'No offline data is available for this yet. Connect to the server and open it once to keep it on this phone.'

export const OFFLINE_EXPIRED_MESSAGE =
  'What this phone saved is more than 7 days old, so it isn’t shown. Connect to the server to update it.'

/** An error the Meetings pages show as they are: code (MEETING_CACHE_ERRORS) and a message for people. */
export class MeetingCacheError extends Error {
  constructor(code, message, options) {
    super(message, options)
    this.name = 'MeetingCacheError'
    this.code = code
  }
}

// Loaded once, the first time it's needed (a failed load is tried again next time).
let nativeModule = null
function loadNative() {
  nativeModule ??= import('@/platform/offlineMeetings.js').catch((error) => {
    nativeModule = null
    throw error
  })
  return nativeModule
}

// Request numbers (in the order requests start) and, per person, kind and scope, the latest kept.
let lastRequest = 0
const lastKept = new Map()
const keptKey = (userId, { resource, scopeKey }) => `${userId}\u0000${resource}\u0000${scopeKey}`

/** The server couldn't be reached at all: no answer, or none in time (ApiError status 0 / timeout). */
export function isUnreachable(error) {
  return error?.status === 0 || error?.code === 'timeout'
}

function checkRequest({ resource, scopeKey }) {
  if (!isMeetingResource(resource)) throw new TypeError(`Not a kept Meetings answer: ${String(resource)}`)
  if (typeof scopeKey !== 'string' || !scopeKey.trim()) throw new TypeError('A Meetings answer needs its scope key.')
}

export function useMeetingCache() {
  const auth = useAuthStore()
  const enabled = isNativeApp()
  /** Read from the phone only, with no request (the app, offline). */
  const offline = computed(() => enabled && auth.isOffline)

  const signedInAs = (id) => () => auth.user?.id === id
  /** Whether the person may see this project's Meetings, as the server last said (offline too). */
  const seesMeetingsOf = (projectId) => Boolean(projectId) && auth.canIn(projectId, PROJECT_PERMISSIONS.VIEW_MEETINGS)

  async function readKept(userId, request) {
    let kept
    try {
      kept = await (await loadNative()).readMeetingSnapshot(userId, request, signedInAs(userId))
    } catch (error) {
      if (error?.code === 'signed_out') throw error
      logDiagnostic('Reading this phone’s saved Meetings', error)
      throw new Error(ERROR_MESSAGES.localLoadFailed, { cause: error })
    }
    if (kept && !seesMeetingsOf(kept.projectId)) {
      throw new MeetingCacheError(MEETING_CACHE_ERRORS.OFFLINE_NOT_ALLOWED, ERROR_MESSAGES.accessDenied)
    }
    if (kept && !isSnapshotCurrent(kept.cachedAt)) {
      throw new MeetingCacheError(MEETING_CACHE_ERRORS.OFFLINE_EXPIRED, OFFLINE_EXPIRED_MESSAGE)
    }
    return kept
  }

  /** The project an answer belongs to, or null when it can't be told (a malformed answer). */
  function projectOf(request, payload) {
    try {
      return typeof request.projectId === 'function' ? request.projectId(payload) : request.projectId
    } catch {
      return null
    }
  }

  function keepInBackground(userId, request, payload, number) {
    const projectId = projectOf(request, payload)
    // Not kept: no project to file it under, or Meetings turned off for the person there since.
    if (!seesMeetingsOf(projectId)) return
    // An answer of a later request was kept already: this older one would replace it, so it isn't kept.
    const key = keptKey(userId, request)
    if ((lastKept.get(key) ?? 0) > number) return
    lastKept.set(key, number)
    loadNative()
      .then((native) =>
        native.keepMeetingSnapshot(
          userId,
          { resource: request.resource, scopeKey: request.scopeKey, projectId, payload },
          signedInAs(userId),
        ),
      )
      .catch((error) => console.warn('Meetings: not kept on this phone:', error?.code ?? '', error?.message ?? error))
  }

  /**
   * One answer of the Meetings pages: { data, cachedAt, fromCache, error }.
   *
   * @param {object} request
   * @param {string} request.resource   a MEETING_RESOURCES kind
   * @param {string} request.scopeKey   snapshotKeys.…(…)
   * @param {string|function} request.projectId  the project it belongs to, or (answer) => its project
   *                                    (an answer about a meeting opened by its ID says its project)
   * @param {function} request.fetch    the API call (never called offline)
   * @param {boolean} [request.keep]    false: the answer isn't kept (it isn't the one the scope keeps,
   *                                    e.g. a filtered Decision Log); the copy kept is still the fallback
   */
  async function read(request) {
    checkRequest(request)
    if (!enabled) return { data: await request.fetch(), cachedAt: null, fromCache: false, error: null }
    const userId = auth.user?.id
    if (!userId) {
      // Nobody signed in: nothing of anyone is read or kept on the phone.
      if (auth.isOffline) throw new MeetingCacheError(MEETING_CACHE_ERRORS.OFFLINE_NO_DATA, OFFLINE_NO_DATA_MESSAGE)
      return { data: await request.fetch(), cachedAt: null, fromCache: false, error: null }
    }

    if (auth.isOffline) {
      const kept = await readKept(userId, request)
      if (!kept) throw new MeetingCacheError(MEETING_CACHE_ERRORS.OFFLINE_NO_DATA, OFFLINE_NO_DATA_MESSAGE)
      return { data: readOnlyCopy(kept.payload), cachedAt: kept.cachedAt, fromCache: true, error: null }
    }

    const number = ++lastRequest
    let data
    try {
      data = await request.fetch()
    } catch (error) {
      if (!isUnreachable(error)) throw error
      const kept = await readKept(userId, request).catch(() => null)
      if (!kept) throw error
      return { data: readOnlyCopy(kept.payload), cachedAt: kept.cachedAt, fromCache: true, error }
    }
    if (request.keep !== false) keepInBackground(userId, request, data, number)
    return { data, cachedAt: null, fromCache: false, error: null }
  }

  /**
   * Offline: every kept answer of one kind (optionally of one project) as [{ scopeKey, projectId,
   * payload, cachedAt }], newest first, leaving out projects whose Meetings the person no longer sees
   * and copies too old to show (e.g. the pages of Past meetings kept). In a browser, or online: []
   * (the pages ask the server).
   */
  async function readAllKept({ resource, projectId } = {}) {
    if (!isMeetingResource(resource)) throw new TypeError(`Not a kept Meetings answer: ${String(resource)}`)
    if (!offline.value) return []
    const userId = auth.user?.id
    if (!userId) return []
    let rows
    try {
      rows = await (await loadNative()).readMeetingSnapshots(userId, { resource, projectId }, signedInAs(userId))
    } catch (error) {
      if (error?.code === 'signed_out') throw error
      logDiagnostic('Reading this phone’s saved Meetings', error)
      throw new Error(ERROR_MESSAGES.localLoadFailed, { cause: error })
    }
    const now = Date.now()
    return rows
      .filter((row) => seesMeetingsOf(row.projectId) && isSnapshotCurrent(row.cachedAt, now))
      .map((row) => ({ ...row, payload: readOnlyCopy(row.payload) }))
  }

  return { enabled, offline, read, readAllKept }
}
