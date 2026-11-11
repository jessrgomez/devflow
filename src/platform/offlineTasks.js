/*
 * Android app: My Tasks on this phone (Step 5). Imported only in the app (composables/useLocalTasks.js).
 *
 * - Online: the list the server sends is kept (the tasks assigned to the person, their projects
 *   being the ones the server let them see), replacing the previous one.
 * - Offline: that list is read back, with the changes made offline on top (offline/taskChanges.js).
 * - Changes made offline go only into the pending-operations queue; nothing is sent (Step 8).
 *
 * Everything runs through offlineSession.withLocalData: one step at a time, in order with signing
 * in and out, and never for someone who isn't signed in any more. `isCurrent` says whether
 * `userId` is still the person signed in when the step runs.
 */
import { LocalDatabaseError } from '@/offline/database.js'
import { TASK_ENTITY, draftOperation, isDraftId, mergeChange, newDraftId } from '@/offline/taskChanges.js'
import { withLocalData } from './offlineSession.js'

const ASSIGNED_TASKS = 'assigned_tasks'

/** Online: keeps the list the server just sent. Resolves to when (ISO time). */
export function cacheAssignedTasks(userId, tasks, isCurrent) {
  return withLocalData(userId, (local) => local.replaceAssignedTasks(tasks), isCurrent)
}

/** Offline: { tasks, operations, cachedAt }: the tasks as last kept, all pending changes, and when the list was kept. */
export function readAssignedTasks(userId, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const tasks = await local.list('tasks', { assigneeId: userId })
      // Bug changes too (Step 6): a bug assigned to the person shows its column as changed offline.
      const operations = await local.pendingOperations()
      const synced = await local.getSyncState(ASSIGNED_TASKS)
      return { tasks, operations, cachedAt: synced?.syncedAt ?? null }
    },
    isCurrent,
  )
}

/**
 * The changes waiting to be sent, in order: to tasks, and to bugs (Step 6), which are tasks on the
 * board too and stay locked there until theirs are sent.
 */
export function pendingTaskOperations(userId, isCurrent) {
  return withLocalData(userId, (local) => local.pendingOperations(), isCurrent)
}

/** How many changes of any kind are waiting to be sent (signing out deletes them). */
export function countPendingChanges(userId, isCurrent) {
  return withLocalData(userId, async (local) => (await local.pendingOperations()).length, isCurrent)
}

/** A new task saved on this phone: resolves to its create operation. */
export function saveTaskDraft(userId, { projectId, input }, isCurrent) {
  const id = newDraftId()
  return withLocalData(
    userId,
    (local) => local.changePendingOperation(TASK_ENTITY, id, () => draftOperation({ projectId, input, reporterId: userId })),
    isCurrent,
  )
}

/**
 * A change to a kept task or a draft, merged into its pending operation. Resolves to
 * { operation, server }: the operation as kept (null when nothing differs from the server any
 * more) and the server's copy of the task (null for a draft).
 */
export function saveTaskChange(userId, taskId, changes, isCurrent) {
  return withLocalData(
    userId,
    async (local) => {
      const draft = isDraftId(taskId)
      const server = draft ? null : await local.get('tasks', taskId)
      if (!draft && !server) {
        throw new LocalDatabaseError('not_found', 'This task isn’t saved on this phone any more.')
      }
      const operation = await local.changePendingOperation(TASK_ENTITY, taskId, (existing) => {
        if (draft && !existing) throw new LocalDatabaseError('not_found', 'This draft isn’t on this phone any more.')
        return mergeChange(existing, server, changes)
      })
      return { operation, server }
    },
    isCurrent,
  )
}
