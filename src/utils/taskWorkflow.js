/*
 * The development flow on the task board (backend: task/TaskWorkflow.java), for the UI only:
 * which statuses to offer. The API checks every move again and also knows who worked on a task
 * before it was reassigned, which the UI doesn't.
 *
 *   To do -> In progress -> In review -> In QA -> Done
 *   - start, send to review: the assignee, anyone starting unassigned work, or a lead (tasks.assign)
 *   - pass review: tasks.review (Team Lead, Tech Lead), never the assignee
 *   - pass QA:     qa.verify (QA Engineers, Team Lead, Tech Lead), never the assignee
 *   - back to an earlier status: the stage's reviewer or QA, the assignee, or a lead
 *   - forward one step at a time, so review and QA aren't skipped
 * Bugs follow their own workflow (Issues & Bugs).
 */
export const TASK_FLOW = ['todo', 'in_progress', 'in_review', 'qa', 'done']

const LABELS = { todo: 'To do', in_progress: 'In progress', in_review: 'In review', qa: 'In QA', done: 'Done' }

/** New stories and tasks start before review and QA. */
export const NEW_TASK_STATUSES = ['todo', 'in_progress']

/**
 * Why this person can't move the task to `to`, or '' if they can.
 * @param {{ status: string, assigneeId?: string|null }} task
 * @param {{ userId: string, permissions: string[], restrictions?: string[] }} context
 *   permissions: the person's effective keys in the task's project; restrictions: their restricted keys
 */
export function taskMoveDenial(task, to, { userId, permissions = [], restrictions = [] }) {
  const from = TASK_FLOW.indexOf(task?.status)
  const target = TASK_FLOW.indexOf(to)
  if (from < 0 || target < 0 || from === target) return ''
  const has = (key) => permissions.includes(key)
  const hasOrOwns = (key, owner, base) => has(key) || (owner && has(base) && !restrictions.includes(key))
  const implementer = Boolean(userId) && task.assigneeId === userId
  const startsUnassigned = !task.assigneeId && task.status === 'todo'
  const drives = hasOrOwns('tasks.assign', implementer || startsUnassigned, 'tasks.update')

  if (target > from + 1) {
    return `Move it one step at a time: ${LABELS[TASK_FLOW[from + 1]]} comes next, so review and QA aren’t skipped.`
  }
  if (target === from + 1) {
    if (to === 'qa' || to === 'done') {
      if (implementer) return 'You worked on this task, so someone else has to approve this step.'
      if (to === 'qa') {
        return has('tasks.review') ? '' : 'Only the project’s Team Lead or Tech Lead can pass the technical review.'
      }
      return has('qa.verify') ? '' : 'Only the project’s QA Engineers, Team Lead or Tech Lead can pass QA.'
    }
    return drives ? '' : 'Only the assignee or a lead can move this task forward.'
  }
  const mayPassStage =
    (task.status === 'in_review' && has('tasks.review')) ||
    ((task.status === 'qa' || task.status === 'done') && has('qa.verify'))
  if (task.status === 'done') {
    return mayPassStage || has('tasks.assign') ? '' : 'Only QA or a lead can reopen a done task.'
  }
  return mayPassStage || drives ? '' : 'Only the assignee, a lead or the stage’s reviewer can send this task back.'
}

/** The statuses (other than the current one) this person may move the task to, in board order. */
export function allowedTaskStatuses(task, context) {
  return TASK_FLOW.filter((status) => status !== task?.status && !taskMoveDenial(task, status, context))
}
