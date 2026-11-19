/*
 * Offline My Tasks (Android app, Step 5): the rules for changes made without the server. Pure
 * functions, no storage (the queue is in localRepository.js, its use in platform/offlineTasks.js).
 *
 * - The server's copy of a task stays as the server sent it (the `tasks` table). A change made
 *   offline lives only in the pending-operations queue and is shown on top of that copy, so a
 *   refresh from the server never overwrites it.
 * - One pending operation per task: later edits merge into it, keeping the server version the
 *   first edit started from (base_version). A field changed back to the server's value is no
 *   longer a change; when nothing differs any more, the operation goes.
 * - A task created offline is a draft: id `local-<uuid>`, no task key (the server makes it), only
 *   in the queue (a 'create' operation). Edits to a draft merge into that create payload.
 * - Offline, only these can change: title, description, priority, due date, story points, and the
 *   status (start, send to review, move back). The assignee can't (project membership is checked
 *   by the server), nor can passing review or QA (the server knows who worked on the task), nor
 *   anything about bugs (their own workflow: Issues & Bugs).
 *
 * Nothing here talks to the server; sending the queue is Step 8, and the server decides again.
 */
import { NEW_TASK_STATUSES, TASK_FLOW } from '@/utils/taskWorkflow.js'

export const TASK_ENTITY = 'task'
export const OPERATIONS = { CREATE: 'create', UPDATE: 'update' }

const LOCAL_ID_PREFIX = 'local-'

/** What can change offline (the status only through the moves below). */
export const OFFLINE_TASK_FIELDS = ['title', 'description', 'priority', 'dueDate', 'storyPoints', 'status']
/** What a draft is created with (the API's create fields). */
const CREATE_FIELDS = ['title', 'description', 'type', 'status', 'priority', 'assigneeId', 'dueDate', 'storyPoints']

export const PENDING_MESSAGES = {
  /** Online, until the queue is sent (Step 8: Sync, in the top bar). */
  lockedOnline:
    'This task has changes saved on this phone that haven’t been sent to the server yet, so it can’t be changed online until they’re sent. Send them with Sync, in the top bar.',
  unreadableOnline:
    'The changes saved on this phone couldn’t be read, so tasks can’t be changed right now. Try again, or restart DevFlow.',
  bugOffline: 'Bugs follow their own workflow: change this one on its page in Issues & Bugs.',
  assigneeOffline: 'Assigning work needs a connection: the server checks who is on the project.',
}

export const isDraftId = (id) => typeof id === 'string' && id.startsWith(LOCAL_ID_PREFIX)

export function newDraftId(uuid = globalThis.crypto.randomUUID()) {
  return `${LOCAL_ID_PREFIX}${uuid}`
}

/**
 * What a draft is called on the board and in links (?task=DRAFT-1A2B3C4D) until the server gives
 * it a key. Never a project key: it can't be mistaken for one, and it is never sent.
 */
export function draftKey(id) {
  return `DRAFT-${id.slice(LOCAL_ID_PREFIX.length, LOCAL_ID_PREFIX.length + 8).toUpperCase()}`
}

/** How a task is named in messages: its key, or "the draft “Title”" for one saved on this phone. */
export function taskLabel(task) {
  return task?.localDraft ? `The draft “${task.title}”` : (task?.key ?? 'This task')
}

// '' and null are the same "nothing" (the form sends '' for an empty description).
const normalized = (value) => (value === '' || value === undefined ? null : value)
const same = (a, b) => normalized(a) === normalized(b)
const pick = (source, fields) =>
  Object.fromEntries(fields.filter((field) => Object.hasOwn(source ?? {}, field)).map((field) => [field, source[field]]))

/** The create operation for a draft. */
export function draftOperation({ projectId, input, reporterId }) {
  return {
    operation: OPERATIONS.CREATE,
    payload: { projectId, reporterId, input: pick(input, CREATE_FIELDS) },
    baseVersion: null,
  }
}

/** A draft as the board shows it (like the API's task, with no key, sprint or version). */
export function draftTask(op) {
  const { projectId, reporterId, input } = op.payload
  return {
    id: op.entityId,
    key: draftKey(op.entityId),
    projectId,
    sprintId: null,
    releaseId: null,
    title: input.title,
    description: input.description ?? '',
    type: input.type,
    status: input.status,
    priority: input.priority,
    assigneeId: input.assigneeId ?? null,
    dueDate: input.dueDate ?? null,
    storyPoints: input.storyPoints ?? null,
    reporterId,
    createdAt: op.createdAt,
    updatedAt: op.updatedAt,
    version: null,
    localDraft: true,
    pendingSync: true,
    pendingSince: op.updatedAt,
  }
}

/**
 * The server's task with an update operation's changes on top. updatedAt stays the server's (live
 * updates compare it); pendingSince is when it was last changed on this phone.
 */
export function withChanges(task, op) {
  return { ...task, ...op.payload.changes, pendingSync: true, pendingSince: op.updatedAt }
}

/**
 * The tasks to show: the server's, each with its pending change on top, then the drafts.
 * Operations of other kinds of data are ignored.
 */
export function withPending(tasks, operations) {
  const updates = new Map()
  const drafts = []
  for (const op of operations) {
    if (op.entity !== TASK_ENTITY) continue
    if (op.operation === OPERATIONS.CREATE) drafts.push(draftTask(op))
    else if (op.operation === OPERATIONS.UPDATE) updates.set(op.entityId, op)
  }
  return [...tasks.map((task) => (updates.has(task.id) ? withChanges(task, updates.get(task.id)) : task)), ...drafts]
}

/**
 * The task's pending operation after `changes` (only OFFLINE_TASK_FIELDS count), or null when it
 * no longer differs from the server's copy (the operation is then removed).
 *
 * @param {object|null} existing  the task's pending operation, if any
 * @param {object|null} server    the server's copy of the task (null for a draft)
 * @param {object} changes
 */
export function mergeChange(existing, server, changes) {
  const picked = pick(changes, OFFLINE_TASK_FIELDS)
  if (existing?.operation === OPERATIONS.CREATE) {
    const input = { ...existing.payload.input, ...picked }
    return { operation: OPERATIONS.CREATE, payload: { ...existing.payload, input }, baseVersion: null }
  }
  if (!server) throw new TypeError('An update needs the server’s copy of the task.')
  const { changes: merged, original } = mergeFieldChanges(existing?.payload, server, picked)
  if (!Object.keys(merged).length) return null
  return {
    operation: OPERATIONS.UPDATE,
    payload: { changes: merged, original },
    baseVersion: existing ? existing.baseVersion : (Number.isInteger(server.version) ? server.version : null),
  }
}

/**
 * Field changes merged into an update's { changes, original } (tasks and bugs alike). `original`
 * keeps each changed field's server value from when it was first changed offline (for Step 8 to
 * compare). A field changed back is no longer a change, but only while the server still has that
 * value too: if someone changed it on the server meanwhile, the value typed here is a change of its own.
 */
export function mergeFieldChanges(previous, server, picked) {
  const original = { ...(previous?.original ?? {}) }
  const changes = { ...(previous?.changes ?? {}) }
  for (const [field, value] of Object.entries(picked)) {
    if (!Object.hasOwn(original, field)) original[field] = normalized(server[field])
    changes[field] = value
  }
  for (const field of Object.keys(changes)) {
    if (same(changes[field], original[field]) && same(server[field], original[field])) {
      delete changes[field]
      delete original[field]
    }
  }
  return { changes, original }
}

/**
 * Offline, why the task can't move to `to` ('' when the offline rules allow it; the usual rules,
 * taskMoveDenial, still apply on top).
 */
export function offlineMoveDenial(task, to) {
  if (!task || task.status === to) return ''
  if (task.type === 'bug') return PENDING_MESSAGES.bugOffline
  if (task.localDraft && !NEW_TASK_STATUSES.includes(to)) {
    return 'A task saved on this phone stays in To do or In progress until it’s sent to the server.'
  }
  const from = TASK_FLOW.indexOf(task.status)
  const target = TASK_FLOW.indexOf(to)
  if (target > from && (to === 'qa' || to === 'done')) {
    return 'Passing review or QA needs the server (it checks who worked on the task), so it waits until you’re back online.'
  }
  return ''
}
