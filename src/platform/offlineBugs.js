/*
 * Android app: Issues & Bugs on this phone (Step 6). Imported only in the app
 * (composables/useLocalBugs.js).
 *
 * - Online: the bugs the server lists are kept (bugs table), merged with what is already kept
 *   (offline/bugChanges.js cachedBug): a whole project's list (every page) also forgets the bugs
 *   no longer in it; a bug's page keeps the whole bug.
 * - Offline: they are read back, with the changes made offline on top.
 * - Changes made offline go only into the pending-operations queue (entity 'bug'); nothing is
 *   sent (Step 8).
 *
 * Everything runs through offlineSession.withLocalData: one step at a time, in order with signing
 * in and out, and never for someone who isn't signed in any more. `isCurrent` says whether
 * `userId` is still the person signed in when the step runs.
 */
import { LocalDatabaseError } from '@/offline/database.js'
import {
  BUG_ENTITY,
  BUG_LIST_SYNC,
  addBugTransition,
  cachedBug,
  draftBugOperation,
  mergeBugChange,
} from '@/offline/bugChanges.js'
import { OPERATIONS, TASK_ENTITY, draftKey, isDraftId, newDraftId, withPending } from '@/offline/taskChanges.js'
import { withLocalData } from './offlineSession.js'

/**
 * Online: keeps bugs the server listed. `completeFor`: the projects whose whole list this is (every
 * page arrived), so their bugs not in it are forgotten and the time is noted; `since`: when the
 * list was first asked for (ISO time), so bugs kept after that stay. Resolves to when.
 */
export function cacheBugList(userId, bugs, { completeFor = null, since = null } = {}, isCurrent) {
  const complete = completeFor ? { projectIds: completeFor, syncEntity: BUG_LIST_SYNC, since } : null
  return withLocalData(userId, (local) => local.mergeRecords('bugs', bugs, cachedBug, { complete }), isCurrent)
}

/** Online: keeps a whole bug (its page), for reading and editing it offline. */
export function cacheBug(userId, bug, isCurrent) {
  return withLocalData(
    userId,
    (local) => local.mergeRecords('bugs', [bug], (existing, incoming) => cachedBug(existing, incoming, { full: true })),
    isCurrent,
  )
}

/**
 * Offline: { bugs, operations, syncedAt }: every bug kept, the changes to bugs waiting to be sent,
 * and when each of `projectIds` last had its whole list kept ({ projectId: ISO time }).
 */
export function readBugs(userId, projectIds, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const bugs = await local.list('bugs')
      const operations = await local.pendingOperations({ entity: BUG_ENTITY })
      const syncedAt = {}
      for (const projectId of projectIds) {
        const state = await local.getSyncState(BUG_LIST_SYNC, projectId)
        if (state) syncedAt[projectId] = state.syncedAt
      }
      return { bugs, operations, syncedAt }
    },
    isCurrent,
  )
}

/**
 * One bug by its key (WEB-145, or DRAFT-1A2B3C4D for one reported offline): { bug, operation }:
 * the server's copy kept (null for a draft, or when it isn't kept) and its pending operation.
 */
export function readBug(userId, key, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const operations = await local.pendingOperations({ entity: BUG_ENTITY })
      const wanted = String(key ?? '').toUpperCase()
      const draft = operations.find((op) => op.operation === OPERATIONS.CREATE && draftKey(op.entityId) === wanted)
      if (draft) return { bug: null, operation: draft }
      const [bug = null] = await local.list('bugs', { bugKey: wanted })
      return { bug, operation: bug ? (operations.find((op) => op.entityId === bug.id) ?? null) : null }
    },
    isCurrent,
  )
}

/** The changes to bugs waiting to be sent, in order. */
export function pendingBugOperations(userId, isCurrent) {
  return withLocalData(userId, (local) => local.pendingOperations({ entity: BUG_ENTITY }), isCurrent)
}

/** A bug reported on this phone: resolves to its create operation. */
export function saveBugDraft(userId, { projectId, input }, isCurrent) {
  const id = newDraftId()
  return withLocalData(
    userId,
    (local) => local.changePendingOperation(BUG_ENTITY, id, () => draftBugOperation({ projectId, input, reporterId: userId })),
    isCurrent,
  )
}

/** The bug's server copy (null for a draft), or not_found when neither it nor the draft is on the phone. */
async function serverCopy(local, bugId) {
  if (isDraftId(bugId)) return null
  const server = await local.get('bugs', bugId)
  if (!server) throw new LocalDatabaseError('not_found', 'This bug isn’t saved on this phone any more.')
  return server
}

function requireDraft(existing) {
  if (!existing) throw new LocalDatabaseError('not_found', 'This bug report isn’t on this phone any more.')
}

/**
 * A change to a kept bug or a draft, merged into its pending operation. Resolves to
 * { operation, server }: the operation as kept (null when nothing differs from the server any
 * more) and the server's copy (null for a draft).
 */
export function saveBugChange(userId, bugId, changes, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const server = await serverCopy(local, bugId)
      const operation = await local.changePendingOperation(BUG_ENTITY, bugId, (existing) => {
        if (!server) requireDraft(existing)
        return mergeBugChange(existing, server, changes)
      })
      return { operation, server }
    },
    isCurrent,
  )
}

/** A workflow step taken offline, added to the bug's pending operation: resolves to { operation, server }. */
export function saveBugStep(userId, bugId, { action, note = '' }, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const server = await serverCopy(local, bugId)
      const step = { id: globalThis.crypto.randomUUID(), action, note, at: new Date().toISOString() }
      const operation = await local.changePendingOperation(BUG_ENTITY, bugId, (existing) => {
        if (!server) requireDraft(existing)
        try {
          return addBugTransition(existing, server, step)
        } catch (error) {
          throw new LocalDatabaseError('invalid_step', error.message, error)
        }
      })
      return { operation, server }
    },
    isCurrent,
  )
}

/**
 * Offline, the tasks of a project kept on this phone (My Tasks', and the drafts made offline) that
 * a bug report can name as its related task: { id, key, title, type, status, localDraft }.
 */
export function readRelatedTasks(userId, projectId, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const tasks = await local.list('tasks', { projectId })
      const operations = await local.pendingOperations({ entity: TASK_ENTITY })
      return withPending(tasks, operations)
        .filter((task) => task.projectId === projectId && task.type !== 'bug')
        .map(({ id, key, title, type, status, localDraft = false }) => ({ id, key, title, type, status, localDraft }))
    },
    isCurrent,
  )
}
