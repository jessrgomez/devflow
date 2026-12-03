/*
 * Meeting form rules. The API checks the same rules with the same messages (backend
 * MeetingValidator); the people invited must be on the project there too.
 *
 * The form holds the start as a local date and time in the meeting's time zone (the creator's, by
 * default), which is what repeats follow: toMeetingPayload sends it as an instant (startsAt) plus
 * the zone (timeZone).
 */
import { checkMeetingLink } from './meetingLink.js'
import { isWeekdayIn, REPEATS, wallClock, zonedTime } from './meetingOccurrences.js'

export const MEETING_TITLE_MIN = 3
export const MEETING_TITLE_MAX = 80
export const MEETING_AGENDA_MAX = 2000
export const MEETING_DURATION_MIN = 5
export const MEETING_DURATION_MAX = 480

/** The lengths the form offers, in minutes. */
export const DURATION_OPTIONS = [15, 30, 45, 60, 90, 120]

export const REPEAT_OPTIONS = [
  { value: 'none', label: 'Doesn’t repeat' },
  { value: 'weekdays', label: 'Every weekday (Monday to Friday)' },
  { value: 'weekly', label: 'Every week' },
]

/** Region names (Asia/Manila, America/Argentina/Buenos_Aires) or UTC, as the API accepts them. */
const ZONE_PATTERN = /^(?:UTC|[A-Za-z]+(?:\/[A-Za-z0-9_+-]+){1,2})$/
const DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/
const TIME_PATTERN = /^(\d{2}):(\d{2})$/

/** The browser's time zone (Asia/Manila), or UTC when it has none the API accepts. */
export function localTimeZone() {
  try {
    const zone = Intl.DateTimeFormat().resolvedOptions().timeZone
    return isValidTimeZone(zone) ? zone : 'UTC'
  } catch {
    return 'UTC'
  }
}

export function isValidTimeZone(zone) {
  if (typeof zone !== 'string' || !ZONE_PATTERN.test(zone)) return false
  try {
    new Intl.DateTimeFormat('en-US', { timeZone: zone })
    return true
  } catch {
    return false
  }
}

/** The time zones the form offers: every zone the browser knows, else the local one and UTC. */
export function timeZoneOptions(current = localTimeZone()) {
  return [...new Set([current, ...supportedZones(), 'UTC'])].filter(isValidTimeZone)
}

function supportedZones() {
  try {
    return Intl.supportedValuesOf('timeZone')
  } catch {
    return []
  }
}

/**
 * The start as an instant (ms) from the form's date ("2026-12-07"), time ("09:30") and zone, or
 * null when any of them is missing or not a real date and time.
 */
export function startInstant({ date, time, timeZone }) {
  const d = DATE_PATTERN.exec(date ?? '')
  const t = TIME_PATTERN.exec(time ?? '')
  if (!d || !t || !isValidTimeZone(timeZone)) return null
  const [year, month, day] = [Number(d[1]), Number(d[2]), Number(d[3])]
  const [hour, minute] = [Number(t[1]), Number(t[2])]
  const check = new Date(Date.UTC(year, month - 1, day))
  if (check.getUTCMonth() !== month - 1 || check.getUTCDate() !== day || hour > 23 || minute > 59) return null
  return zonedTime({ year, month, day, hour, minute }, timeZone)
}

/** The form's date and time fields for an instant, in that zone: { date: "2026-12-07", time: "09:30" }. */
export function dateAndTimeIn(value, timeZone) {
  const wall = wallClock(value, timeZone)
  const pad = (n) => String(n).padStart(2, '0')
  return { date: `${wall.year}-${pad(wall.month)}-${pad(wall.day)}`, time: `${pad(wall.hour)}:${pad(wall.minute)}` }
}

/**
 * @param values { title, agenda, date, time, timeZone, durationMinutes, repeat, allMembers, attendeeIds, url }
 * @param options.memberIds    the project's members (the people who can be invited)
 * @param options.timeChanged  a new meeting, or its start, zone or repeat changed: it can't be in the past
 * @param options.now          for that check (ms)
 * @returns {Object} { field: message } (empty when valid). The start's field is "startsAt", as the API's.
 */
export function validateMeetingForm(values, { memberIds = [], timeChanged = true, now = Date.now() } = {}) {
  const errors = {}
  const title = values.title.trim()
  if (!title) errors.title = 'Enter a title.'
  else if (title.length < MEETING_TITLE_MIN) errors.title = `Use at least ${MEETING_TITLE_MIN} characters.`
  else if (title.length > MEETING_TITLE_MAX) errors.title = `Keep the title under ${MEETING_TITLE_MAX} characters.`

  if (values.agenda.trim().length > MEETING_AGENDA_MAX) {
    errors.agenda = `Keep the agenda under ${MEETING_AGENDA_MAX} characters.`
  }

  const zoneOk = isValidTimeZone(values.timeZone)
  if (!zoneOk) errors.timeZone = 'Choose a time zone.'
  const start = startInstant(values)
  if (!values.date || !values.time) errors.startsAt = 'Choose a date and time.'
  else if (zoneOk && start === null) errors.startsAt = 'Enter a valid date and time.'
  else if (start !== null && timeChanged && start < now) errors.startsAt = 'Choose a time that hasn’t passed.'

  const duration = Number(values.durationMinutes)
  if (!Number.isInteger(duration) || duration < MEETING_DURATION_MIN || duration > MEETING_DURATION_MAX) {
    errors.durationMinutes = 'Choose a length between 5 minutes and 8 hours.'
  }

  if (!REPEATS.includes(values.repeat)) errors.repeat = 'Choose how often it repeats.'
  else if (values.repeat === 'weekdays' && start !== null && !isWeekdayIn(start, values.timeZone)) {
    errors.startsAt ??= 'A weekday meeting starts on a weekday.'
  }

  if (!values.allMembers) {
    if (!values.attendeeIds.length) errors.attendeeIds = 'Choose who’s invited.'
    else if (!values.attendeeIds.every((id) => memberIds.includes(id))) {
      errors.attendeeIds = 'Choose people from this project.'
    }
  }

  const url = values.url.trim()
  if (url) {
    const problem = checkMeetingLink(url)
    if (problem) errors.url = problem
  }
  return errors
}

/** POST /api/projects/{projectId}/meetings body (and PATCH /api/meetings/{id}: the same fields). */
export function toMeetingPayload(values) {
  const url = values.url.trim()
  return {
    title: values.title.trim(),
    agenda: values.agenda.trim(),
    startsAt: new Date(startInstant(values)).toISOString(),
    timeZone: values.timeZone,
    durationMinutes: Number(values.durationMinutes),
    repeat: values.repeat,
    allMembers: values.allMembers,
    attendeeIds: values.allMembers ? [] : [...values.attendeeIds],
    url: url || null,
  }
}

/** The project's call link field (Settings > Projects): optional, else a link checkMeetingLink accepts. */
export function validateCallLink(text) {
  const url = text.trim()
  return url ? checkMeetingLink(url) : ''
}
