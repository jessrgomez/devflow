/*
 * Notifications for the signed-in user (across all projects).
 *
 * NOW: backed by the in-memory mock database (src/mocks), so read state lasts
 * until the page is reloaded. Notifications are created by the mock database
 * when someone is mentioned, a ticket discussion gets a reply or a task is assigned.
 * PHASE 8: replace each body with a REST call, keeping names and return shapes:
 *   fetchNotifications()          -> GET   /api/notifications
 *   markNotificationsRead(ids)    -> PATCH /api/notifications  { ids, read: true }
 * Real-time delivery of new notifications also arrives in Phase 8.
 */
import { mockResponse, mockWrite } from '@/mocks/mockHelpers.js'
import { markNotificationsRead as markReadInDb, mockDb } from '@/mocks/mockDatabase.js'
import { getMockCurrentUserId } from '@/mocks/users.js'

export function fetchNotifications() {
  return mockResponse(() =>
    mockDb.notifications
      .filter((notification) => notification.userId === getMockCurrentUserId())
      .map((notification) => ({
        ...notification,
        // The planned API embeds the actor so the menu doesn't need a second lookup.
        actor: mockDb.users.find((user) => user.id === notification.actorId) ?? null,
      }))
      .sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt)),
  )
}

/** Resolves with { ids } of the notifications that changed. */
export function markNotificationsRead(ids) {
  return mockWrite(() => markReadInDb(ids))
}
