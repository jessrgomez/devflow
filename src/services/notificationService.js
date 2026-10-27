/*
 * Notifications for the signed-in user (across all projects).
 *
 * NOW: backed by the in-memory mock database (src/mocks). There is no backend yet,
 * so "mark as read" only changes in-memory state and resets on reload.
 * PHASE 5: fetchNotifications() -> GET /api/notifications, and marking
 * as read becomes PATCH /api/notifications/{id} (or a bulk endpoint).
 */
import { mockResponse } from '@/mocks/mockHelpers.js'
import { mockDb } from '@/mocks/mockDatabase.js'

export function fetchNotifications() {
  return mockResponse(() =>
    mockDb.notifications
      .map((notification) => ({
        ...notification,
        // The planned API embeds the actor so the menu doesn't need a second lookup.
        actor: mockDb.users.find((user) => user.id === notification.actorId) ?? null,
      }))
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt)),
  )
}
