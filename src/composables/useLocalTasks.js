/*
 * Tasks with the Android app's local data (Step 5): pass it to useTaskList as `local`.
 *
 *   const local = useLocalTasks()
 *   const board = useTaskList(source, (userId) => local.loadAssigned(userId), { belongs, local })
 *
 * - In a browser: loadAssigned is fetchAssignedTasks, and nothing else does anything.
 * - In the app, online: the server's list, which My Tasks also keeps on the phone, with any change
 *   still waiting to be sent shown on top. Such a task can't be changed online until it's sent
 *   (Step 8), on any page: before each online change, the phone's queue is read again
 *   (assertEditable), and when it can't be read, nothing is changed.
 * - In the app, offline (My Tasks): the list as last kept, with the changes made offline on top.
 *   New tasks, edits and status changes are saved on the phone only (offline/taskChanges.js has
 *   the rules); nothing is sent to the server.
 *
 * What is offered offline follows the permissions the server last sent (the offline snapshot);
 * they are provisional, and the server checks every change again when it is sent.
 */
import { computed, ref, shallowRef } from 'vue'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { BUG_ENTITY, withBugChangesOnTask } from '@/offline/bugChanges.js'
import {
  OPERATIONS,
  PENDING_MESSAGES,
  TASK_ENTITY,
  draftTask,
  withChanges,
  withPending,
} from '@/offline/taskChanges.js'
import { isNativeApp } from '@/platform/platform.js'
import { fetchAssignedTasks } from '@/services/taskService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useSyncStore } from '@/stores/syncStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { NEW_TASK_STATUSES } from '@/utils/taskWorkflow.js'
import { ERROR_MESSAGES, localSaveMessage, logDiagnostic } from '@/utils/errorMessages.js'
import { usePermissions } from './usePermissions.js'

const loadNative = () => import('@/platform/offlineTasks.js')

// Shared by every page: the signed-in person's task changes waiting to be sent, as last read.
// `unreadable`: the last read failed, so it isn't known which tasks have changes. `userId`: whose
// they are (someone else signing in starts from nothing, as in useLocalBugs).
const shared = { userId: null, operations: shallowRef([]), unreadable: ref(false) }

/** An error to show: what went wrong on the phone, and that nothing was saved. */
function notSaved(error) {
  if (error?.code === 'signed_out') return error
  logDiagnostic('Saving on this phone', error)
  return new Error(localSaveMessage(error), { cause: error })
}

/**
 * How many changes made offline are waiting to be sent, for `userId`: 0 in a browser, null when
 * the phone can't tell (then assume there may be some). Signing out deletes them.
 */
export async function countPendingChanges(userId) {
  if (!isNativeApp() || !userId) return 0
  try {
    return await (await loadNative()).countPendingChanges(userId)
  } catch {
    return null
  }
}

export function useLocalTasks() {
  const auth = useAuthStore()
  const workspace = useWorkspaceStore()
  const perms = usePermissions()
  const enabled = isNativeApp()
  if (shared.userId !== (auth.user?.id ?? null)) {
    shared.userId = auth.user?.id ?? null
    shared.operations.value = []
    shared.unreadable.value = false
  }

  /** When the list was last kept on the phone (ISO time), or null. */
  const cachedAt = ref(null)

  const offline = computed(() => enabled && auth.isOffline)
  const operations = shared.operations
  // The queue as last read online has bug changes too (Step 6): they lock their bug here as well.
  const taskOperations = computed(() => operations.value.filter((op) => op.entity === TASK_ENTITY))
  const updates = computed(
    () => new Map(taskOperations.value.filter((op) => op.operation === OPERATIONS.UPDATE).map((op) => [op.entityId, op])),
  )
  const bugUpdates = computed(
    () =>
      new Map(
        operations.value
          .filter((op) => op.entity === BUG_ENTITY && op.operation === OPERATIONS.UPDATE)
          .map((op) => [op.entityId, op]),
      ),
  )
  const pendingIds = computed(() => new Set(operations.value.map((op) => op.entityId)))
  const pendingCount = computed(() => taskOperations.value.length)

  /** The tasks with the pending changes on top: the tasks' own, and a bug's (Issues & Bugs, Step 6). */
  function withAllPending(tasks, ops) {
    const bugOps = new Map(ops.filter((op) => op.entity === BUG_ENTITY && op.operation === OPERATIONS.UPDATE).map((op) => [op.entityId, op]))
    return withPending(tasks, ops).map((task) =>
      task.type === 'bug' && bugOps.has(task.id) ? withBugChangesOnTask(task, bugOps.get(task.id)) : task,
    )
  }

  const signedInAs = (userId) => () => auth.user?.id === userId
  // Offline, only projects of the snapshot; online the server already decided which tasks to send.
  const visible = (tasks) => tasks.filter((task) => Boolean(workspace.projectsById[task.projectId]))

  /** Reads the phone's queue again (online). A failure leaves everything locked (fail closed). */
  async function refreshPending(userId = auth.user?.id) {
    if (!enabled || !userId) return
    try {
      operations.value = await (await loadNative()).pendingTaskOperations(userId, signedInAs(userId))
      shared.unreadable.value = false
    } catch (error) {
      shared.unreadable.value = true
      console.warn('Changes saved on this phone couldn’t be read:', error?.code ?? '', error?.message ?? error)
    }
  }

  async function loadAssigned(userId) {
    if (!enabled) return fetchAssignedTasks(userId)
    const local = await loadNative()
    if (auth.isOffline) {
      let saved
      try {
        saved = await local.readAssignedTasks(userId, signedInAs(userId))
      } catch (error) {
        logDiagnostic('Reading this phone’s saved data', error)
        throw new Error(ERROR_MESSAGES.localLoadFailed, { cause: error })
      }
      operations.value = saved.operations
      shared.unreadable.value = false
      cachedAt.value = saved.cachedAt
      return visible(withAllPending(saved.tasks, saved.operations))
    }
    const tasks = await fetchAssignedTasks(userId)
    try {
      cachedAt.value = await local.cacheAssignedTasks(userId, tasks, signedInAs(userId))
    } catch (error) {
      console.warn('My Tasks: not kept on this phone:', error?.code ?? '', error?.message ?? error)
    }
    return withPendingOnline(tasks)
  }

  /**
   * Online, a list from the server with this phone's unsent changes on top (drafts of the shown
   * projects included, or of `projectId` only). In a browser, the list as it is.
   */
  async function withPendingOnline(tasks, { projectId } = {}) {
    if (!enabled) return tasks
    await refreshPending()
    const shown = withAllPending(tasks, operations.value)
    return shown.filter(
      (task) => !task.localDraft || (projectId ? task.projectId === projectId : Boolean(workspace.projectsById[task.projectId])),
    )
  }

  /** A task from the server (live update), with its pending change on top. */
  function overlay(task) {
    const op = updates.value.get(task.id)
    if (op) return withChanges(task, op)
    const bugOp = task.type === 'bug' ? bugUpdates.value.get(task.id) : null
    return bugOp ? withBugChangesOnTask(task, bugOp) : task
  }

  /** Whether the queue, as last read, has a change of this task (or id). */
  const hasPending = (taskOrId) => pendingIds.value.has(typeof taskOrId === 'string' ? taskOrId : taskOrId?.id)

  /** Why this task can't be changed here and now because of local data ('' if it can). */
  function editDenial(taskOrId) {
    if (!enabled || !taskOrId) return ''
    if (offline.value) return taskOrId.type === 'bug' ? PENDING_MESSAGES.bugOffline : ''
    if (shared.unreadable.value) return PENDING_MESSAGES.unreadableOnline
    return hasPending(taskOrId) ? PENDING_MESSAGES.lockedOnline : ''
  }

  /** Online, before changing a task on the server: refuses (throws) if it has unsent changes. */
  async function assertEditable(taskOrId) {
    if (!enabled || offline.value) return
    await refreshPending()
    const denial = editDenial(taskOrId)
    if (denial) throw new Error(denial)
  }

  function rememberOperation(entityId, op) {
    const others = operations.value.filter((existing) => existing.entityId !== entityId)
    operations.value = op ? [...others, op] : others
    useSyncStore().refresh() // the top bar's count and each record's badge come from the queue (Step 9)
  }

  /** Offline: a new task saved on the phone (a draft). Resolves to the draft as the board shows it. */
  async function addTask(projectId, input) {
    const userId = auth.user?.id
    if (!workspace.projectsById[projectId] || !auth.canIn(projectId, PROJECT_PERMISSIONS.CREATE_TASKS)) {
      throw new Error('You can’t create tasks in this project.')
    }
    if (input.type === 'bug') throw new Error('Report bugs in Issues & Bugs: it works offline too.')
    if (!NEW_TASK_STATUSES.includes(input.status)) throw new Error('A new task starts in To do or In progress.')
    if (input.assigneeId && input.assigneeId !== userId) throw new Error(PENDING_MESSAGES.assigneeOffline)
    let op
    try {
      op = await (await loadNative()).saveTaskDraft(userId, { projectId, input }, signedInAs(userId))
    } catch (error) {
      throw notSaved(error)
    }
    rememberOperation(op.entityId, op)
    return draftTask(op)
  }

  /**
   * Offline: a change to a task (or a draft) saved on the phone. Resolves to the task as the board
   * shows it now; `revertedLocally` when it matches the server's copy again (nothing left to send).
   */
  async function editTask(task, changes) {
    const userId = auth.user?.id
    // The same permission the board checks to offer the change (drafts included).
    if (!workspace.projectsById[task.projectId] || !auth.canIn(task.projectId, PROJECT_PERMISSIONS.UPDATE_TASKS)) {
      throw new Error('You can’t change tasks in this project.')
    }
    if (task.type === 'bug') throw new Error(PENDING_MESSAGES.bugOffline)
    if ('type' in changes && changes.type !== task.type) throw new Error('A task’s type can’t change.')
    if ('assigneeId' in changes && (changes.assigneeId || null) !== (task.assigneeId ?? null)) {
      throw new Error(PENDING_MESSAGES.assigneeOffline)
    }
    if ('status' in changes && changes.status !== task.status) {
      const denial = perms.moveDenial(task, changes.status)
      if (denial) throw new Error(denial)
    }
    let saved
    try {
      saved = await (await loadNative()).saveTaskChange(userId, task.id, changes, signedInAs(userId))
    } catch (error) {
      throw notSaved(error)
    }
    const { operation, server } = saved
    rememberOperation(task.id, operation)
    if (!operation) return { ...server, revertedLocally: true }
    return operation.operation === OPERATIONS.CREATE ? draftTask(operation) : withChanges(server, operation)
  }

  return {
    enabled,
    offline,
    cachedAt,
    pendingCount,
    loadAssigned,
    withPendingOnline,
    overlay,
    hasPending,
    editDenial,
    assertEditable,
    addTask,
    editTask,
  }
}
