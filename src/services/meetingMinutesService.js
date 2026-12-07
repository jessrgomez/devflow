/*
 * Minutes of Meeting (MeetingMinutes.vue, utils/meetingMinutes.js). The API checks who may do what.
 *   fetchMinutesOverview(meetingId)            -> GET    /api/meetings/{meetingId}/minutes
 *   fetchMinutes(meetingId, date)              -> GET    /api/meetings/{meetingId}/minutes/{date}  (404: none yet)
 *   fetchMinutesTemplate(meetingId, date)      -> GET    /api/meetings/{meetingId}/minutes/{date}/template
 *   createMinutes(meetingId, date, content)    -> POST   /api/meetings/{meetingId}/minutes/{date}
 *   uploadMinutesDocument(meetingId, date, file) -> POST /api/meetings/{meetingId}/minutes/{date}/documents
 *   saveMinutesDraft(id, content, version)     -> PUT    /api/meeting-minutes/{id}/draft          (If-Match)
 *   publishMinutes(id, version)                -> POST   /api/meeting-minutes/{id}/publish        (If-Match)
 *   reviseMinutes(id, version)                 -> POST   /api/meeting-minutes/{id}/revise         (If-Match)
 *   discardMinutesDraft(id, version)           -> DELETE /api/meeting-minutes/{id}/draft          (If-Match)
 *   archiveMinutes(id, version)                -> POST   /api/meeting-minutes/{id}/archive        (If-Match)
 *   fetchMinutesRevision(id, revision)         -> GET    /api/meeting-minutes/{id}/revisions/{revision}
 *   updateMinutesItem(id, itemId, status)      -> PATCH  /api/meeting-minutes/{id}/action-items/{itemId}
 *   minutesExportUrl(id, format, options)      the download link (GET /api/meeting-minutes/{id}/export)
 */
import { api } from './http.js'

const meetingPath = (meetingId) => `/meetings/${encodeURIComponent(meetingId)}/minutes`
const minutesPath = (id) => `/meeting-minutes/${encodeURIComponent(id)}`
const ifMatch = (version) => (version === null || version === undefined ? {} : { 'If-Match': `"${version}"` })

export function fetchMinutesOverview(meetingId) {
  return api.get(meetingPath(meetingId), { simulatable: true })
}

export function fetchMinutes(meetingId, date) {
  return api.get(`${meetingPath(meetingId)}/${encodeURIComponent(date)}`)
}

export function fetchMinutesTemplate(meetingId, date) {
  return api.get(`${meetingPath(meetingId)}/${encodeURIComponent(date)}/template`)
}

export function createMinutes(meetingId, date, content) {
  return api.post(`${meetingPath(meetingId)}/${encodeURIComponent(date)}`, { body: { content } })
}

export function uploadMinutesDocument(meetingId, date, file, { signal } = {}) {
  const form = new FormData()
  form.append('files', file)
  return api.post(`${meetingPath(meetingId)}/${encodeURIComponent(date)}/documents`, { body: form, signal })
}

export function saveMinutesDraft(id, content, version) {
  return api.put(`${minutesPath(id)}/draft`, { body: { content }, headers: ifMatch(version) })
}

export function publishMinutes(id, version) {
  return api.post(`${minutesPath(id)}/publish`, { headers: ifMatch(version) })
}

export function reviseMinutes(id, version) {
  return api.post(`${minutesPath(id)}/revise`, { headers: ifMatch(version) })
}

export function discardMinutesDraft(id, version) {
  return api.delete(`${minutesPath(id)}/draft`, { headers: ifMatch(version) })
}

export function archiveMinutes(id, version) {
  return api.post(`${minutesPath(id)}/archive`, { headers: ifMatch(version) })
}

export function fetchMinutesRevision(id, revision) {
  return api.get(`${minutesPath(id)}/revisions/${encodeURIComponent(revision)}`)
}

export function updateMinutesItem(id, itemId, status) {
  return api.patch(`${minutesPath(id)}/action-items/${encodeURIComponent(itemId)}`, { body: { status } })
}

/** A link that downloads the minutes: the latest revision, an earlier one, or the draft. */
export function minutesExportUrl(id, format, { revision = null, draft = false } = {}) {
  const params = new URLSearchParams({ format })
  if (revision) params.set('revision', String(revision))
  if (draft) params.set('draft', 'true')
  return `/api${minutesPath(id)}/export?${params}`
}
