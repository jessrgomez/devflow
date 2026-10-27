/*
 * Date helpers built on the browser's Intl API (no date library needed).
 *
 * Due dates arrive as "YYYY-MM-DD" strings. `new Date('2026-10-28')` would
 * parse that as midnight UTC, which shows the previous day for anyone west
 * of UTC, so we always parse them as local dates with parseLocalDate().
 */

// One locale for now so dates match the English UI copy. Revisit with i18n.
export const LOCALE = 'en-US'
const DAY_MS = 24 * 60 * 60 * 1000

const shortDateFormat = new Intl.DateTimeFormat(LOCALE, { month: 'short', day: 'numeric' })
const longDateFormat = new Intl.DateTimeFormat(LOCALE, {
  weekday: 'long',
  month: 'long',
  day: 'numeric',
})
const relativeFormat = new Intl.RelativeTimeFormat(LOCALE, { numeric: 'auto' })
const timeFormat = new Intl.DateTimeFormat(LOCALE, { hour: 'numeric', minute: '2-digit' })
const dateTimeFormat = new Intl.DateTimeFormat(LOCALE, { dateStyle: 'medium', timeStyle: 'short' })

export function parseLocalDate(dateString) {
  const [year, month, day] = dateString.split('-').map(Number)
  return new Date(year, month - 1, day)
}

function startOfDay(date) {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate())
}

/** Whole calendar days from today until the given "YYYY-MM-DD" date (negative = past). */
export function daysUntil(dateString, now = new Date()) {
  // Math.round absorbs the 23h/25h days around daylight-saving changes.
  return Math.round((parseLocalDate(dateString) - startOfDay(now)) / DAY_MS)
}

export function formatShortDate(dateString) {
  return shortDateFormat.format(parseLocalDate(dateString))
}

export function formatLongDate(date = new Date()) {
  return longDateFormat.format(date)
}

export function formatDateRange(startDateString, endDateString) {
  return `${formatShortDate(startDateString)} – ${formatShortDate(endDateString)}`
}

/**
 * Describes a due date for task lists.
 * Returns { label, urgency } where urgency is: overdue | today | soon | later | none.
 */
export function describeDueDate(dateString, now = new Date()) {
  if (!dateString) return { label: 'No due date', urgency: 'none' }

  const days = daysUntil(dateString, now)
  if (days < 0) {
    const count = Math.abs(days)
    return { label: `${count} ${count === 1 ? 'day' : 'days'} overdue`, urgency: 'overdue' }
  }
  if (days === 0) return { label: 'Due today', urgency: 'today' }
  if (days === 1) return { label: 'Due tomorrow', urgency: 'soon' }
  if (days <= 7) return { label: `Due ${formatShortDate(dateString)}`, urgency: 'soon' }
  return { label: `Due ${formatShortDate(dateString)}`, urgency: 'later' }
}

/** "2:45 PM" for a timestamp. */
export function formatTime(isoString) {
  return timeFormat.format(new Date(isoString))
}

/** "Oct 27, 2026, 2:45 PM": the exact time, e.g. next to a relative time. */
export function formatDateTime(isoString) {
  return dateTimeFormat.format(new Date(isoString))
}

/** The local calendar day of a timestamp as "YYYY-MM-DD", for grouping by day. */
export function localDayKey(isoString) {
  const date = new Date(isoString)
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

/** "Today", "Yesterday" or "Monday, October 26" for a "YYYY-MM-DD" day. */
export function formatDayLabel(dateString, now = new Date()) {
  const days = daysUntil(dateString, now)
  if (days === 0) return 'Today'
  if (days === -1) return 'Yesterday'
  return longDateFormat.format(parseLocalDate(dateString))
}

/** "just now", "12 minutes ago", "yesterday", "3 days ago", or a short date. */
export function formatRelativeTime(isoString, now = new Date()) {
  const seconds = Math.round((new Date(isoString) - now) / 1000)
  const absSeconds = Math.abs(seconds)

  if (absSeconds < 60) return 'just now'
  if (absSeconds < 3600) return relativeFormat.format(Math.round(seconds / 60), 'minute')
  if (absSeconds < 86400) return relativeFormat.format(Math.round(seconds / 3600), 'hour')
  if (absSeconds < 7 * 86400) return relativeFormat.format(Math.round(seconds / 86400), 'day')
  return shortDateFormat.format(new Date(isoString))
}
