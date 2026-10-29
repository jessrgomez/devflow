/*
 * Creating and editing projects, plus per-project task counts for the Projects page.
 *   fetchProjectStats()               -> GET   /api/projects/stats
 *   createProject(input)              -> POST  /api/projects
 *   updateProject(projectId, changes) -> PATCH /api/projects/{projectId}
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

/** changes: any of { name, description, color, memberIds } */
export function updateProject(projectId, changes) {
  return api.patch(`/projects/${encodeURIComponent(projectId)}`, { body: changes })
}
