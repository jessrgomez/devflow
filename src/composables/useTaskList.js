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
 */
export function useTaskList(source, fetcher, { belongs = () => true } = {}) {
  const { data, status, error, reload, refresh } = useAsyncData(source, fetcher)
  const tasks = computed(() => data.value ?? [])

  function putTask(savedTask) {
    const others = tasks.value.filter((task) => task.id !== savedTask.id)
    const exists = others.length !== tasks.value.length

    if (!belongs(savedTask)) {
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
  function receiveTask(savedTask) {
    if (status.value !== 'success') return // the load in progress will include it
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
    const created = await createTask(projectId, input)
    putTask(created)
    return created
  }

  async function editTask(taskId, changes) {
    const saved = await updateTask(taskId, changes)
    putTask(saved)
    return saved
  }

  /**
   * Status change from drag and drop or the details panel. The card moves
   * immediately (optimistic update) and moves back if the save fails.
   */
  async function moveTask(taskId, newStatus) {
    const original = tasks.value.find((task) => task.id === taskId)
    if (!original || original.status === newStatus) return original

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
