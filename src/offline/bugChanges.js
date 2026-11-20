/*
 * Offline Issues & Bugs (Android app, Step 6): the rules for bugs without the server. Pure
 * functions, no storage (the queue is in localRepository.js, its use in platform/offlineBugs.js).
 * Built like offline My Tasks (taskChanges.js), in the same pending-operations queue:
 *
 * - The server's copy of a bug stays as the server sent it (the `bugs` table: the list's summary,
 *   and the full bug once it was opened online, see cachedBug). A change made offline lives only
 *   in the queue and is shown on top of that copy, so a refresh never overwrites it.
 * - One pending operation per bug (entity 'bug'): later edits and workflow steps merge into it.
 *   Bugs have no version number, so the operation keeps what it started from instead: the bug's
 *   updatedAt and status (baseUpdatedAt, baseStatus), and each field's original value.
 * - Workflow steps taken offline are kept in order (transitions: action, note, from, to), so Step 8
 *   can send each one as the API expects ({ action, expectedStatus: from, note }).
 * - A bug reported offline is a draft: id `local-<uuid>`, shown as DRAFT-XXXXXXXX (never a project
 *   key: the server makes it), only in the queue (a 'create' operation). It starts Open and
 *   unassigned; its related task may be a task saved on this phone, a draft included (its local id
 *   is kept, for Step 8 to replace once that task exists on the server).
 * - Offline, these can change: the text fields, severity, priority, environment, browser/device,
 *   and these workflow steps: triage, start work, send to QA. Not the assignee (the server checks
 *   who is on the project), nor the related task of a reported bug; not testing, verifying,
 *   closing or reopening (the server checks who worked on the fix and when the bug was closed);
 *   not files (they're only kept once the server has them).
 *
 * Nothing here talks to the server; sending the queue is Step 8, and the server decides again.
 */
import { BUG_SEVERITIES, getBugStatusMeta } from '@/constants/bugMeta.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { BUG_PAGE_SIZE, UNASSIGNED } from '@/utils/bugList.js'
import { OPERATIONS, PENDING_MESSAGES, draftKey, mergeFieldChanges } from './taskChanges.js'

export const BUG_ENTITY = 'bug'
/** The sync state of each project's bug list (scope_key: the project's id). */
export const BUG_LIST_SYNC = 'bugs'

/** What the list's summary of a bug has (BugSummary); the rest comes with the bug's page. */
const SUMMARY_FIELDS = [
  'id', 'key', 'projectId', 'title', 'status', 'severity', 'priority', 'assigneeId', 'reporterId', 'createdAt', 'updatedAt',
]

/** The bug form's fields that can change offline. */
export const OFFLINE_BUG_FIELDS = [
  'title',
  'description',
  'stepsToReproduce',
  'expectedResult',
  'actualResult',
  'severity',
  'priority',
  'environment',
  'browserDevice',
]
/** A draft's fields: the form's (toBugPayload); offline its assignee stays empty. */
const DRAFT_FIELDS = [...OFFLINE_BUG_FIELDS, 'assigneeId', 'relatedTaskId']

/** The workflow steps that can be taken offline (BugWorkflow.java has them all). */
const OFFLINE_FLOW = {
  triage: { from: 'open', to: 'triaged', verb: 'triage it' },
  start: { from: 'triaged', to: 'in_progress', verb: 'start work on it' },
  submit_for_qa: { from: 'in_progress', to: 'ready_for_qa', verb: 'send it to QA' },
}
export const OFFLINE_BUG_ACTIONS = Object.keys(OFFLINE_FLOW)

/** Where each bug status shows on the board (BugMeta.BOARD_STATUS). */
const BOARD_STATUS = {
  open: 'todo',
  triaged: 'todo',
  in_progress: 'in_progress',
  ready_for_qa: 'qa',
  qa_testing: 'qa',
  verified: 'done',
  closed: 'done',
}

export const BUG_MESSAGES = {
  lockedOnline:
    'This bug has changes saved on this phone that haven’t been sent to the server yet, so it can’t be changed online until they’re sent. Send them with Sync, in the top bar.',
  unreadableOnline:
    'The changes saved on this phone couldn’t be read, so bugs can’t be changed right now. Try again, or restart DevFlow.',
  actionNeedsServer:
    'Testing, verifying, closing and reopening a bug need the server (it checks who worked on the fix), so they wait until you’re back online.',
  draftSteps: 'A bug report saved on this phone is triaged once it’s on the server.',
  summaryOnly: 'Only this bug’s summary is saved on this phone. Open it once while online to edit it offline.',
  attachmentsOffline: 'Reconnect to upload attachments.',
  assigneeOffline: PENDING_MESSAGES.assigneeOffline,
}

const pick = (source, fields) =>
  Object.fromEntries(fields.filter((field) => Object.hasOwn(source ?? {}, field)).map((field) => [field, source[field]]))

/**
 * A bug from the API, merged into the copy kept on the phone (null if none). The list sends a
 * summary, the bug's page the full bug: a summary updates the fields it has and keeps the rest.
 * detailUpdatedAt: the updatedAt of the last full bug kept (the details are as of then).
 */
export function cachedBug(existing, incoming, { full = false } = {}) {
  // An answer that arrives late (a long list read, a slow request) never replaces newer data.
  // The API's times are all in one format (…T07:12:00.000Z), so they compare as text.
  const older = Boolean(existing?.updatedAt && incoming.updatedAt && incoming.updatedAt < existing.updatedAt)
  if (!full) {
    if (older) return existing
    return { ...(existing ?? {}), ...incoming, boardStatus: BOARD_STATUS[incoming.status] ?? existing?.boardStatus }
  }
  if (!older) return { ...(existing ?? {}), ...incoming, detailUpdatedAt: incoming.updatedAt ?? null }
  // A whole bug older than the summary kept: its details go under the newer summary, unless the
  // details kept are at least as recent.
  if (existing.detailUpdatedAt && existing.detailUpdatedAt >= incoming.updatedAt) return existing
  return { ...existing, ...incoming, ...pick(existing, SUMMARY_FIELDS), boardStatus: existing.boardStatus, detailUpdatedAt: incoming.updatedAt }
}

/** Whether the full bug (description, steps, results) is on the phone, not only its summary. */
export const hasDetails = (bug) => Boolean(bug?.localDraft || bug?.detailUpdatedAt)

/** Whether the details on the phone are older than the rest of what is kept about the bug. */
export const detailsOutdated = (bug) => hasDetails(bug) && !bug.localDraft && bug.detailUpdatedAt !== bug.updatedAt

/** The create operation for a bug reported offline. */
export function draftBugOperation({ projectId, input, reporterId }) {
  return {
    operation: OPERATIONS.CREATE,
    payload: { projectId, reporterId, input: { ...pick(input, DRAFT_FIELDS), assigneeId: null } },
    baseVersion: null,
  }
}

/** A draft as Issues & Bugs shows it (like the API's bug, with no key, history or files). */
export function draftBug(op) {
  const { projectId, reporterId, input } = op.payload
  return {
    id: op.entityId,
    key: draftKey(op.entityId),
    projectId,
    title: input.title,
    description: input.description ?? '',
    status: 'open',
    boardStatus: BOARD_STATUS.open,
    severity: input.severity,
    priority: input.priority,
    stepsToReproduce: input.stepsToReproduce ?? '',
    expectedResult: input.expectedResult ?? '',
    actualResult: input.actualResult ?? '',
    environment: input.environment ?? null,
    browserDevice: input.browserDevice ?? '',
    assigneeId: null,
    reporterId,
    qaTesterId: null,
    relatedTaskId: input.relatedTaskId ?? null,
    relatedTask: null,
    reopenCount: 0,
    statusChangedAt: null,
    closedAt: null,
    createdAt: op.createdAt,
    updatedAt: op.updatedAt,
    attachments: [],
    availableActions: [],
    canEdit: false,
    localDraft: true,
    pendingSync: true,
    pendingSince: op.updatedAt,
  }
}

/**
 * The server's bug with an update operation's changes and steps on top. updatedAt stays the
 * server's; the server's list of available steps is dropped (it was worked out before the change).
 */
export function withBugChanges(bug, op) {
  const { changes = {}, transitions = [] } = op.payload
  const last = transitions.at(-1)
  return {
    ...bug,
    ...changes,
    ...(last ? { status: last.to, boardStatus: BOARD_STATUS[last.to] } : {}),
    availableActions: [],
    pendingSync: true,
    pendingSince: op.updatedAt,
  }
}

/**
 * A bug as My Tasks and the board show it (a task of type bug), with the bug's pending change on
 * top: the fields a task has, and the column the bug's status belongs to.
 */
export function withBugChangesOnTask(task, op) {
  const { changes = {}, transitions = [] } = op.payload
  const last = transitions.at(-1)
  return {
    ...task,
    ...pick(changes, ['title', 'description', 'priority']),
    ...(last ? { status: BOARD_STATUS[last.to] } : {}),
    pendingSync: true,
    pendingSince: op.updatedAt,
  }
}

/** The bugs to show: the server's, each with its pending change on top, then the drafts. */
export function withPendingBugs(bugs, operations) {
  const updates = new Map()
  const drafts = []
  for (const op of operations) {
    if (op.entity !== BUG_ENTITY) continue
    if (op.operation === OPERATIONS.CREATE) drafts.push(draftBug(op))
    else if (op.operation === OPERATIONS.UPDATE) updates.set(op.entityId, op)
  }
  return [...bugs.map((bug) => (updates.has(bug.id) ? withBugChanges(bug, updates.get(bug.id)) : bug)), ...drafts]
}

/** What an update operation started from (kept from its first change). */
function baseOf(existing, server) {
  if (existing) return { baseUpdatedAt: existing.payload.baseUpdatedAt, baseStatus: existing.payload.baseStatus }
  return { baseUpdatedAt: server.updatedAt ?? null, baseStatus: server.status }
}

function updateOperation(existing, server, { changes, original }, transitions) {
  if (!Object.keys(changes).length && !transitions.length) return null
  return {
    operation: OPERATIONS.UPDATE,
    payload: { ...baseOf(existing, server), changes, original, transitions },
    baseVersion: null,
  }
}

/**
 * The bug's pending operation after `changes` (only OFFLINE_BUG_FIELDS count; a draft's related
 * task too), or null when it no longer differs from the server's copy.
 *
 * @param {object|null} existing  the bug's pending operation, if any
 * @param {object|null} server    the server's copy of the bug (null for a draft)
 */
export function mergeBugChange(existing, server, changes) {
  if (existing?.operation === OPERATIONS.CREATE) {
    const input = { ...existing.payload.input, ...pick(changes, [...OFFLINE_BUG_FIELDS, 'relatedTaskId']) }
    return { operation: OPERATIONS.CREATE, payload: { ...existing.payload, input }, baseVersion: null }
  }
  if (!server) throw new TypeError('An update needs the server’s copy of the bug.')
  const fields = mergeFieldChanges(existing?.payload, server, pick(changes, OFFLINE_BUG_FIELDS))
  return updateOperation(existing, server, fields, existing?.payload.transitions ?? [])
}

/**
 * The bug's pending operation with a workflow step added (checked with offlineStepDenial first).
 * Throws if the step doesn't apply to the bug as shown now. `id`: a client UUID of the step's own
 * (Step 8 sends each step as a request of its own, so each needs its own Idempotency-Key).
 */
export function addBugTransition(existing, server, { id, action, note = '', at }) {
  if (existing?.operation === OPERATIONS.CREATE || !server) throw new TypeError(BUG_MESSAGES.draftSteps)
  const flow = OFFLINE_FLOW[action]
  if (!flow) throw new TypeError(BUG_MESSAGES.actionNeedsServer)
  const transitions = existing?.payload.transitions ?? []
  const status = transitions.at(-1)?.to ?? server.status
  if (status !== flow.from) throw new TypeError(movedMessage(status, flow))
  const fields = { changes: { ...(existing?.payload.changes ?? {}) }, original: { ...(existing?.payload.original ?? {}) } }
  return updateOperation(existing, server, fields, [...transitions, { id, action, note, from: status, to: flow.to, at }])
}

const movedMessage = (status, flow) =>
  `This bug is ${getBugStatusMeta(status).label.toLowerCase()} now, so you can’t ${flow.verb}.`

/**
 * Offline, why this person can't take the workflow step `action` on the bug as shown ('' if they
 * can). The rules of BugWorkflow.java for these steps, with the permissions the server last sent.
 *
 * @param {{ userId: string, canWork: boolean, readOnlyReason?: string, has: (permission: string) => boolean,
 *   restricted: (permission: string) => boolean }} actor
 */
export function offlineStepDenial(action, bug, actor) {
  const flow = OFFLINE_FLOW[action]
  if (!flow) return BUG_MESSAGES.actionNeedsServer
  if (!bug || bug.localDraft) return BUG_MESSAGES.draftSteps
  if (bug.status !== flow.from) return movedMessage(bug.status, flow)
  if (!actor.canWork) return actor.readOnlyReason || 'You can only view this project.'
  const { TRIAGE_BUGS, UPDATE_BUGS } = PROJECT_PERMISSIONS
  const leadOrAssignee =
    actor.has(TRIAGE_BUGS) || (bug.assigneeId === actor.userId && actor.has(UPDATE_BUGS) && !actor.restricted(TRIAGE_BUGS))
  if (action === 'triage') {
    return actor.has(TRIAGE_BUGS)
      ? ''
      : 'Only the project’s Project Manager, Team Lead or Tech Lead, managers and admins can triage bugs.'
  }
  if (action === 'start' && !bug.assigneeId) return 'Assign someone to this bug before starting work.'
  if (leadOrAssignee) return ''
  return action === 'start'
    ? 'Only the assignee or a lead can start work on this bug.'
    : 'Only the assignee or a lead can send this fix to QA.'
}

/** The workflow steps this person can take offline on the bug as shown, in workflow order. */
export function offlineSteps(bug, actor) {
  return OFFLINE_BUG_ACTIONS.filter((action) => !offlineStepDenial(action, bug, actor))
}

/**
 * Offline, why this person can't edit the bug ('' if they can): a draft is still being reported
 * (bugs.create); a server bug needs bugs.update, its details on the phone, and not to be closed.
 */
export function offlineEditDenial(bug, actor) {
  if (!bug) return ''
  if (!actor.canWork) return actor.readOnlyReason || 'You can only view this project.'
  if (bug.localDraft) {
    return actor.has(PROJECT_PERMISSIONS.CREATE_BUGS) ? '' : 'Reporting bugs is turned off for you in this project.'
  }
  if (!actor.has(PROJECT_PERMISSIONS.UPDATE_BUGS)) return 'You can’t edit bugs in this project.'
  if (bug.status === 'closed') return `${bug.key} is closed. Reopen it once you’re back online to change it.`
  if (!hasDetails(bug)) return BUG_MESSAGES.summaryOnly
  return ''
}

// ---------- The list, offline: what GET /api/bugs does, on the bugs kept on the phone ----------

const SEVERITY_RANK = Object.fromEntries(BUG_SEVERITIES.map((item, index) => [item.key, index]))
const STATUS_GROUPS = {
  open: ['open', 'triaged'],
  inProgress: ['in_progress', 'ready_for_qa', 'qa_testing'],
  resolved: ['verified', 'closed'],
}

// Times and ids compare as text (the API's times are all in one format).
const byText = (a, b) => ((a ?? '') < (b ?? '') ? -1 : (a ?? '') > (b ?? '') ? 1 : 0)
// The number in WEB-142, the API's tie-break; a report saved on the phone has none yet (last).
const numberOf = (bug) => (bug.localDraft ? Infinity : Number(String(bug.key ?? '').split('-').at(-1)) || 0)
const byNumber = (a, b) => (numberOf(a) === numberOf(b) ? 0 : numberOf(a) < numberOf(b) ? -1 : 1)
const SORTS = {
  newest: (a, b) => byText(b.createdAt, a.createdAt) || byNumber(b, a) || byText(b.id, a.id),
  oldest: (a, b) => byText(a.createdAt, b.createdAt) || byNumber(a, b) || byText(a.id, b.id),
  severity: (a, b) =>
    (SEVERITY_RANK[a.severity] ?? 9) - (SEVERITY_RANK[b.severity] ?? 9) || byText(b.updatedAt, a.updatedAt) || byText(a.id, b.id),
  updated: (a, b) => byText(b.updatedAt, a.updatedAt) || byText(a.id, b.id),
}

function matches(bug, state) {
  if (state.q) {
    const text = state.q.toLowerCase()
    const found = [bug.key, bug.title, bug.description].some((value) => (value ?? '').toLowerCase().includes(text))
    if (!found) return false
  }
  if (state.status && bug.status !== state.status) return false
  if (state.severity && bug.severity !== state.severity) return false
  if (state.priority && bug.priority !== state.priority) return false
  if (state.assignee === UNASSIGNED) return !bug.assigneeId
  if (state.assignee && bug.assigneeId !== state.assignee) return false
  return true
}

/**
 * One page of the bugs kept on the phone, in the API's shape ({ items, page, size, totalItems,
 * totalPages, counts }): the bugs of `projectIds`, with the list state's search, filters and sort
 * (utils/bugList.js readBugQuery). Searching covers the key, title and description, as online.
 */
export function localBugPage(bugs, state, projectIds) {
  const scope = new Set(projectIds)
  const inScope = bugs.filter((bug) => scope.has(bug.projectId))
  const counts = { total: inScope.length, open: 0, inProgress: 0, resolved: 0 }
  for (const bug of inScope) {
    for (const [group, statuses] of Object.entries(STATUS_GROUPS)) if (statuses.includes(bug.status)) counts[group] += 1
  }
  const found = inScope.filter((bug) => matches(bug, state)).sort(SORTS[state.sort] ?? SORTS.newest)
  const totalPages = Math.ceil(found.length / BUG_PAGE_SIZE)
  const page = Math.min(Math.max(state.page ?? 0, 0), Math.max(totalPages - 1, 0))
  return {
    items: found.slice(page * BUG_PAGE_SIZE, (page + 1) * BUG_PAGE_SIZE),
    page,
    size: BUG_PAGE_SIZE,
    totalItems: found.length,
    totalPages,
    counts,
  }
}
