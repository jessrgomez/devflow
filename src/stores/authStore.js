/*
 * Who is signed in, and what their role lets them do. The session itself lives
 * on the server (an HttpOnly cookie the app can't read); this store only keeps
 * what GET /api/auth/session returned: the user and their permissions.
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
    whyNotIn,
    canOpenModule,
    canOpenModuleIn,
    canOpenTeam,
    whyReadOnly,
  }
})
