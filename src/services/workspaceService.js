/*
 * Workspace data: everyone in the workspace and the projects.
 * Who is signed in comes from the real API (authService, Phase 7).
 *
 * NOW: backed by the in-memory mock database (src/mocks).
 * PHASE 8: replace each function body with a REST call, keeping the
 * same name and return shape:
 *   fetchUsers()       -> GET /api/users
 *   fetchProjects()    -> GET /api/projects
 */
import { mockResponse } from '@/mocks/mockHelpers.js'
import { mockDb } from '@/mocks/mockDatabase.js'
import { setMockCurrentUser } from '@/mocks/users.js'

export function fetchUsers() {
  return mockResponse(() => mockDb.users)
}

export function fetchProjects() {
  return mockResponse(() => mockDb.projects)
}

/**
 * BRIDGE UNTIL PHASE 8: tells the mock database who signed in, so the mock
 * tasks, messages and notifications are created as (and shown to) that person.
 * Someone an admin added through the API isn't in the mock data yet, so they
 * are added to it (with no projects). Phase 8 removes this: the API knows who
 * is signed in from the session.
 */
export function actAsSignedInUser(user, permissions) {
  setMockCurrentUser(user.id, permissions)
  if (!mockDb.users.some((existing) => existing.id === user.id)) {
    mockDb.users.push({
      id: user.id,
      name: user.name,
      initials: user.initials,
      email: user.email,
      title: user.title,
      avatarColor: user.avatarColor,
    })
  }
}
