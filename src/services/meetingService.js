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
 *   fetchMeetingAttachments(meetingId)       -> GET    /api/meetings/{meetingId}/attachments
 *   uploadMeetingAttachment(meetingId, file, { signal }) -> POST /api/meetings/{meetingId}/attachments?notify=false
 *                                               (multipart, one file per request so each can be followed and cancelled)
 *   announceMeetingAttachments(meetingId, ids) -> POST /api/meetings/{meetingId}/attachments/announce
 *                                               (one notification for the files just attached)
 *   deleteMeetingAttachment(attachmentId)    -> DELETE /api/meeting-attachments/{attachmentId}
 *   fetchMeetingHistory(meetingId, { before, limit }) -> GET /api/meetings/{meetingId}/history?before=&limit=
 *                                               ({ entries, nextCursor }: pass nextCursor as before for the page after)
 *   fetchPastMeetings(projectId, { before })  -> GET /api/projects/{projectId}/meetings/past?before=
 *                                               ({ items, nextBefore }: pass nextBefore as before for earlier ones)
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

// ---------- Meeting attachments (utils/meetingAttachments.js) ----------

export function fetchMeetingAttachments(meetingId) {
  return api.get(`/meetings/${encodeURIComponent(meetingId)}/attachments`, { simulatable: true })
}

/**
 * Attaches one file quietly (announceMeetingAttachments tells people about the batch once it's done).
 * Resolves with the meeting's files as they are now; rejects with an AbortError when cancelled.
 */
export function uploadMeetingAttachment(meetingId, file, { signal } = {}) {
  const form = new FormData()
  form.append('files', file)
  return api.post(`/meetings/${encodeURIComponent(meetingId)}/attachments?notify=false`, { body: form, signal })
}

export function announceMeetingAttachments(meetingId, attachmentIds) {
  return api.post(`/meetings/${encodeURIComponent(meetingId)}/attachments/announce`, { body: { attachmentIds } })
}

export function deleteMeetingAttachment(attachmentId) {
  return api.delete(`/meeting-attachments/${encodeURIComponent(attachmentId)}`)
}

export function fetchMeetingHistory(meetingId, { before = null, limit = null } = {}) {
  const params = new URLSearchParams()
  if (before) params.set('before', before)
  if (limit) params.set('limit', String(limit))
  const query = params.toString()
  return api.get(`/meetings/${encodeURIComponent(meetingId)}/history${query ? `?${query}` : ''}`)
}

export function fetchPastMeetings(projectId, { before = null } = {}) {
  const query = before ? `?before=${encodeURIComponent(new Date(before).toISOString())}` : ''
  return api.get(`/projects/${encodeURIComponent(projectId)}/meetings/past${query}`)
}
