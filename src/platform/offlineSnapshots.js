/*
 * Android app: keeps offline access (offlineAccess.js) up to date while online. Each time the
 * server confirms the session and sends the workspace (or it changes: permissions, projects,
 * people), the snapshot is written again, a second later at most once. Only data the server sent
 * for the person signed in counts: never the offline snapshot itself, nor a previous person's
 * workspace. Its date is the older of the two confirmations (session, workspace), so permissions
 * that weren't loaded again never get a fresh 7 days. Offline, nothing is written: only the server
 * renews offline access.
 *
 * `afterRemember` (optional) runs once each renewal is done: the Meetings kept ahead of time
 * (meetingPrefetch.js), after the cleanup of what the person no longer sees.
 */
import { watch } from 'vue'
import { rememberOffline } from '@/services/authService.js'

const WRITE_DELAY_MS = 1000

/** The snapshot to keep now, or null when there's nothing the server just confirmed for this person. */
export function offlineStateOf(auth, workspace) {
  const ready =
    auth.isSignedIn &&
    auth.mode === 'online' &&
    !auth.signingOut &&
    auth.lastVerifiedAt > 0 &&
    workspace.status === 'ready' &&
    workspace.loadedAt > 0 &&
    workspace.loadedFor === auth.user?.id
  if (!ready) return null
  return {
    verifiedAt: Math.min(auth.lastVerifiedAt, workspace.loadedAt),
    session: { user: auth.user, permissions: auth.permissions },
    users: workspace.users,
    projects: workspace.projects,
    permissionsByProject: workspace.permissionsByProject,
    workspaceName: workspace.settings?.name ?? null,
  }
}

export function keepOfflineAccessUpToDate(
  auth,
  workspace,
  { delayMs = WRITE_DELAY_MS, remember = rememberOffline, afterRemember = null } = {},
) {
  let timer = null
  watch(
    () => [
      auth.lastVerifiedAt,
      auth.mode,
      auth.user,
      auth.permissions,
      auth.signingOut,
      workspace.status,
      workspace.loadedAt,
      workspace.loadedFor,
      workspace.users,
      workspace.projects,
      workspace.permissionsByProject,
      workspace.settings?.name,
    ],
    () => {
      clearTimeout(timer)
      if (!offlineStateOf(auth, workspace)) return
      timer = setTimeout(() => {
        const state = offlineStateOf(auth, workspace) // checked again: signed out meanwhile?
        if (!state) return
        remember(state)
          .then(() => afterRemember?.())
          .catch((error) => console.warn('Offline access not renewed:', error?.message ?? error))
      }, delayMs)
    },
  )
}
