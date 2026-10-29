/*
 * Notifications for the signed-in user (across all projects). The API creates
 * them when someone is mentioned, a ticket discussion gets a reply or a task is
 * assigned, and pushes new ones live ("notification.created", see liveService.js).
 *   fetchNotifications()        -> GET   /api/notifications   (newest first, actor embedded)
 *   markNotificationsRead(ids)  -> PATCH /api/notifications   { ids, read: true }
 */
import { api } from './http.js'

export function fetchNotifications() {
  return api.get('/notifications')
}

/** Resolves with { ids } of the notifications that changed. */
export function markNotificationsRead(ids) {
  return api.patch('/notifications', { body: { ids, read: true } })
}
