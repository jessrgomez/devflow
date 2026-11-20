/*
 * Sending the changes made offline (Android app, Step 8): the rules, as pure functions. No storage
 * and no requests here: platform/offlineSync.js runs them, localRepository.js keeps what they say.
 *
 * The contract with the server (backend/README.md):
 * - Every request that changes something carries an Idempotency-Key. A retry sends the same
 *   request again, byte for byte (it's prepared once and kept in the operation's progress), so the
 *   server answers it from its records instead of doing it twice (it keeps keys 30 days).
 * - Updates carry If-Match: the version the change was made from. The server refuses a stale one
 *   (409 version_conflict, with the record as it is now). Bugs and tasks have versions; a result
 *   carries expectedTestCaseUpdatedAt instead (the case it was run against).
 * - Changes recorded offline carry Recorded-At (when they were saved on the phone): the server
 *   checks a due date against that day, not the day the change arrives.
 * - The server derives the person from the token, and checks permissions, membership and the
 *   workflow on every request, whatever the phone thought offline.
 *
 * An operation becomes one or more requests ("steps"):
 *   task create   POST /projects/{id}/tasks
 *   task update   PATCH /tasks/{id} with the field changes, then one PATCH per status move (the
 *                 server moves a task forward one step at a time; back in one)
 *   bug create    POST /projects/{id}/bugs (its related task: the server's id once that task is sent)
 *   bug update    PATCH /bugs/{key} with the field changes, then each workflow step taken offline
 *                 (POST /bugs/{key}/transitions with expectedStatus)
 *   test result   POST /test-cases/{id}/results (its bug: the server's id once that bug is sent)
 * Each step's If-Match is the version the previous answer gave.
 *
 * Conflicts: when the server's record changed meanwhile, the change goes on top of the newest
 * version by itself only if nothing it changes was changed on the server (a field, or the status
 * its steps start from); otherwise the person decides (conflict). Never last-write-wins.
 */
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { TASK_FLOW } from '@/utils/taskWorkflow.js'
import { BUG_ENTITY } from './bugChanges.js'
import { TEST_RESULT_ENTITY } from './qaChanges.js'
import { OPERATIONS, TASK_ENTITY, isDraftId } from './taskChanges.js'

export const SYNC_STATUS = {
  PENDING: 'pending',
  SYNCING: 'syncing',
  FAILED_RETRYABLE: 'failed_retryable',
  CONFLICT: 'conflict',
  BLOCKED_AUTHORIZATION: 'blocked_authorization',
  BLOCKED_DEPENDENCY: 'blocked_dependency',
  FAILED_PERMANENT: 'failed_permanent',
}

/** Tries before a change waits for the person to retry it (Sync now, Retry). */
export const MAX_ATTEMPTS = 8
/** Automatic retries: 2 s, 4 s, 8 s... up to 5 minutes, with jitter. */
const BACKOFF_BASE_MS = 2_000
const BACKOFF_MAX_MS = 5 * 60_000
/** A request gives up after this long (it's retried with the same key). */
export const REQUEST_TIMEOUT_MS = 20_000
/** Times a change goes on top of a newer version by itself, per run, before the person is asked. */
export const MAX_REBASES = 3
/** Discarded changes are kept this long (approved policy), then forgotten. */
export const DISCARD_KEEP_MS = 30 * 86_400_000

export const SYNC_MESSAGES = {
  conflict: 'This record was modified on the server. Review the differences before continuing.',
  testCaseChanged: 'This test case was edited on the server after you ran it. Send your result anyway, or discard it.',
  forbidden: 'Your permissions have changed, so the server didn’t accept this change.',
  noProject: 'You no longer have access to this project, so this change can’t be sent.',
  noPermission: 'Your role in this project no longer allows this change, so it wasn’t sent.',
  dependencyFailed: (label) => `It needs ${label}, which couldn’t be sent yet.`,
  dependencyMissing: 'It refers to something saved on this phone that is no longer here.',
  dependencyCycle: 'It refers to changes that refer back to it, so none of them can be sent first.',
  notFound: 'The server doesn’t have this record any more, or you can no longer see it.',
  notOnPhone: 'This record isn’t saved on this phone any more, so the change can’t be sent.',
  unreachable: 'The server couldn’t be reached. It will be tried again.',
  rateLimited: 'The server asked DevFlow to slow down. It will be tried again shortly.',
  serverError: 'The server had a problem. It will be tried again.',
  waitingManual: 'It couldn’t be sent after several tries. Use Retry to try again.',
  malformed: 'The server’s answer couldn’t be read. Use Retry to ask again.',
  unexpected: 'This change couldn’t be prepared for sending.',
}

const normalized = (value) => (value === '' || value === undefined ? null : value)
const same = (a, b) => JSON.stringify(normalized(a)) === JSON.stringify(normalized(b))

// ---------- Dependencies ----------

/**
 * The drafts (local-… ids) an operation refers to, which the server must have first:
 * [{ entity, localId }]. Worked out from the payload each time, so a merged edit can't leave
 * it stale: a bug draft's related task; a result's bug, and the earlier result it retests.
 */
export function localRefs(op) {
  const refs = []
  const add = (entity, id) => {
    if (isDraftId(id) && !refs.some((ref) => ref.localId === id)) refs.push({ entity, localId: id })
  }
  if (op.entity === BUG_ENTITY && op.operation === OPERATIONS.CREATE) add(TASK_ENTITY, op.payload?.input?.relatedTaskId)
  if (op.entity === TEST_RESULT_ENTITY) {
    add(BUG_ENTITY, op.payload?.input?.handoff?.taskId)
    add(TEST_RESULT_ENTITY, op.payload?.base?.previousResultId)
  }
  return refs
}

/**
 * The drafts the server must have before the operation can be sent (it sends their ids). An earlier
 * result a retest follows only orders the queue: it isn't sent, so it never blocks.
 */
export function blockingRefs(op) {
  return localRefs(op).filter((ref) => ref.entity !== TEST_RESULT_ENTITY)
}

/**
 * The operations in the order to send them: each after the drafts it refers to, otherwise in queue
 * order. `cyclic`: ids of operations caught in a loop of references (none can go first).
 */
export function syncOrder(operations) {
  const byEntity = new Map(operations.map((op) => [op.entityId, op]))
  const order = []
  const state = new Map() // op id -> 'visiting' | 'done'
  const cyclic = new Set()
  const visit = (op, path) => {
    const seen = state.get(op.id)
    if (seen === 'done') return
    if (seen === 'visiting') {
      for (const id of path.slice(path.indexOf(op.id))) cyclic.add(id)
      return
    }
    state.set(op.id, 'visiting')
    for (const ref of localRefs(op)) {
      const target = byEntity.get(ref.localId)
      if (target) visit(target, [...path, op.id])
    }
    state.set(op.id, 'done')
    order.push(op)
  }
  for (const op of operations) visit(op, [])
  // An operation that refers to one in a loop can't go either.
  let grew = true
  while (grew) {
    grew = false
    for (const op of operations) {
      if (cyclic.has(op.id)) continue
      if (localRefs(op).some((ref) => cyclic.has(byEntity.get(ref.localId)?.id))) {
        cyclic.add(op.id)
        grew = true
      }
    }
  }
  return { order, cyclic }
}

/**
 * The operation's payload with a draft's local id replaced by the server's, or null if it doesn't
 * refer to it. Only references; the change itself stays as it was made.
 */
export function rewriteRefs(op, localId, serverId) {
  const payload = structuredClone(op.payload)
  let changed = false
  const swap = (holder, field) => {
    if (holder && holder[field] === localId) {
      holder[field] = serverId
      changed = true
    }
  }
  swap(payload.input, 'relatedTaskId')
  swap(payload.input?.handoff, 'taskId')
  swap(payload.base, 'previousResultId')
  swap(payload.source, 'testResultId')
  if (Array.isArray(payload.dependsOn) && payload.dependsOn.some((dep) => dep.entityId === localId)) {
    payload.dependsOn = payload.dependsOn.filter((dep) => dep.entityId !== localId)
    changed = true
  }
  return changed ? payload : null
}

// ---------- Permissions (what the phone checks before sending; the server decides) ----------

/** The project permission the person needs for the operation, or null when the server decides alone. */
export function requiredPermission(op) {
  const { CREATE_TASKS, UPDATE_TASKS, CREATE_BUGS, UPDATE_BUGS, RUN_QA } = PROJECT_PERMISSIONS
  if (op.entity === TASK_ENTITY) return op.operation === OPERATIONS.CREATE ? CREATE_TASKS : UPDATE_TASKS
  if (op.entity === BUG_ENTITY) {
    if (op.operation === OPERATIONS.CREATE) return CREATE_BUGS
    // Workflow steps alone: the assignee may take some without bugs.update rules applying the same way.
    return Object.keys(op.payload?.changes ?? {}).length ? UPDATE_BUGS : null
  }
  if (op.entity === TEST_RESULT_ENTITY) return RUN_QA
  return null
}

// ---------- Steps ----------

/** The field changes to send (a task's status goes as moves of its own). */
function fieldChanges(op) {
  const { changes = {} } = op.payload
  return Object.fromEntries(Object.entries(changes).filter(([field]) => field !== 'status'))
}

/** A task's status moves, from the status the change was made on: forward one at a time, back in one. */
export function statusMoves(from, to) {
  const start = TASK_FLOW.indexOf(from)
  const end = TASK_FLOW.indexOf(to)
  if (start < 0 || end < 0 || start === end) return []
  if (end < start) return [to]
  return TASK_FLOW.slice(start + 1, end + 1)
}

/**
 * What the operation sends, in order: [{ kind, ... }]. The same for the same operation and
 * progress, so a step's index always means the same request.
 */
export function planSteps(op) {
  const { entity, operation, payload } = op
  if (operation === OPERATIONS.CREATE) return [{ kind: 'create' }]
  const steps = []
  const fields = fieldChanges(op)
  if (Object.keys(fields).length) steps.push({ kind: 'patch', fields })
  if (entity === TASK_ENTITY && Object.hasOwn(payload.changes ?? {}, 'status')) {
    for (const status of statusMoves(payload.original?.status, payload.changes.status)) steps.push({ kind: 'status', status })
  }
  if (entity === BUG_ENTITY) {
    for (const transition of payload.transitions ?? []) steps.push({ kind: 'transition', transition })
  }
  return steps
}

/** The Idempotency-Key of step `index`: the operation's id, a transition's own, and a round suffix after a rebase. */
export function stepKey(op, step, index) {
  const round = op.progress?.round ?? 0
  let base
  if (step.kind === 'transition') base = step.transition.id
  else base = index === 0 ? op.id : `${op.id}:${index}`
  return round > 0 ? `${base}:r${round}` : base
}

const ifMatch = (version) => (Number.isInteger(version) ? { 'If-Match': `"${version}"` } : {})

/**
 * The request for step `index` of the operation: { key, method, path, body, headers }. `context`:
 * { version, bugKey, resolve(localId) -> serverId|null }. Throws a SyncPlanError when it can't be
 * made yet (a draft it refers to isn't on the server).
 */
export function buildRequest(op, step, index, context) {
  const key = stepKey(op, step, index)
  const headers = { 'Idempotency-Key': key }
  const recorded = { 'Recorded-At': op.updatedAt }
  const { payload } = op
  const resolved = (id) => {
    if (!isDraftId(id)) return id ?? null
    const serverId = context.resolve(id)
    if (!serverId) throw new SyncPlanError('dependency', SYNC_MESSAGES.dependencyMissing)
    return serverId
  }
  const project = encodeURIComponent(payload.projectId ?? op.projectId ?? '')

  if (op.entity === TASK_ENTITY) {
    if (step.kind === 'create') {
      return { key, method: 'POST', path: `/projects/${project}/tasks`, body: payload.input, headers: { ...headers, ...recorded } }
    }
    const body = step.kind === 'status' ? { status: step.status } : step.fields
    return {
      key,
      method: 'PATCH',
      path: `/tasks/${encodeURIComponent(op.entityId)}`,
      body,
      headers: { ...headers, ...ifMatch(context.version), ...recorded },
    }
  }

  if (op.entity === BUG_ENTITY) {
    if (step.kind === 'create') {
      const body = { ...payload.input, relatedTaskId: resolved(normalized(payload.input.relatedTaskId)) }
      return { key, method: 'POST', path: `/projects/${project}/bugs`, body, headers }
    }
    if (!context.bugKey) throw new SyncPlanError('not_on_phone', SYNC_MESSAGES.notOnPhone)
    const path = `/bugs/${encodeURIComponent(context.bugKey)}`
    if (step.kind === 'patch') {
      return { key, method: 'PATCH', path, body: step.fields, headers: { ...headers, ...ifMatch(context.version) } }
    }
    const { action, note, from } = step.transition
    return {
      key,
      method: 'POST',
      path: `${path}/transitions`,
      body: { action, expectedStatus: from, note: note ?? '' },
      headers: { ...headers, ...ifMatch(context.version) },
    }
  }

  if (op.entity === TEST_RESULT_ENTITY) {
    const { input, base } = payload
    const handoff = input.handoff ? { ...input.handoff, taskId: resolved(input.handoff.taskId) } : null
    const body = { status: input.status, notes: input.notes, links: input.links ?? [], handoff, closeBug: false }
    // Sent against the case as it was run, unless the person chose to send it anyway.
    if (base?.testCaseUpdatedAt && !op.progress?.sendAnyway) body.expectedTestCaseUpdatedAt = base.testCaseUpdatedAt
    return { key, method: 'POST', path: `/test-cases/${encodeURIComponent(payload.testCaseId)}/results`, body, headers }
  }
  throw new SyncPlanError('unknown', `DevFlow doesn’t know how to send a "${op.entity}" change.`)
}

export class SyncPlanError extends Error {
  constructor(code, message) {
    super(message)
    this.name = 'SyncPlanError'
    this.code = code
  }
}

/**
 * Whether the server's record (`current`) is already where this step would take it (someone made
 * the same change meanwhile): the step is then skipped, not sent again (a bug's step would be
 * refused, a task's moves would go back and forth).
 */
export function alreadyDone(op, step, current) {
  if (!current || step.kind === 'create') return false
  if (step.kind === 'patch') return Object.entries(step.fields).every(([field, value]) => same(current[field], value))
  if (step.kind === 'status') {
    const moves = statusMoves(op.payload.original?.status, op.payload.changes.status)
    return moves.indexOf(current.status) >= moves.indexOf(step.status)
  }
  const transitions = op.payload.transitions ?? []
  const reached = transitions.findIndex((transition) => transition.to === current.status)
  return reached >= transitions.indexOf(step.transition)
}

/**
 * What the server's answer to a step means for the phone: the version for the next step, the
 * fields now known to be on the server, the records to keep, and a draft's server id.
 * @returns {{ version, known, records: Array<{ name, record, full? }>, mapping: object|null }}
 */
export function readAnswer(op, step, data, known = {}) {
  // The API's answer, or not something to keep (the change may be on the server: Retry asks again, same key).
  const record = op.entity === TEST_RESULT_ENTITY ? data?.result : data
  if (!record || typeof record !== 'object' || typeof record.id !== 'string' || !record.id) {
    throw new SyncPlanError('malformed', SYNC_MESSAGES.malformed)
  }
  if (op.entity === TEST_RESULT_ENTITY) {
    const records = [{ name: 'test_results', record: data.result }]
    if (data.bugTask) records.push({ name: 'tasks', record: data.bugTask })
    return {
      version: null,
      known,
      records,
      mapping: { localId: op.entityId, entity: TEST_RESULT_ENTITY, serverId: data.result.id, serverKey: null },
    }
  }
  const next = { ...known }
  if (step.kind === 'patch') Object.assign(next, step.fields)
  if (step.kind === 'status') next.status = step.status
  if (step.kind === 'transition') next.status = step.transition.to
  const name = op.entity === BUG_ENTITY ? 'bugs' : 'tasks'
  return {
    version: Number.isInteger(data.version) ? data.version : null,
    known: next,
    records: [{ name, record: data, full: op.entity === BUG_ENTITY }],
    mapping:
      step.kind === 'create' ? { localId: op.entityId, entity: op.entity, serverId: data.id, serverKey: data.key ?? null } : null,
  }
}

// ---------- Conflicts ----------

/** The server values an update was made against: each changed field's original, and a bug's status. */
export function baseValues(op) {
  const values = { ...(op.payload.original ?? {}) }
  if (op.entity === BUG_ENTITY && op.payload.transitions?.length) values.status = op.payload.baseStatus
  return values
}

/**
 * The fields the server changed that this operation also changes (its remaining ones): [] when the
 * change can go on top of `current` by itself. `known`: what earlier steps of this operation already
 * set on the server (they don't count as someone else's change).
 */
export function conflictingFields(op, current, known = {}) {
  const base = { ...baseValues(op), ...known }
  const { changes = {} } = op.payload
  const remaining = new Set(planSteps(op).slice(op.progress?.done ?? 0).flatMap((step) => {
    if (step.kind === 'patch') return Object.keys(step.fields)
    return ['status']
  }))
  const conflicts = []
  for (const field of remaining) {
    if (!Object.hasOwn(base, field)) continue
    const mine = field === 'status' && op.entity === BUG_ENTITY ? op.payload.transitions.at(-1)?.to : changes[field]
    if (!same(current?.[field], base[field]) && !same(current?.[field], mine)) conflicts.push(field)
  }
  return conflicts
}

/**
 * The rows of the conflict screen: [{ field, mine, server, base, conflicting }] for each change
 * the operation makes (the server's values only for those fields, nothing else of the record).
 */
export function conflictRows(op, current) {
  if (!current || op.entity === TEST_RESULT_ENTITY) return []
  const conflicting = new Set(conflictingFields({ ...op, progress: { done: 0 } }, current))
  const base = baseValues(op)
  const rows = Object.entries(op.payload.changes ?? {}).map(([field, mine]) => ({
    field, mine, server: current[field] ?? null, base: base[field] ?? null, conflicting: conflicting.has(field),
  }))
  if (op.entity === BUG_ENTITY && op.payload.transitions?.length) {
    rows.push({
      field: 'status',
      mine: op.payload.transitions.at(-1).to,
      server: current.status ?? null,
      base: op.payload.baseStatus ?? null,
      conflicting: conflicting.has('status'),
    })
  }
  return rows
}

/**
 * A conflict resolved by the person: the change to send instead, made against the server's record
 * as it is now (`current`), with only the changes they kept (`keep`: field names, 'status' for a
 * task's status or a bug's workflow steps). { payload, baseVersion }, or null when nothing is kept.
 * A bug's steps are kept only from the status the server has now.
 */
export function resolvedChange(op, current, keep) {
  const kept = new Set(keep)
  const { changes = {}, transitions = [] } = op.payload
  const nextChanges = {}
  const original = {}
  for (const [field, value] of Object.entries(changes)) {
    if (!kept.has(field)) continue
    if (field === 'status' && op.entity === TASK_ENTITY && same(current?.status, value)) continue
    nextChanges[field] = value
    original[field] = normalized(current?.[field])
  }
  const baseVersion = Number.isInteger(current?.version) ? current.version : null
  if (op.entity === TASK_ENTITY) {
    if (!Object.keys(nextChanges).length) return null
    return { payload: { changes: nextChanges, original }, baseVersion }
  }
  let nextTransitions = []
  if (kept.has('status')) {
    const from = transitions.findIndex((transition) => transition.from === current?.status)
    if (from >= 0) nextTransitions = transitions.slice(from)
  }
  if (!Object.keys(nextChanges).length && !nextTransitions.length) return null
  return {
    payload: {
      baseUpdatedAt: current?.updatedAt ?? null,
      baseStatus: current?.status ?? null,
      changes: nextChanges,
      original,
      transitions: nextTransitions,
    },
    baseVersion,
  }
}

// ---------- Failures ----------

/**
 * What a failed request means: { kind, message, retryAfter, stopsRun } with kind
 *   'transient'     no answer, a timeout, 5xx, 429, a lock or the same key still running: retried
 *                   later; `stopsRun` when the server as a whole isn't answering (no answer, a
 *                   timeout, 429, 502/503/504, an answer that isn't the API's), so the run stops
 *                   instead of hammering it; another 5xx is this change's, and the next one goes
 *   'session'       401: the sign-in ended; everything stops
 *   'authorization' 403: this person may not (any more)
 *   'conflict'      409 version_conflict: changed on the server meanwhile (error.current)
 *   'permanent'     anything else the server refused (validation, workflow, gone), or a change or an
 *                   answer DevFlow can't handle: kept for the person, never retried by itself
 *   'local'         the phone's database failed: the run stops (the change is tried again next run)
 * A 403 or 404 without the API's code (a proxy, a wrong address) isn't the server's refusal: no answer.
 */
export function classifyFailure(error) {
  const transient = (message, retryAfter = null, stopsRun = true) => ({ kind: 'transient', message, retryAfter, stopsRun })
  if (error?.name === 'SyncPlanError') {
    return { kind: error.code === 'dependency' ? 'dependency' : 'permanent', message: error.message, retryAfter: null }
  }
  if (error?.name === 'LocalDatabaseError') return { kind: 'local', message: error.message, retryAfter: null }
  if (error?.name !== 'ApiError') return { kind: 'permanent', message: SYNC_MESSAGES.unexpected, retryAfter: null }
  const { status, code, retryAfter = null } = error
  if (status === 0) return transient(SYNC_MESSAGES.unreachable)
  if (status === 401) return { kind: 'session', message: error.message, retryAfter: null }
  if ((status === 403 || status === 404) && !code) return transient(SYNC_MESSAGES.unreachable)
  if (status === 403) return { kind: 'authorization', message: error.message || SYNC_MESSAGES.forbidden, retryAfter: null }
  if (status === 404) return { kind: 'permanent', message: SYNC_MESSAGES.notFound, retryAfter: null }
  if (status === 409) {
    if (code === 'version_conflict') return { kind: 'conflict', message: SYNC_MESSAGES.conflict, retryAfter: null }
    if (code === 'write_conflict' || code === 'idempotency_in_progress') return transient(SYNC_MESSAGES.serverError, retryAfter, false)
    return { kind: 'permanent', message: error.message, retryAfter: null }
  }
  if (status === 429) return transient(SYNC_MESSAGES.rateLimited, retryAfter)
  if (status >= 500) return transient(SYNC_MESSAGES.serverError, retryAfter, [502, 503, 504].includes(status))
  const fieldErrors = Object.values(error.errors ?? {}).filter(Boolean)
  return { kind: 'permanent', message: [error.message, ...fieldErrors].filter(Boolean).join(' '), retryAfter: null }
}

/**
 * When to try again after `attempts` failed tries (ISO time), or null when the person retries it
 * (MAX_ATTEMPTS reached; `limited: false` for no answer at all, which never counts against it:
 * the phone was just out of reach). Exponential, with jitter; never sooner than Retry-After.
 */
export function nextAttemptAt(attempts, { retryAfter = null, now = Date.now(), random = Math.random, limited = true } = {}) {
  if (limited && attempts >= MAX_ATTEMPTS) return null
  const exponential = Math.min(BACKOFF_MAX_MS, BACKOFF_BASE_MS * 2 ** Math.max(0, attempts - 1))
  const delay = Math.max(exponential * (0.5 + random() * 0.5), (retryAfter ?? 0) * 1000)
  return new Date(now + delay).toISOString()
}

/**
 * Whether a run takes this operation now. A manual run, or one right after reconnecting or the app
 * coming back (`retryNow`), takes every retryable one; otherwise only when its backoff is over.
 */
export function isDue(op, { now = Date.now(), manual = false, retryNow = false } = {}) {
  if (op.status === SYNC_STATUS.PENDING || op.status === SYNC_STATUS.BLOCKED_DEPENDENCY) return true
  if (op.status !== SYNC_STATUS.FAILED_RETRYABLE) return false
  if (manual || retryNow) return true
  return Boolean(op.nextAttemptAt) && Date.parse(op.nextAttemptAt) <= now
}

/**
 * How a record's change shows on the record (Step 9 badges): 'local' (saved on this device,
 * offline), 'pending', 'syncing', 'retrying', 'failed', 'conflict', 'access', or null (nothing to
 * show: no change, or it was sent). `op`: the record's change in the queue, if read; `pending`: the
 * page knows of one (shown until the queue says more).
 */
export function recordSyncState(op, { offline = false, pending = false } = {}) {
  if (!op) return pending ? (offline ? 'local' : 'pending') : null
  switch (op.status) {
    case SYNC_STATUS.SYNCING: return 'syncing'
    case SYNC_STATUS.CONFLICT: return 'conflict'
    case SYNC_STATUS.BLOCKED_AUTHORIZATION: return 'access'
    case SYNC_STATUS.FAILED_PERMANENT: return 'failed'
    case SYNC_STATUS.FAILED_RETRYABLE: return op.nextAttemptAt ? 'retrying' : 'failed'
    default: return offline ? 'local' : 'pending' // waiting, or waiting for another change
  }
}

/** Whether the person has to do something about it (shown under Sync). */
export function needsAttention(op) {
  return [
    SYNC_STATUS.CONFLICT,
    SYNC_STATUS.BLOCKED_AUTHORIZATION,
    SYNC_STATUS.BLOCKED_DEPENDENCY,
    SYNC_STATUS.FAILED_PERMANENT,
  ].includes(op.status) || (op.status === SYNC_STATUS.FAILED_RETRYABLE && !op.nextAttemptAt)
}
