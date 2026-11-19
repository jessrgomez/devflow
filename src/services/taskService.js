/*
 * Reading, creating and updating tasks.
 *   fetchProjectTasks(projectId)  -> GET   /api/projects/{projectId}/tasks
 *   fetchAssignedTasks(userId)    -> GET   /api/tasks?assigneeId={userId}
 *   createTask(projectId, input)  -> POST  /api/projects/{projectId}/tasks
 *   updateTask(taskId, changes)   -> PATCH /api/tasks/{taskId}
 *   fetchTask(taskId)             -> GET   /api/tasks/{taskId}
 *
 * `options` (optional, last): request options for http.js, e.g. the headers of a change made
 * offline (Idempotency-Key, If-Match, Recorded-At: platform/offlineSync.js).
 */
import { api } from './http.js'

export function fetchProjectTasks(projectId) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/tasks`, { simulatable: true })
}

export function fetchAssignedTasks(userId) {
  return api.get(`/tasks?assigneeId=${encodeURIComponent(userId)}`, { simulatable: true })
}

/** input: { title, description, type, status, priority, assigneeId, dueDate, storyPoints } */
export function createTask(projectId, input, options = {}) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/tasks`, { ...options, body: input })
}

/** changes: any subset of the create fields */
export function updateTask(taskId, changes, options = {}) {
  return api.patch(`/tasks/${encodeURIComponent(taskId)}`, { ...options, body: changes })
}

/** One task as the server has it now (404 when it's gone or not visible to this person). */
export function fetchTask(taskId, options = {}) {
  return api.get(`/tasks/${encodeURIComponent(taskId)}`, options)
}
