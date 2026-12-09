/*
 * The Project Decision Log (DecisionLog.vue, utils/decisions.js). The API checks who may do what.
 *   fetchDecisions(projectId, filters)          -> GET  /api/projects/{projectId}/decisions?q=&status=&source=&meetingId=&from=&to=
 *   fetchDecision(id)                           -> GET  /api/decisions/{id}
 *   createDecision(projectId, payload)          -> POST /api/projects/{projectId}/decisions
 *   updateDecision(id, payload, version)        -> PUT  /api/decisions/{id}          (If-Match)
 *   changeDecisionStatus(id, payload, version)  -> POST /api/decisions/{id}/status   (If-Match)
 */
import { api } from './http.js'
import { decisionQuery } from '@/utils/decisions.js'

const decisionPath = (id) => `/decisions/${encodeURIComponent(id)}`
const ifMatch = (version) => (version === null || version === undefined ? {} : { 'If-Match': `"${version}"` })

export function fetchDecisions(projectId, filters = {}) {
  const params = new URLSearchParams(decisionQuery(filters)).toString()
  return api.get(`/projects/${encodeURIComponent(projectId)}/decisions${params ? `?${params}` : ''}`, {
    simulatable: true,
  })
}

export function fetchDecision(id) {
  return api.get(decisionPath(id))
}

export function createDecision(projectId, payload) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/decisions`, { body: payload })
}

export function updateDecision(id, payload, version) {
  return api.put(decisionPath(id), { body: payload, headers: ifMatch(version) })
}

export function changeDecisionStatus(id, payload, version) {
  return api.post(`${decisionPath(id)}/status`, { body: payload, headers: ifMatch(version) })
}
