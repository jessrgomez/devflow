/*
 * Meeting templates: a project's saved meeting setups. The meeting form (MeetingFormDialog) edits one in
 * its template mode, and fills a new meeting in from one ("Start from"). The rules are the meeting form's
 * (validateMeetingForm), without a date, plus a name, what it's for and an optional usual start time.
 * The API checks them all again.
 */
import { agendaFormItems, dateAndTimeIn, localTimeZone, toMeetingPayload, validateMeetingForm } from './meetingValidation.js'

export const TEMPLATE_NAME_MAX = 80
export const TEMPLATE_PURPOSE_MAX = 500
export const TEMPLATES_MAX = 50

const START_TIME = /^([01]\d|2[0-3]):[0-5]\d$/
/** A Monday far ahead: the meeting rules want a date, and a template has none. */
const ANY_WEEKDAY = '2030-01-07'

/** The form's values for a template (an existing one, or a new one's starting values). */
export function templateFormValues(template = null) {
  return {
    name: template?.name ?? '',
    purpose: template?.purpose ?? '',
    title: template?.title ?? '',
    agenda: template?.agenda ?? '',
    date: '',
    time: template?.startTime ?? '',
    timeZone: template?.timeZone ?? localTimeZone(),
    durationMinutes: template?.durationMinutes ?? 30,
    repeat: template?.repeat ?? 'none',
    allMembers: template?.allMembers ?? true,
    attendeeIds: [...(template?.attendeeIds ?? [])],
    url: template?.url ?? '',
    agendaItems: agendaFormItems(template?.agendaItems),
    meetingType: template?.meetingType ?? 'general',
    sprintId: '',
  }
}

/** A new template's starting values from a meeting ("Save as template"): its setup, named after it. */
export function templateFromMeeting(meeting) {
  return {
    name: meeting.title,
    purpose: '',
    meetingType: meeting.meetingType ?? 'general',
    title: meeting.title,
    agenda: meeting.agenda ?? '',
    agendaItems: meeting.agendaItems ?? [],
    durationMinutes: meeting.durationMinutes,
    repeat: meeting.repeat,
    startTime: dateAndTimeIn(meeting.startsAt, meeting.timeZone).time,
    timeZone: meeting.timeZone,
    allMembers: meeting.allMembers,
    attendeeIds: meeting.attendeeIds ?? [],
    url: meeting.url ?? '',
  }
}

/**
 * What a template fills in on a new meeting's form: everything but the date (yours to choose). Its start
 * time when it has one, else the time already in the form. People who left the project aren't invited.
 */
export function meetingFormFromTemplate(template, { memberIds = [], time = '' } = {}) {
  return {
    title: template.title,
    agenda: template.agenda ?? '',
    time: template.startTime || time,
    timeZone: template.timeZone,
    durationMinutes: template.durationMinutes,
    repeat: template.repeat,
    allMembers: template.allMembers,
    attendeeIds: (template.attendeeIds ?? []).filter((id) => memberIds.includes(id)),
    url: template.url ?? '',
    agendaItems: agendaFormItems(template.agendaItems),
    meetingType: template.meetingType ?? 'general',
    sprintId: '',
  }
}

/** The template form's errors: the meeting rules without a date, then the template's own. */
export function validateTemplateForm(form, { memberIds = [] } = {}) {
  const errors = validateMeetingForm(
    { ...form, date: ANY_WEEKDAY, time: START_TIME.test(form.time) ? form.time : '09:00' },
    { memberIds, timeChanged: false },
  )
  delete errors.startsAt
  const name = form.name.trim()
  if (!name) errors.name = 'Enter a name for the template.'
  else if (name.length > TEMPLATE_NAME_MAX) errors.name = `Keep the name under ${TEMPLATE_NAME_MAX} characters.`
  if (form.purpose.trim().length > TEMPLATE_PURPOSE_MAX) errors.purpose = `Keep it under ${TEMPLATE_PURPOSE_MAX} characters.`
  if (form.time && !START_TIME.test(form.time)) errors.startTime = 'Enter a time like 09:30, or leave it empty.'
  return errors
}

/** POST /api/projects/{projectId}/meeting-templates body (and PUT /api/meeting-templates/{id}). */
export function toTemplatePayload(form) {
  const meeting = toMeetingPayload({ ...form, date: ANY_WEEKDAY, time: form.time || '09:00' })
  delete meeting.startsAt
  return {
    name: form.name.trim(),
    purpose: form.purpose.trim(),
    meetingType: form.meetingType || 'general',
    ...meeting,
    startTime: form.time || null,
  }
}
