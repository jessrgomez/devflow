/*
 * Minutes of Meeting (MeetingMinutes.vue and its editor). Pure functions. The API applies the same
 * limits (backend MinutesRules) and is the one that decides; these explain problems before saving.
 *
 * Content shape (MinutesContent): title, date, startTime, endTime ("HH:mm"), timeZone, organizerId,
 * meetingType, attendeeIds, objectives, agenda [{ title, notes }], discussion, observations, decisions
 * (lists of text), actionItems [{ id, title, description, ownerId, priority, dueDate, status, taskId }],
 * nextMeetingDate, nextMeetingTime, nextMeetingNote.
 */

export const MINUTES_LIMITS = {
  title: 120,
  text: 4000,
  entry: 1000,
  list: 50,
  agenda: 30,
  agendaNotes: 2000,
  items: 50,
  itemTitle: 200,
  itemDescription: 2000,
  note: 500,
}

export const MINUTES_STATUS = {
  draft: { label: 'Draft', tone: 'amber' },
  published: { label: 'Published', tone: 'teal' },
  revised: { label: 'Revised', tone: 'blue' },
  archived: { label: 'Archived', tone: 'neutral' },
}

export const ITEM_STATUSES = [
  { value: 'open', label: 'Open' },
  { value: 'in_progress', label: 'In progress' },
  { value: 'done', label: 'Done' },
  { value: 'cancelled', label: 'Cancelled' },
]

export const ITEM_PRIORITIES = [
  { value: 'critical', label: 'Critical' },
  { value: 'high', label: 'High' },
  { value: 'medium', label: 'Medium' },
  { value: 'low', label: 'Low' },
]

export const itemStatusLabel = (status) => ITEM_STATUSES.find((option) => option.value === status)?.label ?? status
export const minutesStatusMeta = (status) => MINUTES_STATUS[status] ?? { label: status, tone: 'neutral' }

/** An editable copy of content (from the template, a draft or a revision), with every list present. */
export function editableContent(content = {}) {
  return {
    title: content.title ?? '',
    date: content.date ?? null,
    startTime: content.startTime ?? '',
    endTime: content.endTime ?? '',
    timeZone: content.timeZone ?? '',
    organizerId: content.organizerId ?? null,
    meetingType: content.meetingType ?? 'general',
    attendeeIds: [...(content.attendeeIds ?? [])],
    objectives: content.objectives ?? '',
    agenda: (content.agenda ?? []).map((entry) => ({ title: entry.title ?? '', notes: entry.notes ?? '' })),
    discussion: [...(content.discussion ?? [])],
    observations: [...(content.observations ?? [])],
    decisions: [...(content.decisions ?? [])],
    actionItems: (content.actionItems ?? []).map((item) => ({ ...emptyItem(), ...item })),
    nextMeetingDate: content.nextMeetingDate ?? '',
    nextMeetingTime: content.nextMeetingTime ?? '',
    nextMeetingNote: content.nextMeetingNote ?? '',
  }
}

export function emptyItem() {
  return { id: null, title: '', description: '', ownerId: null, priority: 'medium', dueDate: '', status: 'open', taskId: null }
}

/**
 * What's sent: trimmed, empty values as null. Blank entries are sent too and the API drops them, so the
 * positions in its errors ("actionItems.2.title") are the form's.
 */
export function contentForSave(form) {
  const text = (value) => String(value ?? '').trim()
  const orNull = (value) => (text(value) ? text(value) : null)
  const entries = (list) => list.map(text)
  return {
    title: text(form.title),
    startTime: orNull(form.startTime),
    endTime: orNull(form.endTime),
    organizerId: form.organizerId || null,
    attendeeIds: [...new Set(form.attendeeIds)],
    objectives: text(form.objectives),
    agenda: form.agenda.map((entry) => ({ title: text(entry.title), notes: text(entry.notes) })),
    discussion: entries(form.discussion),
    observations: entries(form.observations),
    decisions: entries(form.decisions),
    actionItems: form.actionItems
      .map((item) => ({
        id: item.id || null,
        title: text(item.title),
        description: text(item.description),
        ownerId: item.ownerId || null,
        priority: item.priority || 'medium',
        dueDate: orNull(item.dueDate),
        status: item.status || 'open',
        taskId: item.taskId || null,
      })),
    nextMeetingDate: orNull(form.nextMeetingDate),
    nextMeetingTime: orNull(form.nextMeetingTime),
    nextMeetingNote: text(form.nextMeetingNote),
  }
}

/** Problems to fix before saving, by field ("actionItems.2.title"), as the API reports them. */
export function validateMinutes(form) {
  const errors = {}
  const content = contentForSave(form)
  const L = MINUTES_LIMITS
  if (!content.title) errors.title = 'Give the minutes a title.'
  else if (content.title.length > L.title) errors.title = `Keep the title under ${L.title} characters.`
  if (content.startTime && content.endTime && content.endTime < content.startTime) {
    errors.endTime = 'The meeting can’t end before it starts.'
  }
  if (content.objectives.length > L.text) errors.objectives = `Keep this under ${L.text} characters.`
  form.agenda.forEach((entry, index) => {
    const title = String(entry.title ?? '').trim()
    const notes = String(entry.notes ?? '').trim()
    if (!title && notes) errors[`agenda.${index}.title`] = 'Give this topic a title, or remove it.'
    else if (title.length > L.title) errors[`agenda.${index}.title`] = `Keep a topic under ${L.title} characters.`
    if (notes.length > L.agendaNotes) errors[`agenda.${index}.notes`] = `Keep a topic's notes under ${L.agendaNotes} characters.`
  })
  if (content.agenda.filter((entry) => entry.title || entry.notes).length > L.agenda) {
    errors.agenda = `Keep the agenda to ${L.agenda} topics.`
  }
  for (const field of ['discussion', 'observations', 'decisions']) {
    form[field].forEach((entry, index) => {
      if (String(entry ?? '').trim().length > L.entry) errors[`${field}.${index}`] = `Keep each entry under ${L.entry} characters.`
    })
    if (content[field].filter(Boolean).length > L.list) errors[field] = `Keep this list to ${L.list} entries.`
  }
  form.actionItems.forEach((item, index) => {
    const title = String(item.title ?? '').trim()
    const used = title || String(item.description ?? '').trim() || item.ownerId || item.taskId
    if (used && !title) errors[`actionItems.${index}.title`] = 'Say what needs doing.'
    else if (title.length > L.itemTitle) errors[`actionItems.${index}.title`] = `Keep it under ${L.itemTitle} characters.`
    if (String(item.description ?? '').trim().length > L.itemDescription) {
      errors[`actionItems.${index}.description`] = `Keep the description under ${L.itemDescription} characters.`
    }
  })
  const usedItems = content.actionItems.filter((item) => item.title || item.description || item.ownerId || item.taskId)
  if (usedItems.length > L.items) errors.actionItems = `Keep it to ${L.items} action items.`
  if (content.nextMeetingNote.length > L.note) errors.nextMeetingNote = `Keep this under ${L.note} characters.`
  if (content.nextMeetingDate && form.date && content.nextMeetingDate < form.date) {
    errors.nextMeetingDate = 'The next meeting can’t be before this one.'
  }
  return errors
}

/** "Thu, Dec 3" for a "YYYY-MM-DD" meeting date. */
export function minutesDateLabel(date) {
  const [year, month, day] = date.split('-').map(Number)
  return new Date(year, month - 1, day).toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric' })
}

/** The label for a date in the date picker: "Thu, Dec 3 · Published (rev. 2)". */
export function dateOptionLabel(entry, today) {
  const parts = [minutesDateLabel(entry.date)]
  if (entry.date > today) parts.push('next')
  if (entry.minutes) {
    const meta = minutesStatusMeta(entry.minutes.status)
    parts.push(entry.minutes.revision > 1 ? `${meta.label} (rev. ${entry.minutes.revision})` : meta.label)
  } else if (entry.files?.length) {
    parts.push(entry.files.length === 1 ? 'Document' : `${entry.files.length} documents`)
  }
  return parts.join(' · ')
}

/** The date to show first: one asked for (?minutes=), else the latest that has minutes or met. */
export function initialMinutesDate(dates, requested, today) {
  if (requested && dates.some((entry) => entry.date === requested)) return requested
  const withMinutes = dates.find((entry) => entry.minutes || entry.files?.length)
  if (withMinutes) return withMinutes.date
  return dates.find((entry) => entry.date <= today)?.date ?? dates[0]?.date ?? null
}

/** The action item's status as shown: a linked task's own status, otherwise the item's. */
export function itemProgress(item, progressById, tasks) {
  const task = item.taskId ? tasks?.[item.taskId] : null
  if (task) return { status: task.status, followsTask: true, label: humanStatus(task.status) }
  const status = progressById?.[item.id]?.status ?? item.status
  return { status, followsTask: false, label: itemStatusLabel(status) }
}

function humanStatus(status) {
  const text = String(status ?? '').replace(/_/g, ' ')
  return text.charAt(0).toUpperCase() + text.slice(1)
}

/** The API's errors laid over the form's own, keyed by field. */
export function apiFieldErrors(err) {
  return err?.errors && typeof err.errors === 'object' ? { ...err.errors } : {}
}
