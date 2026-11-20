import { computed, nextTick, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getStatusMeta } from '@/constants/taskMeta.js'
import { taskLabel } from '@/offline/taskChanges.js'
import { useToastStore } from '@/stores/toastStore.js'

/** After a change saved only on the phone (Android app, offline). */
const SAVED_ON_PHONE = 'It hasn’t been sent to the server yet.'
/** After changing a task back offline: nothing of it is waiting to be sent any more. */
const UNDONE_ON_PHONE = 'the changes saved on this phone were undone.'

/**
 * Everything a board page does besides showing the board, shared by the
 * project board and My Tasks:
 *   - task details open from the URL (?task=WEB-142), so links and Back work
 *   - the create/edit task form
 *   - status changes from drag and drop or the details panel
 *   - feedback: toasts on the board, inline messages inside the details panel
 *     (toasts would be hidden behind the open panel)
 *
 * @param board  The object returned by useTaskList().
 * @param {Object} options
 * @param {(task) => string} options.removedMessage  Shown when a saved task no longer belongs on this board.
 */
/**
 * @param {object} options
 *   moveDenial(task, status): '' or why the person can't move the task there (the development
 *   flow); the move is then explained without calling the API.
 */
export function useTaskBoardActions(board, { removedMessage, moveDenial = () => '' }) {
  const route = useRoute()
  const router = useRouter()
  const toast = useToastStore()

  // ---------- Task details (driven by the URL) ----------
  const openTaskKey = computed(() =>
    typeof route.query.task === 'string' ? route.query.task.toUpperCase() : '',
  )
  const openTask = computed(
    () => board.tasks.value.find((task) => task.key === openTaskKey.value) ?? null,
  )

  function taskLink(task) {
    return { query: { ...route.query, task: task.key } }
  }

  async function closeTaskDetails() {
    const closedKey = openTaskKey.value
    const query = { ...route.query }
    delete query.task
    await router.replace({ query })
    await nextTick()

    // The dialog returns focus to the card that opened it. If that card was
    // re-rendered (e.g. it moved to another column), focus is left on the
    // closed dialog or the page body instead, so focus the card's new copy.
    const active = document.activeElement
    const focusWasLost =
      !active || active === document.body || Boolean(active.closest('dialog:not([open])'))
    if (focusWasLost) {
      document.querySelector(`[data-task-key="${closedKey}"]`)?.focus()
    }
  }

  const detailsFeedback = ref(null)
  watch(openTaskKey, () => {
    detailsFeedback.value = null
  })

  /** Inside the open details panel, show the message there; otherwise use a toast. */
  function notify(tone, message) {
    if (openTaskKey.value) detailsFeedback.value = { tone, message }
    else toast[tone](message)
  }

  // ---------- Status changes ----------
  const savingStatusTaskId = ref(null)

  async function changeStatus({ task, status }) {
    const newLabel = getStatusMeta(status).label
    const label = taskLabel(task)
    const denial = moveDenial(task, status)
    if (denial) {
      notify('error', `${label} stays in ${getStatusMeta(task.status).label}. ${denial}`)
      return
    }
    savingStatusTaskId.value = task.id
    try {
      const saved = await board.moveTask(task.id, status)
      if (saved?.revertedLocally) notify('success', `${label} is back in ${newLabel}, as on the server: ${UNDONE_ON_PHONE}`)
      else notify('success', `${label} moved to ${newLabel}.${saved?.pendingSync ? ` ${SAVED_ON_PHONE}` : ''}`)
    } catch (err) {
      const oldLabel = getStatusMeta(task.status).label
      notify('error', `Couldn't move ${label}, so it stays in ${oldLabel}. ${err.message}`)
    } finally {
      savingStatusTaskId.value = null
    }
  }

  // ---------- Create / edit form ----------
  const taskForm = reactive({ open: false, task: null })

  function openCreateTask() {
    taskForm.task = null
    taskForm.open = true
  }

  function openEditTask(task) {
    taskForm.task = task
    taskForm.open = true
  }

  function closeTaskForm() {
    taskForm.open = false
  }

  /** Called by TaskFormDialog. Throws on failure so the form can show the error. */
  async function submitTask({ projectId, ...fields }) {
    if (taskForm.task) {
      const saved = await board.editTask(taskForm.task.id, fields)
      const stillOnBoard = board.tasks.value.some((task) => task.id === saved.id)
      if (!stillOnBoard) {
        closeTaskDetails()
        toast.info(removedMessage(saved))
      } else if (saved.revertedLocally) {
        notify('success', `${taskLabel(saved)} matches the server again: ${UNDONE_ON_PHONE}`)
      } else if (saved.pendingSync) {
        notify('success', `Saved your changes to ${taskLabel(saved)} on this phone. ${SAVED_ON_PHONE}`)
      } else {
        notify('success', `Saved changes to ${saved.key}.`)
      }
      return saved
    }

    const created = await board.addTask(projectId, fields)
    if (created.localDraft) {
      // Not created on the server: no key yet, and nothing is claimed.
      toast.success(`Saved the new task on this phone. ${SAVED_ON_PHONE}`) // no record contents in notifications
      return created
    }
    const onBoard = board.tasks.value.some((task) => task.id === created.id)
    toast.success(onBoard ? `Created ${created.key}.` : `Created ${created.key}. ${removedMessage(created)}`)
    return created
  }

  return {
    openTaskKey,
    openTask,
    taskLink,
    closeTaskDetails,
    detailsFeedback,
    savingStatusTaskId,
    changeStatus,
    taskForm,
    openCreateTask,
    openEditTask,
    closeTaskForm,
    submitTask,
  }
}
