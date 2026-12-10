/*
 * A project's meeting templates (MeetingTemplates.vue, MeetingFormDialog, utils/meetingTemplates.js).
 * The API checks who may do what: meetings.view to read, meetings.manage to change.
 *   fetchMeetingTemplates(projectId)            -> GET    /api/projects/{projectId}/meeting-templates
 *                                                  ({ items, canManage })
 *   createMeetingTemplate(projectId, payload)   -> POST   /api/projects/{projectId}/meeting-templates
 *   updateMeetingTemplate(id, payload, version) -> PUT    /api/meeting-templates/{id}  (If-Match)
 *   deleteMeetingTemplate(id, version)          -> DELETE /api/meeting-templates/{id}  (If-Match)
 */
import { api } from './http.js'

const templatePath = (id) => `/meeting-templates/${encodeURIComponent(id)}`
const ifMatch = (version) => (version === null || version === undefined ? {} : { 'If-Match': `"${version}"` })

export function fetchMeetingTemplates(projectId) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/meeting-templates`)
}

export function createMeetingTemplate(projectId, payload) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/meeting-templates`, { body: payload })
}

export function updateMeetingTemplate(id, payload, version) {
  return api.put(templatePath(id), { body: payload, headers: ifMatch(version) })
}

export function deleteMeetingTemplate(id, version) {
  return api.delete(templatePath(id), { headers: ifMatch(version) })
}
