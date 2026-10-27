/*
 * Pure functions that turn raw project data into dashboard numbers and lists.
 * No Vue, no API calls: easy to unit test, and they keep working unchanged
 * when the mock data is swapped for real API responses.
 */
import { TASK_STATUSES, getPriorityMeta } from '@/constants/taskMeta.js'
import { daysUntil, parseLocalDate } from './dates.js'

const URGENT_PRIORITIES = ['critical', 'high']
const DUE_SOON_DAYS = 7

export const isOpenTask = (task) => task.status !== 'done'

function isOverdue(task, now) {
  return Boolean(task.dueDate) && daysUntil(task.dueDate, now) < 0
}

/** Overdue tasks count as "due this week" too: they still need attention now. */
function isDueThisWeek(task, now) {
  return Boolean(task.dueDate) && daysUntil(task.dueDate, now) <= DUE_SOON_DAYS
}

const countWhere = (items, predicate) => items.filter(predicate).length
const sumPoints = (tasks) => tasks.reduce((total, task) => total + (task.storyPoints ?? 0), 0)

/** Counts for the dashboard summary cards. `userId` is the signed-in user. */
export function computeTaskSummary(tasks, userId, now = new Date()) {
  const openTasks = tasks.filter(isOpenTask)
  const myOpenTasks = openTasks.filter((task) => task.assigneeId === userId)
  const openBugs = openTasks.filter((task) => task.type === 'bug')

  return {
    assignedCount: myOpenTasks.length,
    assignedDueThisWeekCount: countWhere(myOpenTasks, (task) => isDueThisWeek(task, now)),
    assignedOverdueCount: countWhere(myOpenTasks, (task) => isOverdue(task, now)),
    inProgressCount: countWhere(tasks, (task) => task.status === 'in_progress'),
    inReviewCount: countWhere(tasks, (task) => task.status === 'in_review'),
    awaitingQaCount: countWhere(tasks, (task) => task.status === 'qa'),
    openBugCount: openBugs.length,
    urgentBugCount: countWhere(openBugs, (task) => URGENT_PRIORITIES.includes(task.priority)),
  }
}

/** Pass rate is passed / executed. "Not run" cases don't count against it. */
export function computeQaSummary(qaSummary) {
  if (!qaSummary) return null

  const { passed, failed, blocked, notRun, lastRunAt } = qaSummary
  const executed = passed + failed + blocked
  const passRate = executed > 0 ? Math.round((passed / executed) * 1000) / 10 : null

  return { passRate, passed, failed, blocked, notRun, executed, total: executed + notRun, lastRunAt }
}

export const MY_TASK_FILTERS = [
  { key: 'open', label: 'All open' },
  { key: 'week', label: 'This week' },
  { key: 'overdue', label: 'Overdue' },
]

const MY_TASK_FILTER_RULES = {
  open: () => true,
  week: isDueThisWeek,
  overdue: isOverdue,
}

/** Earliest due date first (no due date last), then highest priority. */
function compareByDueDateThenPriority(a, b) {
  if (a.dueDate !== b.dueDate) {
    if (!a.dueDate) return 1
    if (!b.dueDate) return -1
    return a.dueDate.localeCompare(b.dueDate) // "YYYY-MM-DD" sorts correctly as text
  }
  return getPriorityMeta(a.priority).rank - getPriorityMeta(b.priority).rank
}

export function selectMyTasks(tasks, userId, filterKey = 'open', now = new Date()) {
  const matchesFilter = MY_TASK_FILTER_RULES[filterKey] ?? MY_TASK_FILTER_RULES.open

  return tasks
    .filter((task) => task.assigneeId === userId && isOpenTask(task) && matchesFilter(task, now))
    .sort(compareByDueDateThenPriority)
}

export function selectRecentTasks(tasks, limit = 6) {
  return [...tasks].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)).slice(0, limit)
}

export function computeSprintProgress(sprint, tasks, now = new Date()) {
  if (!sprint) return null

  const sprintTasks = tasks.filter((task) => task.sprintId === sprint.id)
  const doneTasks = sprintTasks.filter((task) => task.status === 'done')
  const totalPoints = sumPoints(sprintTasks)
  const donePoints = sumPoints(doneTasks)

  // Both the start and end dates are working days of the sprint, hence the +1.
  const totalDays = daysUntil(sprint.endDate, parseLocalDate(sprint.startDate)) + 1
  const daysLeft = Math.max(0, daysUntil(sprint.endDate, now))
  const daysSinceStart = -daysUntil(sprint.startDate, now)
  const currentDay = Math.min(totalDays, Math.max(1, daysSinceStart + 1))

  return {
    ...sprint,
    taskCount: sprintTasks.length,
    doneTaskCount: doneTasks.length,
    totalPoints,
    donePoints,
    percentDone: totalPoints > 0 ? Math.round((donePoints / totalPoints) * 100) : 0,
    totalDays,
    currentDay,
    daysLeft,
    breakdown: TASK_STATUSES.map((status) => ({
      ...status,
      count: countWhere(sprintTasks, (task) => task.status === status.key),
    })),
  }
}
