/*
 * Display metadata for task fields. Keeping labels and badge tones here
 * (instead of inside components) means every screen shows a status the
 * same way, and the backend only needs to send the raw keys.
 */

/** Workflow order matters: it is used for sorting and the sprint breakdown. */
export const TASK_STATUSES = [
  { key: 'todo', label: 'To do', tone: 'neutral' },
  { key: 'in_progress', label: 'In progress', tone: 'blue' },
  { key: 'in_review', label: 'In review', tone: 'violet' },
  { key: 'qa', label: 'In QA', tone: 'amber' },
  { key: 'done', label: 'Done', tone: 'teal' },
]

export const TASK_PRIORITIES = [
  { key: 'critical', label: 'Critical', tone: 'red', rank: 0 },
  { key: 'high', label: 'High', tone: 'orange', rank: 1 },
  { key: 'medium', label: 'Medium', tone: 'blue', rank: 2 },
  { key: 'low', label: 'Low', tone: 'neutral', rank: 3 },
]

export const TASK_TYPES = [
  { key: 'story', label: 'Story', icon: 'bookmark', color: 'var(--color-teal-700)' },
  { key: 'task', label: 'Task', icon: 'check-square', color: 'var(--color-primary-600)' },
  { key: 'bug', label: 'Bug', icon: 'bug', color: 'var(--tone-red-fg)' },
]

const UNKNOWN = { label: 'Unknown', tone: 'neutral', icon: 'flag', rank: 99 }

function findByKey(list, key) {
  return list.find((item) => item.key === key) ?? { ...UNKNOWN, key }
}

export const getStatusMeta = (key) => findByKey(TASK_STATUSES, key)
export const getPriorityMeta = (key) => findByKey(TASK_PRIORITIES, key)
export const getTypeMeta = (key) => findByKey(TASK_TYPES, key)
