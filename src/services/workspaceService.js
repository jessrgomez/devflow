/*
 * Workspace data: the signed-in user, everyone in the workspace, and the
 * projects the user can access.
 *
 * NOW: backed by the in-memory mock database (src/mocks). There is no backend yet.
 * PHASE 8: replace each function body with a REST call, keeping the
 * same name and return shape:
 *   fetchCurrentUser() -> GET /api/me
 *   fetchUsers()       -> GET /api/users
 *   fetchProjects()    -> GET /api/projects
 */
import { mockResponse } from '@/mocks/mockHelpers.js'
import { mockDb } from '@/mocks/mockDatabase.js'
import { MOCK_CURRENT_USER_ID } from '@/mocks/users.js'

export function fetchCurrentUser() {
  return mockResponse(() => mockDb.users.find((user) => user.id === MOCK_CURRENT_USER_ID))
}

export function fetchUsers() {
  return mockResponse(() => mockDb.users)
}

export function fetchProjects() {
  return mockResponse(() => mockDb.projects)
}
