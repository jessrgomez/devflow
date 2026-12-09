/*
 * The Project Decision Log: pure functions (DecisionLog.vue, DecisionFormDialog.vue, DecisionStatusDialog.vue).
 *
 * Decision (GET /api/projects/{id}/decisions, items):
 *   id, projectId, number (#1, #2 per project), title, rationale, decidedOn ("YYYY-MM-DD"), deciderIds,
 *   source (manual | minutes), meetingId, meetingTitle, occurrenceDate, minutesId, minutesRevision,
 *   status (active | superseded | reversed | withdrawn), statusReason, supersededBy ({ id, number, title }
 *   or null), supersedes ([{ id, number, title }]), tasks ([{ id, key, title, type, status }]),
 *   hiddenTaskCount, recordedBy, recordedAt, updatedBy, updatedAt, statusChangedBy, statusChangedAt,
 *   version, canEdit, canEditText (false for a decision from the minutes: its text is theirs)
 * The server checks everything again; these only spare a round trip and word what it says.
 */
import { minutesDateLabel } from './meetingMinutes.js'

/** The API's limits (DecisionService). */
export const DECISION_LIMITS = Object.freeze({
  title: 1000,
  rationale: 4000,
  reason: 1000,
  tasks: 50,
  query: 200,
})

export const DECISION_STATUSES = Object.freeze([
  { value: 'active', label: 'Active', tone: 'teal' },
  { value: 'superseded', label: 'Superseded', tone: 'amber' },
  { value: 'reversed', label: 'Reversed', tone: 'red' },
  { value: 'withdrawn', label: 'Withdrawn', tone: 'neutral' },
])

export const DECISION_SOURCES = Object.freeze([
  { value: 'manual', label: 'Recorded here' },
  { value: 'minutes', label: 'From minutes' },
])

export function statusMeta(status) {
  return DECISION_STATUSES.find((option) => option.value === status) ?? { value: status, label: status, tone: 'neutral' }
}

/** "YYYY-MM-DD" of today, in this browser's time zone. */
export function todayIso(now = new Date()) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

/** The list's query parameters: only the filters that are set (status may hold several, comma-separated). */
export function decisionQuery({ q = '', status = '', source = '', meetingId = '', from = '', to = '' } = {}) {
  const query = {}
  const text = q.trim()
  if (text) query.q = text
  const statuses = Array.isArray(status) ? status.filter(Boolean).join(',') : status
  if (statuses) query.status = statuses
  if (source) query.source = source
  if (meetingId) query.meetingId = meetingId
  if (from) query.from = from
  if (to) query.to = to
  return query
}

/** Whether any filter is set (the empty state then says nothing matches, rather than "no decisions yet"). */
export function hasFilters(filters = {}) {
  return Object.keys(decisionQuery(filters)).length > 0
}

/** The meetings the listed decisions came from, for the meeting filter: [{ id, title }], by title. */
export function meetingOptions(decisions = []) {
  const byId = new Map()
  for (const decision of decisions) {
    if (decision.meetingId && !byId.has(decision.meetingId)) {
      byId.set(decision.meetingId, { id: decision.meetingId, title: decision.meetingTitle || 'A meeting' })
    }
  }
  return [...byId.values()].sort((a, b) => a.title.localeCompare(b.title))
}

/** Where a decision came from: "From the minutes of Sprint review prep (Thu, Nov 26, rev. 2)". */
export function sourceLabel(decision) {
  if (decision.source === 'minutes') {
    const parts = []
    if (decision.occurrenceDate) parts.push(minutesDateLabel(decision.occurrenceDate))
    if (decision.minutesRevision > 1) parts.push(`rev. ${decision.minutesRevision}`)
    const meeting = decision.meetingTitle ? `the minutes of ${decision.meetingTitle}` : 'meeting minutes'
    return `From ${meeting}${parts.length ? ` (${parts.join(', ')})` : ''}`
  }
  return decision.meetingTitle ? `Recorded here · decided in ${decision.meetingTitle}` : 'Recorded here'
}

/** An empty form, or the decision's values to edit. */
export function decisionForm(decision = null, today = todayIso()) {
  return {
    title: decision?.title ?? '',
    rationale: decision?.rationale ?? '',
    decidedOn: decision?.decidedOn ?? today,
    deciderIds: [...(decision?.deciderIds ?? [])],
    taskIds: (decision?.tasks ?? []).map((task) => task.id),
    meetingId: decision?.meetingId ?? '',
    supersedesId: '',
  }
}

/**
 * The form's errors ({ field: message }), as the API would word them. fromMinutes: the title and date
 * are the minutes' own and aren't checked.
 */
export function validateDecision(form, { today = todayIso(), fromMinutes = false } = {}) {
  const errors = {}
  if (!fromMinutes) {
    const title = form.title.trim()
    if (!title) errors.title = 'Say what was decided.'
    else if (title.length > DECISION_LIMITS.title) errors.title = `Keep the decision under ${DECISION_LIMITS.title} characters.`
    if (!form.decidedOn) errors.decidedOn = 'Choose the date it was decided.'
    else if (form.decidedOn > today) errors.decidedOn = 'A decision can’t be dated in the future.'
    else if (form.decidedOn < '2000-01-01') errors.decidedOn = 'Choose a date after 2000.'
  }
  if (form.rationale.trim().length > DECISION_LIMITS.rationale) {
    errors.rationale = `Keep the rationale under ${DECISION_LIMITS.rationale} characters.`
  }
  if (form.taskIds.length > DECISION_LIMITS.tasks) errors.taskIds = `Link at most ${DECISION_LIMITS.tasks} tasks or bugs.`
  return errors
}

/** The request body. A decision from the minutes sends only what can change here. */
export function toDecisionPayload(form, { fromMinutes = false, isNew = true } = {}) {
  const payload = {
    rationale: form.rationale.trim(),
    deciderIds: [...form.deciderIds],
    taskIds: [...form.taskIds],
  }
  if (!fromMinutes) {
    payload.title = form.title.trim()
    payload.decidedOn = form.decidedOn
    payload.meetingId = form.meetingId || null
  }
  if (isNew && form.supersedesId) payload.supersedesId = form.supersedesId
  return payload
}

/** The statuses a decision can be moved to from where it is (withdrawn: none, the minutes decide). */
export function statusChoices(decision) {
  if (!decision || decision.status === 'withdrawn') return []
  return DECISION_STATUSES.filter((option) => option.value !== 'withdrawn')
}

/** The status change's errors, as the API would word them. */
export function validateStatusChange({ status, reason = '', supersededById = '' }, decision) {
  const errors = {}
  if (!['active', 'superseded', 'reversed'].includes(status)) errors.status = 'Choose active, superseded or reversed.'
  if (status === 'reversed' && !reason.trim()) errors.reason = 'Say why the decision was reversed.'
  if (reason.trim().length > DECISION_LIMITS.reason) errors.reason = `Keep the reason under ${DECISION_LIMITS.reason} characters.`
  if (status === 'superseded' && !supersededById) errors.supersededById = 'Choose the decision that replaced it.'
  if (
    decision &&
    status === decision.status &&
    reason.trim() === (decision.statusReason ?? '') &&
    (status !== 'superseded' || supersededById === decision.supersededBy?.id)
  ) {
    errors.status = `#${decision.number} is already ${statusMeta(status).label.toLowerCase()}.`
  }
  return errors
}

/** The request body of a status change. */
export function toStatusPayload({ status, reason = '', supersededById = '' }) {
  return {
    status,
    reason: status === 'active' ? '' : reason.trim(),
    supersededById: status === 'superseded' ? supersededById : null,
  }
}

/**
 * The decisions that can replace this one (or that a new one can replace, when `decision` is null):
 * for a replacement, any other decision not withdrawn; for "replaces", active ones only. Newest first.
 */
export function replacementOptions(decisions = [], decision = null) {
  return decisions
    .filter((other) => other.id !== decision?.id && other.status !== 'withdrawn')
    .filter((other) => decision || other.status === 'active')
    .sort((a, b) => b.number - a.number)
}

/** "#12 Use Stripe for card payments", cut for a select's option. */
export function decisionOptionLabel(decision, max = 80) {
  const text = `#${decision.number} ${decision.title}`.replace(/\s+/g, ' ')
  return text.length > max ? `${text.slice(0, max - 1)}…` : text
}

/** Counts by status for the summary line: { active, superseded, reversed, withdrawn }. */
export function statusCounts(decisions = []) {
  const counts = { active: 0, superseded: 0, reversed: 0, withdrawn: 0 }
  for (const decision of decisions) {
    if (decision.status in counts) counts[decision.status] += 1
  }
  return counts
}
