/*
 * Meeting-to-task linking: the tasks, stories and bugs a meeting is about. Pure functions.
 *
 * Linked item (GET /api/meetings/{id}/work-items):
 *   taskId, projectId, key, title, type (story | task | bug), status (the board's), bugStatus and
 *   severity (bugs only, else null), priority, assigneeId, dueDate ("YYYY-MM-DD" or null),
 *   linkedBy, linkedAt
 * Candidates for the pickers are the project's tasks (GET /api/projects/{id}/tasks) and its bugs
 * (GET /api/bugs?projectId=...): both have id, key, title, status, priority and assigneeId.
 */

/** At most this many in one link request (the API's limit). */
export const LINK_BATCH_MAX = 50

/** The linked items split for the two lists: { tasks: stories and tasks, bugs }, each in link order. */
export function groupWorkItems(items = []) {
  return {
    tasks: items.filter((item) => item.type !== 'bug'),
    bugs: items.filter((item) => item.type === 'bug'),
  }
}

/**
 * The picker's list: matches `query` (key or title, any case), `status` ('' for any) and `assigneeId`
 * ('' for anyone, 'unassigned' for nobody). Already linked ones stay in the list (shown as linked).
 */
export function filterCandidates(candidates = [], { query = '', status = '', assigneeId = '' } = {}) {
  const words = query.trim().toLowerCase().split(/\s+/).filter(Boolean)
  return candidates.filter((item) => {
    const text = `${item.key} ${item.title}`.toLowerCase()
    if (!words.every((word) => text.includes(word))) return false
    if (status && item.status !== status) return false
    if (assigneeId === 'unassigned') return !item.assigneeId
    return !assigneeId || item.assigneeId === assigneeId
  })
}

/** The project's tasks and stories the Link Task picker offers (bugs have their own picker). */
export function taskCandidates(projectTasks = []) {
  return projectTasks.filter((task) => task.type !== 'bug' && !task.localDraft)
}

/** Toggles an id in the selection (a new array); never more than LINK_BATCH_MAX. */
export function toggleSelected(selected, id) {
  if (selected.includes(id)) return selected.filter((value) => value !== id)
  return selected.length >= LINK_BATCH_MAX ? selected : [...selected, id]
}

/** "2 tasks", "1 bug", for the confirm button and the toast. */
export function countLabel(count, kind) {
  const one = kind === 'bugs' ? 'issue or bug' : 'task'
  const many = kind === 'bugs' ? 'issues and bugs' : 'tasks'
  return `${count} ${count === 1 ? one : many}`
}

/** The task's meetings for "Related meetings": upcoming ones (with a next start) first, then the rest. */
export function splitTaskMeetings(meetings = []) {
  return {
    upcoming: meetings.filter((meeting) => !meeting.cancelledAt && meeting.occurrences?.length),
    past: meetings.filter((meeting) => meeting.cancelledAt || !meeting.occurrences?.length),
  }
}
