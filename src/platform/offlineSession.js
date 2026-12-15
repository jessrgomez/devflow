/*
 * The Android app's offline access and local data around signing in and out (Step 4 policy).
 * Imported only in the app (authService.js, offlineSnapshots.js), never in a browser.
 *
 * - Signing in: a different person's offline access, and everyone else's local data, are removed
 *   (forgetOtherUsers), so nothing of the previous person shows.
 * - After each online check: offline access is renewed with what the server just said
 *   (offlineAccess.js), and local data of projects the person can no longer see is removed (Meetings
 *   too: only of projects with meetings.view, and only when the permissions sent can be read).
 * - Signing out: offline access and all local data on the phone are removed.
 * - The server ended the sign-in (signed out elsewhere, password changed, deactivated...): offline
 *   access is removed; local data stays encrypted and unreachable until this person signs in
 *   online again (another person signing in removes it).
 */
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { BUG_LIST_SYNC } from '@/offline/bugChanges.js'
import { meetingProjectIdsOf } from '@/offline/meetingSnapshots.js'
import { QA_SYNC } from '@/offline/qaChanges.js'
import { LocalDatabaseError } from '@/offline/database.js'
import { localDatabase } from '@/offline/localDatabase.js'
import { clearAllLocalData, createLocalRepository } from '@/offline/localRepository.js'
import { deviceLock } from './deviceLock.js'
import { createOfflineAccess } from './offlineAccess.js'
import { apiBaseUrl } from './platform.js'
import { loadSecureStorage } from './secureStorage.js'

/** The workspace that local data is kept under: the API's address. */
export const workspaceKey = () => apiBaseUrl() || window.location.origin

export const offlineAccess = createOfflineAccess({
  server: workspaceKey(),
  storage: loadSecureStorage,
  deviceLock,
})

const repositoryFor = (userId) => createLocalRepository(localDatabase, { workspace: workspaceKey(), userId })

/** Cleanup that must not stop signing in or out when the local database can't be opened. */
async function attempt(what, task) {
  try {
    return await task()
  } catch (error) {
    console.warn(`Local data: couldn't ${what}:`, error?.code ?? '', error?.message ?? error)
    return null
  }
}

// One step at a time, in order: a renewal that started before signing out can't bring offline
// access back after it. `ended`: signed out, or the server ended the sign-in, in this run of the
// app; nothing is renewed until someone signs in again.
let queue = Promise.resolve()
let ended = false
function inOrder(task) {
  const run = queue.then(task)
  queue = run.catch(() => {})
  return run
}

/**
 * Reads or writes `userId`'s local data (My Tasks: offlineTasks.js), in order with the steps here:
 * never after signing out or the server ending the sign-in (until someone signs in online again),
 * and never once `isCurrent()` says that person isn't the one signed in any more.
 */
export function withLocalData(userId, work, isCurrent = () => true) {
  return inOrder(async () => {
    if (ended || !isCurrent()) {
      throw new LocalDatabaseError('signed_out', 'You’re no longer signed in, so nothing was read or saved on this phone.')
    }
    return work(repositoryFor(userId))
  })
}

/**
 * How many changes of other people (or another server) wait on this phone, unsent: signing in as
 * `userId` deletes them (afterSignIn), so the sign-in page asks first (Step 8 policy).
 */
export function othersPendingCount(userId) {
  return inOrder(() => repositoryFor(userId).othersPendingCount())
}

/** After an online sign-in as `userId`: nothing of anyone else stays on the phone. */
export function afterSignIn(userId) {
  return inOrder(async () => {
    ended = false
    const { userId: before } = await offlineAccess.status().catch(() => ({ userId: null }))
    // Someone else's, or whose it is can't be read: removed (the next online check keeps a new one).
    if (before !== undefined && before !== userId) await attempt('remove offline access', () => offlineAccess.forget())
    await attempt('remove other people’s data', () => repositoryFor(userId).forgetOtherUsers())
  })
}

/** After signing out (online or not): no offline access, no local data. */
export function afterSignOut() {
  return inOrder(async () => {
    ended = true
    await attempt('remove offline access', () => offlineAccess.forget())
    await attempt('clear local data', () => clearAllLocalData(localDatabase))
  })
}

/** The server ended the sign-in: no offline access; the data stays hidden until this person signs in again. */
export function afterSessionEnded() {
  return inOrder(async () => {
    ended = true
    await attempt('remove offline access', () => offlineAccess.forget())
  })
}

/** While offline: whether offline access is still valid (in order: never rewritten after signing out). */
export function offlineStillValid() {
  return inOrder(async () => (ended ? false : offlineAccess.stillValid()))
}

/** After an online check: offline access renewed, and data of projects no longer visible removed. */
export function afterOnlineCheck({ verifiedAt, session, users, projects, permissionsByProject, workspaceName }) {
  return inOrder(async () => {
    if (ended) return
    await attempt('renew offline access', () =>
      offlineAccess.remember({ verifiedAt, session, users, projects, permissionsByProject, workspaceName }),
    )
    await attempt('remove data of projects you left', () =>
      repositoryFor(session.user.id).keepOnlyProjects(projects.map((project) => project.id)),
    )
    // Bugs only of the projects whose Issues & Bugs the person still sees (Step 6).
    const seesBugs = projects.filter((project) => permissionsByProject?.[project.id]?.includes(PROJECT_PERMISSIONS.VIEW_BUGS))
    await attempt('remove bugs you can no longer see', () =>
      repositoryFor(session.user.id).keepOnlyProjectsOf('bugs', seesBugs.map((project) => project.id), BUG_LIST_SYNC),
    )
    // QA data only of the projects whose QA Center the person still sees (Step 7).
    const seesQa = projects.filter((project) => permissionsByProject?.[project.id]?.includes(PROJECT_PERMISSIONS.VIEW_QA))
    for (const name of ['test_cases', 'test_results']) {
      await attempt('remove QA data you can no longer see', () =>
        repositoryFor(session.user.id).keepOnlyProjectsOf(name, seesQa.map((project) => project.id), QA_SYNC),
      )
    }
    // Meetings only of the projects whose Meetings the person still sees (Step 1A, Step 7). Only on an
    // answer that can be trusted: anything else (null) removes nothing; an empty list removes them all.
    const seesMeetings = meetingProjectIdsOf(projects, permissionsByProject)
    if (seesMeetings) {
      await attempt('remove meetings you can no longer see', () =>
        repositoryFor(session.user.id).keepOnlyMeetingProjects(seesMeetings),
      )
    } else {
      console.warn('Local data: kept the saved meetings as they are (the permissions couldn’t be read).')
    }
  })
}
