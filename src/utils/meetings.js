/*
 * Showing meetings and calls. Pure functions.
 *
 * Meeting shape (GET /api/projects/{id}/meetings, GET /api/meetings/upcoming, "meeting.saved"):
 *   id, projectId, title, agenda, startsAt (first start, ISO), timeZone (IANA), durationMinutes,
 *   repeat: none | weekdays | weekly, allMembers, attendeeIds, url (its own link, or null),
 *   joinUrl (its own, else the project's call link; null when neither), createdBy, createdAt,
 *   updatedAt, cancelledAt, cancelledBy, version, occurrences (starts in the range asked for, ISO)
 * Call shape ("call.started", GET /api/projects/{id}/calls/latest):
 *   id, projectId, startedBy, startedByName, url, startedAt
 *
 * Times are shown in the viewer's own time zone; when the meeting's zone differs, its local time
 * there is added ("9:30 AM in Asia/Manila"), since that is the time the meeting keeps.
 */
import { LOCALE } from './dates.js'
import { MEETING_TITLE_MAX } from './meetingValidation.js'

const MINUTE_MS = 60 * 1000
const DAY_MS = 24 * 60 * MINUTE_MS

const timeFormat = new Intl.DateTimeFormat(LOCALE, { hour: 'numeric', minute: '2-digit' })
const dayFormat = new Intl.DateTimeFormat(LOCALE, { weekday: 'short', month: 'short', day: 'numeric' })
const zonedTimeFormats = new Map()
const zonedWeekdayFormats = new Map()

function cached(map, zone, options) {
  if (!map.has(zone)) map.set(zone, new Intl.DateTimeFormat(LOCALE, { ...options, timeZone: zone }))
  return map.get(zone)
}

/** "9:30 AM", in the viewer's time zone. */
export function formatMeetingTime(iso) {
  return timeFormat.format(new Date(iso))
}

/** "Mon, Dec 7", in the viewer's time zone. */
export function formatMeetingDay(iso) {
  return dayFormat.format(new Date(iso))
}

/** "15 min", "1 h", "1 h 30 min" (as the API writes it). */
export function formatDuration(minutes) {
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  if (!hours) return `${rest} min`
  return `${hours} h${rest ? ` ${rest} min` : ''}`
}

/** "Every weekday", "Every Thursday", "Once": by the meeting's own calendar. */
export function repeatLabel(meeting) {
  if (meeting.repeat === 'weekdays') return 'Every weekday'
  if (meeting.repeat === 'weekly') {
    const weekday = cached(zonedWeekdayFormats, meeting.timeZone, { weekday: 'long' }).format(new Date(meeting.startsAt))
    return `Every ${weekday}`
  }
  return 'Once'
}

/**
 * The time in the meeting's own zone when it differs from the viewer's: "9:30 AM in Asia/Manila";
 * '' when it's the same zone, or the clock there shows the same time (Asia/Taipei and Asia/Manila).
 */
export function zoneNote(meeting, iso, viewerZone) {
  if (!meeting.timeZone || meeting.timeZone === viewerZone) return ''
  const there = cached(zonedTimeFormats, meeting.timeZone, { hour: 'numeric', minute: '2-digit' }).format(new Date(iso))
  return there === formatMeetingTime(iso) ? '' : `${there} in ${meeting.timeZone}`
}

/**
 * Every occurrence of these meetings as { key, meeting, startsAt, endsAt } (ISO), earliest first.
 * Cancelled meetings have none.
 */
export function flattenOccurrences(meetings) {
  const list = []
  for (const meeting of meetings) {
    if (meeting.cancelledAt) continue
    for (const startsAt of meeting.occurrences ?? []) {
      const endsAt = new Date(new Date(startsAt).getTime() + meeting.durationMinutes * MINUTE_MS).toISOString()
      list.push({ key: `${meeting.id}@${startsAt}`, meeting, startsAt, endsAt })
    }
  }
  return list.sort((a, b) => a.startsAt.localeCompare(b.startsAt) || a.meeting.title.localeCompare(b.meeting.title))
}

/** Is it going on at `now`? */
export function isLive(occurrence, now = Date.now()) {
  const at = typeof now === 'number' ? now : now.getTime()
  return new Date(occurrence.startsAt).getTime() <= at && at < new Date(occurrence.endsAt).getTime()
}

/** The occurrence going on at `now`, else the next one; null when there's none. */
export function currentOrNext(occurrences, now = Date.now()) {
  const at = typeof now === 'number' ? now : now.getTime()
  return occurrences.find((occurrence) => new Date(occurrence.endsAt).getTime() > at) ?? null
}

/** "now", "in 5 min", "in 2 h", "tomorrow", "Mon, Dec 7". */
export function startsIn(iso, now = Date.now()) {
  const at = typeof now === 'number' ? now : now.getTime()
  const minutes = Math.ceil((new Date(iso).getTime() - at) / MINUTE_MS)
  if (minutes <= 0) return 'now'
  if (minutes < 60) return `in ${minutes} min`
  if (minutes < 12 * 60) return `in ${Math.round(minutes / 60)} h`
  const day = startOfDay(at)
  const target = startOfDay(new Date(iso).getTime())
  if (target - day === DAY_MS) return 'tomorrow'
  return formatMeetingDay(iso)
}

function startOfDay(ms) {
  const date = new Date(ms)
  return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()
}

/** Today in the viewer's time zone, as a range: { from, to } (Dates), for "Today's meetings". */
export function todayRange(now = new Date()) {
  const from = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  const to = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1)
  return { from, to }
}

/** The occurrences grouped by the viewer's day: [{ day: "Mon, Dec 7", items }]. */
export function groupByDay(occurrences) {
  const groups = []
  for (const occurrence of occurrences) {
    const day = formatMeetingDay(occurrence.startsAt)
    const last = groups[groups.length - 1]
    if (last?.day === day) last.items.push(occurrence)
    else groups.push({ day, items: [occurrence] })
  }
  return groups
}

/**
 * "Alex Rivera started a call 2 min ago" (or "You started..."), for a call in the last hour; ''
 * for older ones or none. DevFlow knows who started a call and when, not who is still in it.
 */
export function callStartedLabel(call, { userId = null, now = Date.now() } = {}) {
  if (!call) return ''
  const at = typeof now === 'number' ? now : now.getTime()
  const minutes = Math.floor((at - new Date(call.startedAt).getTime()) / MINUTE_MS)
  if (minutes < 0 || minutes >= 60) return ''
  const who = call.startedBy === userId ? 'You' : call.startedByName || 'Someone'
  const when = minutes === 0 ? 'just now' : `${minutes} min ago`
  return `${who} started a call ${when}`
}

/**
 * The title suggested for a meeting about a ticket (scheduled from its Team Chat discussion):
 * "WEB-147: Billing address autocomplete returns duplicate entries", cut to fit with "…".
 */
export function ticketMeetingTitle(task) {
  const full = `${task.key}: ${task.title}`.replace(/\s+/g, ' ').trim()
  return full.length <= MEETING_TITLE_MAX ? full : `${full.slice(0, MEETING_TITLE_MAX - 1).trimEnd()}…`
}

/** "4 items · 55 min" (the minutes the items have), "1 item"; '' with no agenda. */
export function agendaSummary(meeting) {
  const items = meeting.agendaItems ?? []
  if (!items.length) return ''
  const minutes = items.reduce((sum, item) => sum + (item.durationMinutes ?? 0), 0)
  const count = `${items.length} ${items.length === 1 ? 'item' : 'items'}`
  return minutes ? `${count} · ${formatDuration(minutes)}` : count
}

/** Who is invited: "Everyone on the project" or "3 people". */
export function invitedLabel(meeting) {
  if (meeting.allMembers) return 'Everyone on the project'
  const count = meeting.attendeeIds?.length ?? 0
  return `${count} ${count === 1 ? 'person' : 'people'}`
}
