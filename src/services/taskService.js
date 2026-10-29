/*
 * Reading, creating and updating tasks.
 *   fetchProjectTasks(projectId)  -> GET   /api/projects/{projectId}/tasks
 *   fetchAssignedTasks(userId)    -> GET   /api/tasks?assigneeId={userId}
 *   createTask(projectId, input)  -> POST  /api/projects/{projectId}/tasks
 *   updateTask(taskId, changes)   -> PATCH /api/tasks/{taskId}
 */
import { api } from './http.js'

export function fetchProjectTasks(projectId) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/tasks`, { simulatable: true })
}

export function fetchAssignedTasks(userId) {
  return api.get(`/tasks?assigneeId=${encodeURIComponent(userId)}`, { simulatable: true })
}

/** input: { title, description, type, status, priority, assigneeId, dueDate, storyPoints } */
export function createTask(projectId, input) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/tasks`, { body: input })
}

/** changes: any subset of the create fields */
export function updateTask(taskId, changes) {
  return api.patch(`/tasks/${encodeURIComponent(taskId)}`, { body: changes })
}
