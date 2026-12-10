/*
 * Meeting history: what happened to one meeting (its entries of the project's activity feed) and the
 * meetings a project already had. The API sends both a page at a time, newest first.
 */

/** An icon for a history entry, from what it says ("updated meeting", "published the minutes of"...). */
export function historyIcon(action = '') {
  const text = action.toLowerCase()
  if (text.startsWith('scheduled')) return 'calendar'
  if (text.startsWith('cancelled')) return 'ban'
  if (text.includes('decision')) return 'flag'
  if (text.includes('action item')) return 'check-circle'
  if (text.includes('minutes')) return 'file'
  if (text.includes('file')) return 'paperclip'
  if (text.includes('linked')) return 'link'
  if (text.includes('standup') || text.includes('blocker')) return 'message'
  if (text.includes('release readiness')) return 'rocket'
  if (text.startsWith('updated')) return 'pencil'
  return 'activity'
}

/** The entries shown so far, then a later page's (each once). */
export function appendPage(shown, page, keyOf = (item) => item.id) {
  const seen = new Set(shown.map(keyOf))
  return [...shown, ...page.filter((item) => !seen.has(keyOf(item)))]
}

/** A past occurrence's key: a meeting meets at most once a day. */
export const pastKey = (item) => `${item.meetingId}|${item.date}`

/** "No minutes", "Draft minutes", "Minutes", "Minutes · rev 2" or "Minutes archived", with a badge tone. */
export function minutesLabel(minutes) {
  if (!minutes) return { label: 'No minutes', tone: 'neutral' }
  if (minutes.status === 'draft') return { label: 'Draft minutes', tone: 'amber' }
  if (minutes.status === 'archived') return { label: 'Minutes archived', tone: 'neutral' }
  return { label: minutes.revision > 1 ? `Minutes · rev ${minutes.revision}` : 'Minutes', tone: 'teal' }
}

/** "1 decision", "3 decisions"; '' for none. */
export function decisionsLabel(count) {
  if (!count) return ''
  return `${count} ${count === 1 ? 'decision' : 'decisions'}`
}

/** "1 of 2 action items open", "All 3 action items done", "1 action item done"; '' for none. */
export function actionItemsLabel(open, total) {
  if (!total) return ''
  const items = total === 1 ? 'action item' : 'action items'
  if (!open) return total === 1 ? `1 ${items} done` : `All ${total} ${items} done`
  return `${open} of ${total} ${items} open`
}
