/*
 * Dev → QA handoffs (stories and tasks; bugs have none).
 *   fetchTaskHandoff(taskId)          -> GET /api/tasks/{taskId}/handoff   (204, so null, when none)
 *   saveTaskHandoff(taskId, input)    -> PUT /api/tasks/{taskId}/handoff
 *   fetchProjectHandoffs(projectId)   -> GET /api/projects/{projectId}/handoffs
 * Changes arrive live as "handoff.saved".
 */
import { api } from './http.js'

export function fetchTaskHandoff(taskId) {
  return api.get(`/tasks/${encodeURIComponent(taskId)}/handoff`)
}

/** input: { whatChanged, howToTest, environment (development | staging | uat | null), notes } */
export function saveTaskHandoff(taskId, input) {
  return api.put(`/tasks/${encodeURIComponent(taskId)}/handoff`, { body: input })
}

export function fetchProjectHandoffs(projectId) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/handoffs`, { simulatable: true })
}
