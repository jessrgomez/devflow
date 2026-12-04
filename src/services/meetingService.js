/*
 * Project calls and scheduled meetings. The video itself is in Google Meet, Teams, Zoom or Jitsi:
 * DevFlow keeps the project's call link, announces calls and schedules meetings with reminders.
 *   fetchProjectMeetings(projectId, range)   -> GET   /api/projects/{projectId}/meetings?from=&to=
 *   fetchUpcomingMeetings(range)             -> GET   /api/meetings/upcoming?from=&to=
 *   fetchMeeting(meetingId)                  -> GET   /api/meetings/{meetingId}
 *   createMeeting(projectId, input)          -> POST  /api/projects/{projectId}/meetings
 *   updateMeeting(meetingId, changes, version) -> PATCH /api/meetings/{meetingId}  (If-Match)
 *   cancelMeeting(meetingId, version)        -> POST  /api/meetings/{meetingId}/cancel  (If-Match)
 *   startCall(projectId)                     -> POST  /api/projects/{projectId}/calls
 *   fetchLatestCall(projectId)               -> GET   /api/projects/{projectId}/calls/latest  (null: none yet)
 *   fetchMeetingWorkItems(meetingId)         -> GET    /api/meetings/{meetingId}/work-items
 *   linkMeetingWorkItems(meetingId, taskIds) -> POST   /api/meetings/{meetingId}/work-items  (returns the list)
 *   unlinkMeetingWorkItem(meetingId, taskId) -> DELETE /api/meetings/{meetingId}/work-items/{taskId}
 *   fetchTaskMeetings(taskId)                -> GET    /api/tasks/{taskId}/meetings
 * The project's call link is a project setting: workspaceStore.updateProject(id, { meetingUrl }).
 * Ranges are { from, to } as Dates or ISO strings: at most 62 days for a project, 14 for upcoming.
 */
import { api } from './http.js'

function rangeQuery({ from, to } = {}) {
  const params = new URLSearchParams()
  if (from) params.set('from', new Date(from).toISOString())
  if (to) params.set('to', new Date(to).toISOString())
  const query = params.toString()
  return query ? `?${query}` : ''
}

const ifMatch = (version) => (version === null || version === undefined ? {} : { 'If-Match': `"${version}"` })

export function fetchProjectMeetings(projectId, range) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/meetings${rangeQuery(range)}`, { simulatable: true })
}

export function fetchUpcomingMeetings(range) {
  return api.get(`/meetings/upcoming${rangeQuery(range)}`, { simulatable: true })
}

export function fetchMeeting(meetingId) {
  return api.get(`/meetings/${encodeURIComponent(meetingId)}`)
}

/** input: toMeetingPayload(form) (utils/meetingValidation.js) */
export function createMeeting(projectId, input) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/meetings`, { body: input })
}

/** changes: any of the fields of toMeetingPayload; version: the meeting's version they were made from. */
export function updateMeeting(meetingId, changes, version) {
  return api.patch(`/meetings/${encodeURIComponent(meetingId)}`, { body: changes, headers: ifMatch(version) })
}

export function cancelMeeting(meetingId, version) {
  return api.post(`/meetings/${encodeURIComponent(meetingId)}/cancel`, { headers: ifMatch(version) })
}

/** 409 without a call link; 429 (error.retryAfter) when a call was started in the last 3 minutes. */
export function startCall(projectId) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/calls`)
}

export function fetchLatestCall(projectId) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/calls/latest`)
}

// ---------- Meeting-to-task linking (utils/meetingWorkItems.js) ----------

export function fetchMeetingWorkItems(meetingId) {
  return api.get(`/meetings/${encodeURIComponent(meetingId)}/work-items`)
}

export function linkMeetingWorkItems(meetingId, taskIds) {
  return api.post(`/meetings/${encodeURIComponent(meetingId)}/work-items`, { body: { taskIds } })
}

export function unlinkMeetingWorkItem(meetingId, taskId) {
  return api.delete(`/meetings/${encodeURIComponent(meetingId)}/work-items/${encodeURIComponent(taskId)}`)
}

export function fetchTaskMeetings(taskId) {
  return api.get(`/tasks/${encodeURIComponent(taskId)}/meetings`)
}
