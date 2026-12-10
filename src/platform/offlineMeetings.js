/*
 * Android app: the Meetings pages on this phone, read-only (Step 1A). Imported only in the app
 * (composables/useMeetingCache.js), never in a browser.
 *
 * - Online: each answer of the Meetings pages, as the server sent it for the person signed in, is
 *   kept as a snapshot (offline/meetingSnapshots.js has the kinds; attachments lose their links:
 *   metadata only), replacing the one kept before.
 * - Offline: snapshots are read back. Nothing is ever changed or queued offline: Meetings are read-only
 *   on the phone, and every change needs the server.
 *
 * Everything runs through offlineSession.withLocalData: one step at a time, in order with signing in
 * and out, and never for someone who isn't signed in any more. `isCurrent` says whether `userId` is
 * still the person signed in when the step runs. Keeping is only ever asked with an answer the server
 * just sent, so a request that failed changes nothing kept.
 */
import { forKeeping } from '@/offline/meetingSnapshots.js'
import { withLocalData } from './offlineSession.js'

/**
 * Online: keeps one answer (`resource` for `scopeKey`, of `projectId`), as the phone keeps it
 * (forKeeping). Resolves to when it was kept.
 */
export function keepMeetingSnapshot(userId, { resource, scopeKey, projectId, payload }, isCurrent) {
  return withLocalData(
    userId,
    (local) => local.putMeetingSnapshot(resource, scopeKey, projectId, forKeeping(resource, payload)),
    isCurrent,
  )
}

/** Offline: one kept answer as { payload, projectId, cachedAt }, or null when none was kept. */
export function readMeetingSnapshot(userId, { resource, scopeKey }, isCurrent) {
  return withLocalData(userId, (local) => local.getMeetingSnapshot(resource, scopeKey), isCurrent)
}

/** Offline: the kept answers of one kind (optionally of one project), newest first. */
export function readMeetingSnapshots(userId, { resource, projectId }, isCurrent) {
  return withLocalData(userId, (local) => local.listMeetingSnapshots(resource, { projectId }), isCurrent)
}
