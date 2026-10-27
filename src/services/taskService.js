/*
 * Reading, creating and updating tasks.
 *
 * NOW: backed by the in-memory mock database (src/mocks). Changes last until
 * the page is reloaded; there is no backend yet.
 * PHASE 8: replace each body with a REST call, keeping names and return shapes:
 *   fetchProjectTasks(projectId)  -> GET   /api/projects/{projectId}/tasks
 *   fetchAssignedTasks(userId)    -> GET   /api/tasks?assigneeId={userId}
 *   createTask(projectId, input)  -> POST  /api/projects/{projectId}/tasks
 *   updateTask(taskId, changes)   -> PATCH /api/tasks/{taskId}
 *
 * Supports the dev-only ?mock=loading, ?mock=error and ?mock=save-error switches.
 */
import { mockResponse, mockWrite } from '@/mocks/mockHelpers.js'
import { insertTask, mockDb, patchTask } from '@/mocks/mockDatabase.js'

export function fetchProjectTasks(projectId) {
  return mockResponse(() => mockDb.tasks.filter((task) => task.projectId === projectId), {
    scenarioAware: true,
  })
}

export function fetchAssignedTasks(userId) {
  return mockResponse(() => mockDb.tasks.filter((task) => task.assigneeId === userId), {
    scenarioAware: true,
  })
}

/** input: { title, description, type, status, priority, assigneeId, dueDate, storyPoints } */
export function createTask(projectId, input) {
  return mockWrite(() => insertTask(projectId, input))
}

/** changes: any subset of the create fields */
export function updateTask(taskId, changes) {
  return mockWrite(() => patchTask(taskId, changes))
}
