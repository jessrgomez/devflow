/*
 * Who is signed in, and what their role lets them do. The session itself lives
 * on the server (an HttpOnly cookie the app can't read); this store only keeps
 * what GET /api/auth/session returned: the user and their permissions.
 *
 * Android app only: when the server can't be reached, someone who signed in on the phone before
 * can open DevFlow offline (platform/offlineAccess.js), after the phone's own lock, for up to 7 days
 * after the server last confirmed their session. Offline, the user and permissions are the last
 * ones the server sent (a snapshot, never more); the server is asked again in the background, and
 * decides once it answers. A browser is always online here.
 *
 * authState (Step 4):
 *   AUTHENTICATION_CHECKING  not checked yet
 *   ONLINE_AUTHENTICATED     signed in, confirmed by the server
 *   OFFLINE_AUTHENTICATED    signed in from the phone's offline access (Android app)
 *   SESSION_EXPIRED          offline access ran out: sign in online again (Android app)
 *   UNAUTHENTICATED          signed out
 */
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { PERMISSIONS, PROJECT_PERMISSIONS, getPermissionLabel } from '@/constants/roles.js'
import * as authService from '@/services/authService.js'
import { getModule } from '@/constants/modules.js'
import {
  canOpenModule as canOpenModuleFor,
  canOpenModuleIn as canOpenModuleInFor,
  canOpenTeamPage,
  canWorkInProject,
  hasPermission,
  readOnlyReason,
  restrictionsOf,
} from '@/utils/permissions.js'
import { isNativeApp } from '@/platform/platform.js'
import { ApiError, UNREACHABLE_MESSAGE } from '@/services/http.js'
import { useWorkspaceStore } from './workspaceStore.js'

export const AUTH_STATES = {
  CHECKING: 'AUTHENTICATION_CHECKING',
  ONLINE: 'ONLINE_AUTHENTICATED',
  OFFLINE: 'OFFLINE_AUTHENTICATED',
  EXPIRED: 'SESSION_EXPIRED',
  SIGNED_OUT: 'UNAUTHENTICATED',
}

/**
 * How DevFlow is connected, for the app's indicator (Android Step 9). Worked out from what this
 * store already knows (the session, offline mode) and the phone's own network status:
 *   online                   the server answered and the person is signed in
 *   offline                  no network on the phone (offline mode)
 *   backend_unavailable      the phone has a network, but DevFlow's server doesn't answer (offline mode)
 *   checking                 being checked (start-up, Reconnect, the network just changed)
 *   authentication_required  the server answered, but the person has to sign in (again)
 * A 401, 403 or 409 is never "offline": only no answer or a 5xx from the session check is.
 * Online, a session check that got no answer without offline access opening (e.g. a phone with no screen
 * lock) says offline or backend_unavailable too, never "checking" for ever (Step 9 review, 2026-12-11).
 */
export const CONNECTION = {
  ONLINE: 'online',
  OFFLINE: 'offline',
  BACKEND_UNAVAILABLE: 'backend_unavailable',
  CHECKING: 'checking',
  AUTHENTICATION_REQUIRED: 'authentication_required',
}

/** Offline, how often the server is asked again (and the 7 days checked). */
const OFFLINE_RECHECK_MS = 60_000
/** The phone's network going away while online: the server is asked again, at most this often. */
const NETWORK_RECHECK_MS = 10_000
/** setTimeout's longest delay. */
const MAX_TIMEOUT_MS = 2 ** 31 - 1

/** GET /api/auth/session's answer, and not something else that came back with a 200. */
const isSessionAnswer = (session) =>
  session !== null && typeof session === 'object' && typeof session.authenticated === 'boolean'

export const useAuthStore = defineStore('auth', () => {
  const user = ref(null)
  const permissions = ref([])
  /** 'unknown' (not checked yet) | 'signed-out' | 'signed-in' */
  const status = ref('unknown')
  /** Set when the session couldn't be checked, e.g. the API isn't running. */
  const error = ref(null)
  let sessionCheck = null
  let lastCheckedAt = 0

  /** 'online' | 'offline' (Android app: signed in from offline access, the server not reached). */
  const mode = ref('online')
  /** Android app: why offline access didn't open ('none', 'expired', 'no-lock', 'cancelled', 'failed'), or null. */
  const offlineProblem = ref(null)
  /** Offline: when the server last confirmed the session, and when offline access runs out (ms). */
  const offlineVerifiedAt = ref(null)
  const offlineExpiresAt = ref(null)
  /** When the server last confirmed the session (ms), for renewing offline access. */
  const lastVerifiedAt = ref(0)
  /** Offline: asking the server again right now. */
  const revalidating = ref(false)
  /** Signing out: nothing may renew offline access any more. */
  const signingOut = ref(false)
  let offlineTimer = null
  let expiryTimer = null
  let revalidation = null
  let sessionEndedHandler = null

  const isSignedIn = computed(() => status.value === 'signed-in')
  const isOffline = computed(() => isSignedIn.value && mode.value === 'offline')

  // ---------- Connection (Android Step 9) ----------
  /** The phone's own network status (navigator.onLine and its online/offline events). */
  const networkOnline = ref(typeof navigator === 'undefined' || navigator.onLine !== false)
  /** Online mode, and the last session check got no answer (offline access didn't open): not connected. */
  const serverUnreachable = ref(false)
  let lastNetworkCheck = 0
  const connection = computed(() => {
    if (status.value === 'unknown' || revalidating.value) return CONNECTION.CHECKING
    if (!isSignedIn.value) return CONNECTION.AUTHENTICATION_REQUIRED
    if (mode.value === 'offline') return networkOnline.value ? CONNECTION.BACKEND_UNAVAILABLE : CONNECTION.OFFLINE
    // Online, but the last check got no answer, and offline access didn't open: say so, not "checking".
    if (serverUnreachable.value) return networkOnline.value ? CONNECTION.BACKEND_UNAVAILABLE : CONNECTION.OFFLINE
    // Online, and the network just went away: checked right away (never shown as offline before the server stops answering).
    return networkOnline.value ? CONNECTION.ONLINE : CONNECTION.CHECKING
  })
  if (isNativeApp() && typeof window !== 'undefined' && window.addEventListener) {
    window.addEventListener('online', () => {
      networkOnline.value = true
      // Online mode, the server last unreached: ask it again now that there's a network (offline mode
      // asks by itself: enterOffline). The same 10 s limit as going offline.
      if (isSignedIn.value && !isOffline.value && serverUnreachable.value && Date.now() - lastNetworkCheck >= NETWORK_RECHECK_MS) {
        lastNetworkCheck = Date.now()
        ensureSessionChecked({ maxAgeMs: 0 })
      }
    })
    window.addEventListener('offline', () => {
      networkOnline.value = false
      // Online until now: ask the server (rate-limited), so offline mode starts when it really doesn't answer.
      if (isSignedIn.value && !isOffline.value && Date.now() - lastNetworkCheck >= NETWORK_RECHECK_MS) {
        lastNetworkCheck = Date.now()
        ensureSessionChecked({ maxAgeMs: 0 })
      }
    })
  }
  const isAdmin = computed(() => hasPermission(permissions.value, PERMISSIONS.MANAGE_USERS))
  const authState = computed(() => {
    if (status.value === 'unknown') return AUTH_STATES.CHECKING
    if (status.value === 'signed-in') return mode.value === 'offline' ? AUTH_STATES.OFFLINE : AUTH_STATES.ONLINE
    return offlineProblem.value === 'expired' ? AUTH_STATES.EXPIRED : AUTH_STATES.SIGNED_OUT
  })

  function applySession(session) {
    const before = user.value?.id ?? null
    if (session?.authenticated) {
      user.value = session.user
      permissions.value = session.permissions
      status.value = 'signed-in'
    } else {
      user.value = null
      permissions.value = []
      status.value = 'signed-out'
    }
    // Signed out, or someone else now: nothing of the previous person's workspace stays in memory.
    if (before && before !== (user.value?.id ?? null)) useWorkspaceStore().reset()
  }

  /**
   * Checks the session before the first page, and again on later navigations
   * once the last check is older than `maxAgeMs`. A session that ended
   * (deactivated, password changed elsewhere, timed out) is usually noticed
   * first by an API call (401) or the live connection closing; this re-check
   * covers the moments in between, e.g. while the live connection is down.
   * `maxAgeMs: 0` always asks the server.
   */
  function ensureSessionChecked({ maxAgeMs = Infinity } = {}) {
    if (isOffline.value) {
      // Offline: never hold a page up waiting for the server; ask it again in the background.
      if (offlineRanOut()) endSession('offline-expired')
      else if (Date.now() - lastCheckedAt >= Math.min(maxAgeMs, OFFLINE_RECHECK_MS)) revalidate()
      return Promise.resolve()
    }
    const isFresh = status.value !== 'unknown' && Date.now() - lastCheckedAt < maxAgeMs
    if (isFresh) return Promise.resolve()
    if (!sessionCheck) {
      const isFirstCheck = status.value === 'unknown'
      sessionCheck = authService
        .fetchSession()
        .then((session) => {
          // The app: an answer that isn't a session (a captive portal's page) is no answer.
          if (isNativeApp() && !isSessionAnswer(session)) throw new ApiError(UNREACHABLE_MESSAGE, { status: 0 })
          error.value = null
          applySession(session)
          if (session?.authenticated) verified()
          // The server says signed out: offline access goes too (Android app).
          else authService.forgetOffline().catch(() => {})
        })
        .catch((err) => {
          error.value = err
          // Android app, server not reached: offline access, if this phone has it.
          if (isNativeApp() && authService.isUnreachable(err)) {
            return (status.value === 'signed-in' ? continueOffline() : openOffline()).then(() => {
              // Still online mode and signed in (no offline access): not connected, said as such.
              if (isSignedIn.value && !isOffline.value) serverUnreachable.value = true
            })
          }
          // First check: treat as signed out; the sign-in page explains the server can't be reached.
          // A later re-check that fails (e.g. the network blipped) keeps the session as it was.
          if (isFirstCheck) applySession(null)
        })
        .finally(() => {
          lastCheckedAt = Date.now()
          sessionCheck = null
        })
    }
    return sessionCheck
  }

  function verified() {
    serverUnreachable.value = false
    lastVerifiedAt.value = Date.now()
    networkOnline.value = true // the server answered: whatever the phone said, the network works
  }

  // ---------- Offline (Android app) ----------

  /**
   * Opens offline access at start-up (or from the sign-in page): asks for the phone's lock, then
   * signs in with the last snapshot. Otherwise stays signed out, with the reason in offlineProblem.
   */
  async function openOffline() {
    try {
      const { snapshot, verifiedAt, expiresAt } = await authService.unlockOffline()
      applySession(snapshot.session)
      useWorkspaceStore().applySnapshot(snapshot)
      offlineProblem.value = null
      error.value = null
      enterOffline(verifiedAt, expiresAt)
    } catch (err) {
      applySession(null)
      offlineProblem.value = err?.problem ?? 'failed'
    }
  }

  /**
   * Signed in already, and the server stopped answering: carry on offline if this phone may (no
   * new lock prompt: the same person is still in the app). Offline access that ran out ends the
   * session here too; without any (no screen lock), the app stays as it was, as before Step 4.
   */
  async function continueOffline() {
    const access = await authService.offlineStatus().catch(() => null)
    if (status.value !== 'signed-in' || isOffline.value) return
    if (access?.state === 'available' && access.userId === user.value?.id) enterOffline(access.verifiedAt, access.expiresAt)
    else if (access?.state === 'expired') endSession('offline-expired')
  }

  function offlineRanOut() {
    return isOffline.value && offlineExpiresAt.value !== null && Date.now() >= offlineExpiresAt.value
  }

  function enterOffline(verifiedAt, expiresAt) {
    mode.value = 'offline'
    offlineVerifiedAt.value = verifiedAt
    offlineExpiresAt.value = expiresAt
    lastCheckedAt = Date.now()
    stopOfflineChecks()
    offlineTimer = setInterval(revalidate, OFFLINE_RECHECK_MS)
    // Ends right when the 7 days do (the minute's checks also catch a clock moved forward).
    expiryTimer = setTimeout(() => {
      if (offlineRanOut()) endSession('offline-expired')
    }, Math.min(Math.max(expiresAt - Date.now(), 0) + 1000, MAX_TIMEOUT_MS))
    window.addEventListener('online', revalidate)
  }

  /** No more background checks (signing out keeps the offline mode until the page reloads). */
  function stopOfflineChecks() {
    clearInterval(offlineTimer)
    clearTimeout(expiryTimer)
    offlineTimer = null
    expiryTimer = null
    window.removeEventListener?.('online', revalidate)
  }

  function leaveOffline() {
    stopOfflineChecks()
    mode.value = 'online'
    offlineVerifiedAt.value = null
    offlineExpiresAt.value = null
  }

  /**
   * Offline: asks the server again. It answers: back online, with what it says now (the workspace
   * is loaded again: permissions, projects). It ended the sign-in: signed out. No answer: still
   * offline, unless the 7 days ran out.
   */
  function revalidate() {
    if (!isOffline.value || signingOut.value) return Promise.resolve()
    if (offlineRanOut()) {
      endSession('offline-expired')
      return Promise.resolve()
    }
    revalidation ??= (async () => {
      revalidating.value = true
      try {
        let session
        try {
          session = await authService.fetchSession()
          if (!isSessionAnswer(session)) throw new ApiError(UNREACHABLE_MESSAGE, { status: 0 })
        } catch (err) {
          if (!isOffline.value || signingOut.value) return
          if (!(await authService.offlineStillValid().catch(() => false))) {
            if (isOffline.value && !signingOut.value) endSession('offline-expired')
          } else if (!authService.isUnreachable(err)) {
            error.value = err
          }
          return
        }
        if (!isOffline.value || signingOut.value) return // signed out meanwhile
        error.value = null
        if (!session.authenticated || session.user?.id !== user.value?.id) {
          endSession('expired')
          authService.forgetOffline().catch(() => {})
          return
        }
        leaveOffline()
        applySession(session)
        verified()
        // What the server says now; offline access is renewed once this arrives (offlineSnapshots.js).
        const workspace = useWorkspaceStore()
        workspace.refreshWorkspace()
        workspace.loadSettings()
      } finally {
        lastCheckedAt = Date.now()
        revalidating.value = false
        revalidation = null
      }
    })()
    return revalidation
  }

  /** Signed out while the app is open: 'expired' (the server ended it) or 'offline-expired'. */
  function endSession(reason) {
    leaveOffline()
    applySession(null)
    offlineProblem.value = reason === 'offline-expired' ? 'expired' : null
    sessionEndedHandler?.(reason)
  }

  /** What to do when the session ends while a page is open (main.js shows the sign-in page). */
  function onSessionEnded(handler) {
    sessionEndedHandler = handler
  }

  /** Re-reads the session, e.g. after an admin changed their own role. */
  async function refreshSession() {
    applySession(await authService.fetchSession())
    lastCheckedAt = Date.now()
    if (isSignedIn.value) verified()
  }

  /** Throws an ApiError (wrong password, too many attempts...) for the form to show. */
  async function signIn(email, password, options = {}) {
    const session = await authService.signIn(email.trim(), password, options)
    error.value = null
    offlineProblem.value = null
    leaveOffline()
    applySession(session)
    lastCheckedAt = Date.now()
    verified()
  }

  /**
   * Ends the session on the server, then reloads the app on the sign-in page so
   * nothing from this person's session stays in memory (stores, live connection).
   * In the Android app, offline access and the phone's local data go too, even offline.
   */
  async function signOut() {
    signingOut.value = true
    stopOfflineChecks()
    await authService.signOut()
    window.location.assign('/login?reason=signed-out')
  }

  async function changePassword(currentPassword, newPassword) {
    await authService.changePassword(currentPassword, newPassword)
  }

  /** The API answered 401: the session ended (timed out, deactivated, password changed elsewhere). */
  function markSessionEnded() {
    leaveOffline()
    applySession(null)
    authService.forgetOffline().catch(() => {})
  }

  function can(permission) {
    return hasPermission(permissions.value, permission)
  }

  /** The project object, from an id or the project itself. */
  function projectOf(project) {
    if (!project) return null
    return typeof project === 'string' ? (useWorkspaceStore().projectsById[project] ?? null) : project
  }

  /**
   * Can the workspace role and membership change anything in the project (not a viewer, not an
   * outsider)? Each action then has its own permission (canIn), which restrictions can remove.
   */
  function canWorkIn(project) {
    return canWorkInProject(permissions.value, projectOf(project), user.value?.id)
  }

  /**
   * Why the person can't do this in the project, or '' if they can: a viewer or outsider, a
   * restriction on their membership, or `fallback` (their roles don't give it).
   */
  function whyNotIn(project, permission, fallback = 'Your project role doesn’t include this.') {
    const target = projectOf(project)
    if (canIn(target, permission)) return ''
    if (!canWorkIn(target)) return whyReadOnly()
    if (restrictionsOf(target, user.value?.id).includes(permission)) {
      return `“${getPermissionLabel(permission)}” is turned off for you in ${target.name}. Ask its Project Manager or Team Lead if you need it.`
    }
    return fallback
  }

  function canManageMembersOf(project) {
    return useWorkspaceStore().can(project, PROJECT_PERMISSIONS.MANAGE_MEMBERS)
  }

  /** Any permission in a project (PROJECT_PERMISSIONS), as the API calculated it. */
  function canIn(project, permission) {
    return useWorkspaceStore().can(project, permission)
  }

  /**
   * May the person open this module (a MODULES name or entry)? Sidebar, router guard and layout
   * all ask this, so the rule lives in one place (canOpenModule in utils/permissions.js).
   */
  function canOpenModule(module) {
    const workspace = useWorkspaceStore()
    return canOpenModuleFor(typeof module === 'string' ? getModule(module) : module, {
      permissions: permissions.value,
      permissionsByProject: workspace.permissionsByProject,
      workspaceLoaded: workspace.status === 'ready',
    })
  }

  /** May the person open this module for this project (its view key there, if it has one)? */
  function canOpenModuleIn(module, project) {
    const entry = typeof module === 'string' ? getModule(module) : module
    return canOpenModuleInFor(entry, useWorkspaceStore().permissionsByProject, project)
  }

  /** Team & roles: admins, and anyone who may change some project's members (once the workspace loaded). */
  function canOpenTeam() {
    return canOpenTeamPage(permissions.value, useWorkspaceStore().permissionsByProject)
  }

  function whyReadOnly() {
    return readOnlyReason(permissions.value)
  }

  return {
    user,
    permissions,
    status,
    error,
    mode,
    offlineProblem,
    offlineVerifiedAt,
    offlineExpiresAt,
    lastVerifiedAt,
    revalidating,
    signingOut,
    authState,
    connection,
    networkOnline,
    serverUnreachable,
    isSignedIn,
    isOffline,
    isAdmin,
    ensureSessionChecked,
    openOffline,
    revalidate,
    onSessionEnded,
    refreshSession,
    signIn,
    signOut,
    changePassword,
    markSessionEnded,
    can,
    canWorkIn,
    canManageMembersOf,
    canIn,
    whyNotIn,
    canOpenModule,
    canOpenModuleIn,
    canOpenTeam,
    whyReadOnly,
  }
})
