/*
 * When a meeting happens: the repeat expansion, the mirror of backend MeetingOccurrences (same
 * results, tested against the same table: backend/src/test/resources/meeting-occurrences.json).
 * Pure: built on the browser's Intl time zone data, no date library.
 *
 * A meeting repeats in its own time zone, at the same local time: a 9:30 standup in Europe/Berlin is
 * at 9:30 there in winter and in summer (its UTC time moves by an hour). On a day when that local
 * time doesn't exist (the clocks jump forward over it) it moves forward by the jump, and when it
 * exists twice (the clocks go back) it is the first of the two, as java.time resolves them.
 *
 * Times go in as ISO strings, Dates or milliseconds, and come out as ISO strings.
 */

export const REPEATS = ['none', 'weekdays', 'weekly']
/** No list is longer than this (as on the server). */
export const MAX_OCCURRENCES = 500

const DAY_MS = 24 * 60 * 60 * 1000
const MINUTE_MS = 60 * 1000

const formatters = new Map()

function formatterFor(zone) {
  let formatter = formatters.get(zone)
  if (!formatter) {
    formatter = new Intl.DateTimeFormat('en-US', {
      timeZone: zone,
      hourCycle: 'h23',
      year: 'numeric',
      month: 'numeric',
      day: 'numeric',
      hour: 'numeric',
      minute: 'numeric',
      second: 'numeric',
    })
    formatters.set(zone, formatter)
  }
  return formatter
}

const toMs = (value) => (typeof value === 'number' ? value : new Date(value).getTime())

/** The wall clock in `zone` at this instant: { year, month (1-12), day, hour, minute, second, ms }. */
export function wallClock(value, zone) {
  const ms = toMs(value)
  const parts = {}
  for (const part of formatterFor(zone).formatToParts(new Date(ms))) {
    if (part.type !== 'literal') parts[part.type] = Number(part.value)
  }
  return {
    year: parts.year,
    month: parts.month,
    day: parts.day,
    hour: parts.hour === 24 ? 0 : parts.hour,
    minute: parts.minute,
    second: parts.second,
    ms: ((ms % 1000) + 1000) % 1000,
  }
}

/** The zone's offset from UTC at this instant, in milliseconds (+08:00 is 28800000). */
function offsetAt(ms, zone) {
  const wall = wallClock(ms, zone)
  const asUtc = Date.UTC(wall.year, wall.month - 1, wall.day, wall.hour, wall.minute, wall.second, wall.ms)
  return asUtc - ms
}

/**
 * The instant of a wall-clock time in `zone` (ms), resolved like java.time's ZonedDateTime.of:
 * a time that happens twice is the first of the two, a time the clocks skip moves forward by the jump.
 */
export function zonedTime({ year, month, day, hour = 0, minute = 0, second = 0, ms = 0 }, zone) {
  const wall = Date.UTC(year, month - 1, day, hour, minute, second, ms)
  const before = offsetAt(wall - DAY_MS / 2, zone)
  const after = offsetAt(wall + DAY_MS / 2, zone)
  const valid = [...new Set([before, after])]
    .map((offset) => wall - offset)
    .filter((instant) => offsetAt(instant, zone) === wall - instant)
  if (valid.length) return Math.min(...valid)
  return wall - before // skipped: the offset before the jump puts it later by the jump
}

/** A calendar day as a number (days since 1970-01-01), for stepping through dates. */
const dayNumber = ({ year, month, day }) => Math.round(Date.UTC(year, month - 1, day) / DAY_MS)
const fromDayNumber = (number) => {
  const date = new Date(number * DAY_MS)
  return { year: date.getUTCFullYear(), month: date.getUTCMonth() + 1, day: date.getUTCDate() }
}

/** Monday to Friday. */
export function isWeekdayNumber(number) {
  const weekday = new Date(number * DAY_MS).getUTCDay()
  return weekday !== 0 && weekday !== 6
}

/** True if this instant falls on Monday to Friday in `zone`. */
export function isWeekdayIn(value, zone) {
  return isWeekdayNumber(dayNumber(wallClock(value, zone)))
}

/**
 * The starts of the occurrences that overlap [from, to): starting before `to` and ending after
 * `from`, oldest first, as ISO strings. A weekday meeting's first start is on a weekday; the first
 * start itself is always the first occurrence. durationMinutes 0: the occurrences starting after
 * `from` (reminders).
 */
export function occurrencesBetween(firstStart, zone, repeat, durationMinutes, from, to) {
  const first = toMs(firstStart)
  const start = toMs(from)
  const end = toMs(to)
  const length = durationMinutes * MINUTE_MS
  const starts = []
  if (!(end > start) || !(first < end)) return starts
  if (repeat === 'none') {
    if (first + length > start) starts.push(new Date(first).toISOString())
    return starts
  }
  const firstWall = wallClock(first, zone)
  const time = { hour: firstWall.hour, minute: firstWall.minute, second: firstWall.second, ms: firstWall.ms }
  const firstDay = dayNumber(firstWall)
  const fromDay = dayNumber(wallClock(start - length - DAY_MS, zone))
  let day = Math.max(fromDay, firstDay)
  if (repeat === 'weekly') day = firstDay + Math.floor((day - firstDay) / 7) * 7
  while (starts.length < MAX_OCCURRENCES) {
    if (repeat === 'weekly' || isWeekdayNumber(day)) {
      const instant = zonedTime({ ...fromDayNumber(day), ...time }, zone)
      if (instant >= end) break
      if (instant + length > start && instant >= first) starts.push(new Date(instant).toISOString())
    }
    day += repeat === 'weekly' ? 7 : 1
  }
  return starts
}

/** The first start at or after `from`, or null (a one-off meeting in the past has none). */
export function nextOccurrence(firstStart, zone, repeat, from) {
  const first = toMs(firstStart)
  const at = toMs(from)
  const to = repeat === 'none' ? first + 1 : at + 8 * DAY_MS
  return occurrencesBetween(first, zone, repeat, 0, at - 1, to)[0] ?? null
}
