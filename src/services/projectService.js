/*
 * Creating and editing projects, plus per-project task counts for the Projects page.
 *   fetchProjectStats()               -> GET   /api/projects/stats
 *   createProject(input)              -> POST  /api/projects
 *   updateProject(projectId, changes) -> PATCH /api/projects/{projectId}
 *   updateProjectMembers(projectId, members) -> PUT /api/projects/{projectId}/members
 * A project is { id, key, name, description, color, memberIds, memberRoles: { userId: projectRole } }.
 */
import { api } from './http.js'

/** [{ projectId, totalCount, openCount, doneCount, openBugCount }] */
export function fetchProjectStats() {
  return api.get('/projects/stats', { simulatable: true })
}

/** input: { name, key, description, color, memberIds } */
export function createProject(input) {
  return api.post('/projects', { body: input })
}

/**
 * members: [{ userId, projectRole, restrictions }] in order, the whole list; projectRole is a
 * PROJECT_ROLES key or null, restrictions the permission keys turned off for them (left out: unchanged).
 */
export function updateProjectMembers(projectId, members) {
  return api.put(`/projects/${encodeURIComponent(projectId)}/members`, { body: { members } })
}

/** changes: any of { name, description, color, memberIds } */
export function updateProject(projectId, changes) {
  return api.patch(`/projects/${encodeURIComponent(projectId)}`, { body: changes })
}
