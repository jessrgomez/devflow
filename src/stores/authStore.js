/*
 * Who is signed in, and what their role lets them do. The session itself lives
 * on the server (an HttpOnly cookie the app can't read); this store only keeps
 * what GET /api/auth/session returned: the user and their permissions.
 */
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { PERMISSIONS, PROJECT_PERMISSIONS } from '@/constants/roles.js'
import * as authService from '@/services/authService.js'
import { canOpenTeamPage, hasPermission, readOnlyReason } from '@/utils/permissions.js'
import { useWorkspaceStore } from './workspaceStore.js'

export const useAuthStore = defineStore('auth', () => {
  const user = ref(null)
  const permissions = ref([])
  /** 'unknown' (not checked yet) | 'signed-out' | 'signed-in' */
  const status = ref('unknown')
  /** Set when the session couldn't be checked, e.g. the API isn't running. */
  const error = ref(null)
  let sessionCheck = null
  let lastCheckedAt = 0

  const isSignedIn = computed(() => status.value === 'signed-in')
  const isAdmin = computed(() => hasPermission(permissions.value, PERMISSIONS.MANAGE_USERS))

  function applySession(session) {
    if (session?.authenticated) {
      user.value = session.user
      permissions.value = session.permissions
      status.value = 'signed-in'
    } else {
      user.value = null
      permissions.value = []
      status.value = 'signed-out'
    }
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
    const isFresh = status.value !== 'unknown' && Date.now() - lastCheckedAt < maxAgeMs
    if (isFresh) return Promise.resolve()
    if (!sessionCheck) {
      const isFirstCheck = status.value === 'unknown'
      sessionCheck = authService
        .fetchSession()
        .then((session) => {
          error.value = null
          applySession(session)
        })
        .catch((err) => {
          // First check: treat as signed out; the sign-in page explains the server can't be reached.
          // A later re-check that fails (e.g. the network blipped) keeps the session as it was.
          error.value = err
          if (isFirstCheck) applySession(null)
        })
        .finally(() => {
          lastCheckedAt = Date.now()
          sessionCheck = null
        })
    }
    return sessionCheck
  }

  /** Re-reads the session, e.g. after an admin changed their own role. */
  async function refreshSession() {
    applySession(await authService.fetchSession())
    lastCheckedAt = Date.now()
  }

  /** Throws an ApiError (wrong password, too many attempts...) for the form to show. */
  async function signIn(email, password) {
    const session = await authService.signIn(email.trim(), password)
    error.value = null
    applySession(session)
    lastCheckedAt = Date.now()
  }

  /**
   * Ends the session on the server, then reloads the app on the sign-in page so
   * nothing from this person's session stays in memory (stores, live connection).
   */
  async function signOut() {
    await authService.signOut()
    window.location.assign('/login?reason=signed-out')
  }

  async function changePassword(currentPassword, newPassword) {
    await authService.changePassword(currentPassword, newPassword)
  }

  /** The API answered 401: the session ended (timed out, deactivated, password changed elsewhere). */
  function markSessionEnded() {
    applySession(null)
  }

  function can(permission) {
    return hasPermission(permissions.value, permission)
  }

  /** Tasks, bugs and comments in the project (the API's tasks.update permission there). */
  function canWorkIn(project) {
    return useWorkspaceStore().can(project, PROJECT_PERMISSIONS.EDIT_TASKS)
  }

  function canManageMembersOf(project) {
    return useWorkspaceStore().can(project, PROJECT_PERMISSIONS.MANAGE_MEMBERS)
  }

  /** Any permission in a project (PROJECT_PERMISSIONS), as the API calculated it. */
  function canIn(project, permission) {
    return useWorkspaceStore().can(project, permission)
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
    isSignedIn,
    isAdmin,
    ensureSessionChecked,
    refreshSession,
    signIn,
    signOut,
    changePassword,
    markSessionEnded,
    can,
    canWorkIn,
    canManageMembersOf,
    canIn,
    canOpenTeam,
    whyReadOnly,
  }
})
