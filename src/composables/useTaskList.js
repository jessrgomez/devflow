import { computed } from 'vue'
import { useAsyncData } from './useAsyncData.js'
import { useLiveEvents } from './useLiveEvents.js'
import { createTask, updateTask } from '@/services/taskService.js'

/**
 * A list of tasks for one board, plus the actions that change it.
 *
 *   const board = useTaskList(
 *     () => project.value?.id,
 *     (projectId) => fetchProjectTasks(projectId),
 *     { belongs: (task) => task.projectId === project.value?.id },
 *   )
 *
 * `belongs` decides whether a saved task still appears in this list
 * (e.g. reassigning a task to someone else removes it from My Tasks).
 * Actions throw when the save fails, so the caller can show the error.
 * Tasks other people save arrive live and are placed the same way.
 *
 * `local` (the Android app, useLocalTasks): offline, new tasks and changes are saved on the phone
 * instead of sent (My Tasks); online, a task with changes still waiting to be sent can't change,
 * and live updates keep those changes on top.
 */
export function useTaskList(source, fetcher, { belongs = () => true, local = null } = {}) {
  const { data, status, error, reload, refresh } = useAsyncData(source, fetcher)
  const tasks = computed(() => data.value ?? [])
  const offline = () => Boolean(local?.offline.value)

  async function refuseIfLocked(task) {
    if (local) await local.assertEditable(task)
  }

  function putTask(savedTask) {
    const others = tasks.value.filter((task) => task.id !== savedTask.id)
    const exists = others.length !== tasks.value.length

    // A draft saved on this phone stays where it was made (the next load shows it the same way).
    if (!savedTask.localDraft && !belongs(savedTask)) {
      data.value = others
    } else if (exists) {
      data.value = tasks.value.map((task) => (task.id === savedTask.id ? savedTask : task))
    } else {
      data.value = [...tasks.value, savedTask]
    }
  }

  /**
   * A task someone saved (or this user, in another tab or just now). Updates
   * can arrive out of order with this tab's own saves, so an older version
   * never replaces a newer one.
   */
  function receiveTask(serverTask) {
    if (status.value !== 'success') return // the load in progress will include it
    const savedTask = local ? local.overlay(serverTask) : serverTask
    const shown = tasks.value.find((task) => task.id === savedTask.id)
    if (shown && shown.updatedAt > savedTask.updatedAt) return
    if (!shown && !belongs(savedTask)) return
    putTask(savedTask)
  }

  useLiveEvents((event) => {
    if (event.type === 'task.saved') receiveTask(event.data)
    else if (event.type === 'resync') refresh()
  })

  async function addTask(projectId, input) {
    const created = offline() ? await local.addTask(projectId, input) : await createTask(projectId, input)
    putTask(created)
    return created
  }

  async function editTask(taskId, changes) {
    const task = tasks.value.find((item) => item.id === taskId)
    if (offline() && !task) throw new Error('This task isn’t on this board any more.')
    await refuseIfLocked(task ?? taskId)
    const saved = offline() ? await local.editTask(task, changes) : await updateTask(taskId, changes)
    putTask(saved)
    return saved
  }

  /**
   * Status change from drag and drop or the details panel. The card moves
   * immediately (optimistic update) and moves back if the save fails.
   * Offline it moves once the phone has saved it.
   */
  async function moveTask(taskId, newStatus) {
    const original = tasks.value.find((task) => task.id === taskId)
    if (!original || original.status === newStatus) return original
    await refuseIfLocked(original)
    if (offline()) {
      const saved = await local.editTask(original, { status: newStatus })
      putTask(saved)
      return saved
    }

    putTask({ ...original, status: newStatus })
    try {
      const saved = await updateTask(taskId, { status: newStatus })
      putTask(saved)
      return saved
    } catch (err) {
      putTask(original)
      throw err
    }
  }

  return { tasks, status, error, reload, addTask, editTask, moveTask }
}
