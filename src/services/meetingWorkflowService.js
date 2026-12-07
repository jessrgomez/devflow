/*
 * Developer & QA meeting workflows: the sections of a Daily Standup, Bug Review and Sprint Review
 * (the meetings themselves: meetingService.js). Online only; the server checks every permission.
 *   fetchProjectSprints(projectId)                    -> GET   /api/projects/{projectId}/sprints
 *   fetchStandup(meetingId, day)                      -> GET   /api/meetings/{meetingId}/standup?date=
 *   saveMyStandupUpdate(meetingId, day, input, version) -> PUT /api/meetings/{meetingId}/standup/{day}/mine  (If-Match)
 *   addStandupBlocker(meetingId, day, input)          -> POST  /api/meetings/{meetingId}/standup/{day}/blockers
 *   updateStandupBlocker(blockerId, changes, version) -> PATCH /api/standup-blockers/{blockerId}  (If-Match)
 *   fetchBugReview(meetingId)                         -> GET   /api/meetings/{meetingId}/bug-review
 *   saveBugDecision(meetingId, taskId, input, version) -> PUT  /api/meetings/{meetingId}/bug-review/{taskId}/decision
 *   approveBugDecision(meetingId, taskId, version)    -> POST  .../bug-review/{taskId}/decision/approve  (If-Match)
 *   applyBugDecision(meetingId, taskId)               -> POST  .../bug-review/{taskId}/decision/apply
 *   fetchSprintReview(meetingId)                      -> GET   /api/meetings/{meetingId}/sprint-review
 *   recordAssessment(meetingId, input)                -> POST  /api/meetings/{meetingId}/sprint-review/assessments
 *   approveAssessment(meetingId, assessmentId, notes) -> POST  .../sprint-review/assessments/{id}/approve
 * Each change returns its section as it is now. Bugs are added to a review by linking them to the
 * meeting (meetingService.linkMeetingWorkItems).
 */
import { api } from './http.js'

const id = encodeURIComponent
const ifMatch = (version) => (version === null || version === undefined ? {} : { 'If-Match': `"${version}"` })

export function fetchProjectSprints(projectId) {
  return api.get(`/projects/${id(projectId)}/sprints`)
}

/** day: "2026-12-04", or nothing for the standup's latest day up to today. */
export function fetchStandup(meetingId, day) {
  return api.get(`/meetings/${id(meetingId)}/standup${day ? `?date=${id(day)}` : ''}`)
}

/** input: { yesterday, today, notes, needsHelp, completedTaskIds, todayTaskIds }; version: your update's. */
export function saveMyStandupUpdate(meetingId, day, input, version) {
  return api.put(`/meetings/${id(meetingId)}/standup/${id(day)}/mine`, { body: input, headers: ifMatch(version) })
}

/** input: { description, taskId, responsibleId, followUpDate } */
export function addStandupBlocker(meetingId, day, input) {
  return api.post(`/meetings/${id(meetingId)}/standup/${id(day)}/blockers`, { body: input })
}

/** changes: any of description, taskId, responsibleId, followUpDate, resolved, resolution. */
export function updateStandupBlocker(blockerId, changes, version) {
  return api.patch(`/standup-blockers/${id(blockerId)}`, { body: changes, headers: ifMatch(version) })
}

export function fetchBugReview(meetingId) {
  return api.get(`/meetings/${id(meetingId)}/bug-review`)
}

/** input: { decision, discussion, followUp, proposedSeverity, proposedPriority, proposedAssigneeId, targetDate } */
export function saveBugDecision(meetingId, taskId, input, version) {
  return api.put(`/meetings/${id(meetingId)}/bug-review/${id(taskId)}/decision`, { body: input, headers: ifMatch(version) })
}

/** version: the decision's version the approver saw (a proposal changed since is refused: 409). */
export function approveBugDecision(meetingId, taskId, version) {
  return api.post(`/meetings/${id(meetingId)}/bug-review/${id(taskId)}/decision/approve`, { headers: ifMatch(version) })
}

export function applyBugDecision(meetingId, taskId) {
  return api.post(`/meetings/${id(meetingId)}/bug-review/${id(taskId)}/decision/apply`)
}

export function fetchSprintReview(meetingId) {
  return api.get(`/meetings/${id(meetingId)}/sprint-review`)
}

/** input: { result, justification, concerns, developmentNotes, qaNotes, bugNotes, blockerNotes, deploymentNotes } */
export function recordAssessment(meetingId, input) {
  return api.post(`/meetings/${id(meetingId)}/sprint-review/assessments`, { body: input })
}

export function approveAssessment(meetingId, assessmentId, notes) {
  return api.post(`/meetings/${id(meetingId)}/sprint-review/assessments/${id(assessmentId)}/approve`, {
    body: { notes },
  })
}
