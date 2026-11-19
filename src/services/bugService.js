/*
 * Issues & Bugs. Bugs are addressed by key (WEB-145).
 *   fetchBugs(params)                  -> GET   /api/bugs?projectId=&q=&status=&severity=&priority=&assigneeId=&sort=&page=&size=
 *                                         { items, page, size, totalItems, totalPages, counts: { total, open, inProgress, resolved } }
 *                                         projectId is a project id or 'all'; assigneeId can be 'unassigned'
 *   fetchBug(key)                      -> GET   /api/bugs/{key}
 *   fetchBugHistory(key)               -> GET   /api/bugs/{key}/history
 *   fetchBugTestResults(taskId)        -> GET   /api/tasks/{taskId}/test-results  ([{ result, testCaseKey, testCaseTitle }])
 *   createBug(projectId, input)        -> POST  /api/projects/{projectId}/bugs
 *   updateBug(key, changes)            -> PATCH /api/bugs/{key}
 *   transitionBug(key, input)          -> POST  /api/bugs/{key}/transitions  { action, expectedStatus, note }
 *   attachFiles(key, files)            -> POST  /api/bugs/{key}/attachments  (multipart, one "files" part per file)
 * `options` (optional, last): request options for http.js (the headers of a change made offline).
 * The reporter and key are set by the API. Comments are the bug's ticket discussion (chatService.js).
 */
import { api } from './http.js'

const path = (key) => `/bugs/${encodeURIComponent(key)}`

/** @param {{ projectId, q, status, severity, priority, assigneeId, sort, page, size }} params */
export function fetchBugs(params) {
  const query = new URLSearchParams()
  for (const [name, value] of Object.entries(params)) {
    if (value !== '' && value !== null && value !== undefined) query.set(name, String(value))
  }
  return api.get(`/bugs?${query}`, { simulatable: true })
}

export function fetchBug(key, options = { simulatable: true }) {
  return api.get(path(key), options)
}

export function fetchBugHistory(key) {
  return api.get(`${path(key)}/history`, { simulatable: true })
}

export function fetchBugTestResults(taskId) {
  return api.get(`/tasks/${encodeURIComponent(taskId)}/test-results`, { simulatable: true })
}

/** input: the form fields (see utils/bugValidation.js toBugPayload) */
export function createBug(projectId, input, options = {}) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/bugs`, { ...options, body: input })
}

/** changes: any subset of the form fields */
export function updateBug(key, changes, options = {}) {
  return api.patch(path(key), { ...options, body: changes })
}

/** input: { action, expectedStatus, note } */
export function transitionBug(key, input, options = {}) {
  return api.post(`${path(key)}/transitions`, { ...options, body: input })
}

/** Resolves with the bug, including its attachments. */
export function attachFiles(key, files) {
  const form = new FormData()
  for (const file of files) form.append('files', file, file.name)
  return api.post(`${path(key)}/attachments`, { body: form })
}
