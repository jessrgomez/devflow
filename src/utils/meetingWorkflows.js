/*
 * Developer & QA meeting workflows (Daily Standup, Bug Review, Sprint Review): the pure parts the
 * Meetings page and its sections share. The counts themselves come from the API (from the records);
 * nothing here works a figure out from records that aren't there.
 */
import { AGENDA_TEMPLATES, DECISION_CHANGE_LABELS } from '@/constants/meetingTypes.js'
import { emptyAgendaItem } from '@/utils/meetingValidation.js'

/** A meeting's kind; meetings from before the kinds (and the demo app's) are plain ones. */
export const meetingTypeOf = (meeting) => meeting?.meetingType ?? 'general'

/** Is this person invited (everyone on the project, or the people chosen)? */
export function invites(meeting, userId, memberIds = []) {
  if (!userId) return false
  return meeting.allMembers ? memberIds.includes(userId) : (meeting.attendeeIds ?? []).includes(userId)
}

/** The meetings a Meetings page view shows: all, the ones you're invited to, or one kind. */
export function filterMeetings(meetings, view, { userId = null, memberIds = [] } = {}) {
  if (!view || view === 'all') return meetings
  if (view === 'mine') return meetings.filter((meeting) => invites(meeting, userId, memberIds))
  return meetings.filter((meeting) => meetingTypeOf(meeting) === view)
}

/** A kind's agenda to start a new meeting with, as the form's items. */
export function agendaTemplate(type) {
  return (AGENDA_TEMPLATES[type] ?? []).map((title) => ({ ...emptyAgendaItem(), title }))
}

/**
 * Choosing another kind for a NEW meeting replaces its agenda with the new kind's only while the
 * agenda is empty or still exactly the old kind's template (nothing typed is ever overwritten).
 */
export function replacesAgenda(items, previousType) {
  if (!items.length) return true
  const template = AGENDA_TEMPLATES[previousType] ?? []
  return (
    items.length === template.length &&
    items.every((item, index) => item.title === template[index] && !item.description.trim() && !String(item.minutes).trim())
  )
}

/** The form's kind and sprint as the API takes them (a sprint only for a Sprint Review). */
export function meetingTypeFields(form) {
  const meetingType = form.meetingType || 'general'
  return { meetingType, sprintId: meetingType === 'sprint_review' ? form.sprintId || null : null }
}

/** The kind's own form rule: a Sprint Review is about one of the project's sprints. */
export function validateMeetingType(form, sprints) {
  if (form.meetingType !== 'sprint_review') return {}
  if (!sprints.length) return { sprintId: 'This project has no sprints yet, so there’s no sprint to review.' }
  if (!form.sprintId) return { sprintId: 'Choose the sprint to review.' }
  if (!sprints.some((sprint) => sprint.id === form.sprintId)) return { sprintId: 'Choose a sprint of this project.' }
  return {}
}

/** The sprint running on this day (the latest to start), else the latest to start: a sensible default. */
export function defaultSprint(sprints, today = new Date()) {
  const day = isoDay(today)
  const running = sprints.filter((sprint) => sprint.startDate <= day && sprint.endDate >= day)
  return (running[0] ?? sprints[0])?.id ?? ''
}

/** "2026-12-04" in the viewer's own calendar. */
export function isoDay(date) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

/** "Fri, Dec 4" for a standup day ("2026-12-04"), read as that calendar day wherever the viewer is. */
export function formatStandupDay(day) {
  const [year, month, date] = day.split('-').map(Number)
  return new Date(year, month - 1, date).toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' })
}

/** The signed-in user's update in a standup day (null when they haven't posted one). */
export const myUpdate = (standup, userId) => standup?.updates?.find((update) => update.userId === userId) ?? null

/** The standup form's values for an update (or a new one). */
export function standupForm(update) {
  return {
    yesterday: update?.yesterday ?? '',
    today: update?.today ?? '',
    notes: update?.notes ?? '',
    needsHelp: update?.needsHelp ?? false,
    completedTaskIds: (update?.completedTasks ?? []).map((task) => task.taskId),
    todayTaskIds: (update?.todayTasks ?? []).map((task) => task.taskId),
  }
}

/** The tasks a standup picker offers: the person's own first, then the rest; never drafts not on the server. */
export function standupTaskOptions(tasks, userId) {
  const onServer = tasks.filter((task) => !task.localDraft)
  const mine = onServer.filter((task) => task.assigneeId === userId)
  const others = onServer.filter((task) => task.assigneeId !== userId)
  return [...mine, ...others]
}

/** The bugs a Bug Review list shows for its filters: status, severity, "reopened" (reopened at least once). */
export function filterReviewedBugs(bugs, { status = '', severity = '' } = {}) {
  return bugs.filter((bug) => {
    if (status === 'reopened' ? bug.reopenCount < 1 : status && bug.status !== status) return false
    if (severity && bug.severity !== severity) return false
    return true
  })
}

/** "Apply severity, priority and developer to WEB-147": what applying the decision changes. */
export function decisionChangesText(changes) {
  const words = (changes ?? []).map((change) => DECISION_CHANGE_LABELS[change] ?? change)
  if (!words.length) return ''
  if (words.length === 1) return words[0]
  return `${words.slice(0, -1).join(', ')} and ${words[words.length - 1]}`
}

/** Done of the sprint's tasks, in percent; null when the sprint has none (nothing to divide). */
export function sprintPercent(progress) {
  if (!progress?.total) return null
  return Math.round((progress.done / progress.total) * 100)
}

/** "80% (8 of 10 executed)", or "Not run yet" when no test ran: tests not run never count. */
export function passRateText(qa) {
  if (!qa) return ''
  if (qa.passRate == null) return 'No tests run yet'
  return `${qa.passRate}% (${qa.passed} of ${qa.executed} executed)`
}

/** "3 people" / "1 person". */
export const peopleCount = (count) => `${count} ${count === 1 ? 'person' : 'people'}`
