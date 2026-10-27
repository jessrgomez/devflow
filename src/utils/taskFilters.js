/*
 * Filtering and grouping tasks for the boards. Pure functions (no Vue).
 *
 * Filter values come from the URL query, so they are plain strings:
 *   q         text search on title and key
 *   assignee  'me' | 'unassigned' | a user id
 *   priority  a priority key
 *   type      a task type key
 *   project   a project id (My Tasks only)
 * An empty string means "no filter".
 */
import { TASK_STATUSES, getPriorityMeta } from '@/constants/taskMeta.js'

function matchesAssignee(task, assignee, currentUserId) {
  if (!assignee) return true
  if (assignee === 'me') return task.assigneeId === currentUserId
  if (assignee === 'unassigned') return !task.assigneeId
  return task.assigneeId === assignee
}

function matchesSearch(task, query) {
  if (!query) return true
  const needle = query.trim().toLowerCase()
  return task.title.toLowerCase().includes(needle) || task.key.toLowerCase().includes(needle)
}

export function filterTasks(tasks, filters, { currentUserId } = {}) {
  return tasks.filter(
    (task) =>
      matchesSearch(task, filters.q) &&
      matchesAssignee(task, filters.assignee, currentUserId) &&
      (!filters.priority || task.priority === filters.priority) &&
      (!filters.type || task.type === filters.type) &&
      (!filters.project || task.projectId === filters.project),
  )
}

/** Highest priority first, then earliest due date (none last), then key. */
export function compareForBoard(a, b) {
  const byPriority = getPriorityMeta(a.priority).rank - getPriorityMeta(b.priority).rank
  if (byPriority !== 0) return byPriority
  if (a.dueDate !== b.dueDate) {
    if (!a.dueDate) return 1
    if (!b.dueDate) return -1
    return a.dueDate.localeCompare(b.dueDate)
  }
  return a.key.localeCompare(b.key, undefined, { numeric: true })
}

/** One column per workflow status, in workflow order. */
export function groupTasksByStatus(tasks) {
  return TASK_STATUSES.map((status) => ({
    ...status,
    tasks: tasks.filter((task) => task.status === status.key).sort(compareForBoard),
  }))
}
