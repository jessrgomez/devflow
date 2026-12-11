/*
 * Meetings, read-only offline (Android app, Step 1A): the rules for what the phone keeps of the
 * Meetings pages, as pure functions. No storage and no requests here: platform/offlineMeetings.js
 * keeps and reads the snapshots (localRepository.js: meeting_snapshots), composables/useMeetingCache.js
 * decides when.
 *
 * A snapshot is one API answer, as the server sent it for the person signed in, kept under a kind
 * (resource) and what it was for (scope key). Nothing is ever changed offline: scheduling, editing,
 * minutes, decisions, templates, files and workflow entries all need the server, which checks them.
 *
 *   resource          scope key                 the answer of
 *   meetings          <project ID>              GET /projects/{id}/meetings (a wide window, see MEETINGS_WINDOW_DAYS)
 *   meeting           <meeting ID>              GET /meetings/{id} (a meeting opened from a link, cancelled ones too)
 *   past              <project ID>|<before>     GET /projects/{id}/meetings/past (one page; "latest" for the first)
 *   decisions         <project ID>              GET /projects/{id}/decisions, unfiltered (filtered here offline)
 *   templates         <project ID>              GET /projects/{id}/meeting-templates
 *   work_items        <meeting ID>              GET /meetings/{id}/work-items
 *   attachments       <meeting ID>              GET /meetings/{id}/attachments (metadata only, see below)
 *   minutes_overview  <meeting ID>              GET /meetings/{id}/minutes
 *   minutes           <meeting ID>|<date>       GET /meetings/{id}/minutes/{date}
 *   minutes_revision  <minutes ID>|<revision>   GET /meeting-minutes/{id}/revisions/{n}
 *   history           <meeting ID>              GET /meetings/{id}/history (its first page)
 *   standup           <meeting ID>|<date>       GET /meetings/{id}/standup?date= ("today" without a date)
 *   bug_review        <meeting ID>              GET /meetings/{id}/bug-review
 *   sprint_review     <meeting ID>              GET /meetings/{id}/sprint-review
 *
 * A snapshot is shown for 7 days after it was kept, as long as offline access lasts
 * (platform/offlineAccess.js), and never after: isSnapshotCurrent. A time kept that can't be read, or
 * that is ahead of the phone's clock (set back since), counts as too old.
 *
 * Attachments are kept as metadata only (approved): name, size, type, who uploaded them and when. Their
 * links are dropped, so nothing on the phone can open or download a file offline.
 *
 * Meetings GETs that aren't kept, on purpose:
 *   GET /meeting-attachments/{id}, .../content, /meeting-minutes/{id}/export   files (metadata only, above)
 *   GET /meetings/{id}/minutes/{date}/template, /projects/{id}/sprints         only for writing (minutes, the form)
 *   GET /projects/{id}/calls/latest                                            a call needs the internet anyway
 *   GET /meetings/upcoming, /tasks/{id}/meetings                               the Dashboard's and a task's
 *                                                                              (outside the Meetings page, Step 1A)
 *   GET /decisions/{id}, /meeting-templates/{id}                               no screen reads one alone (the
 *                                                                              lists hold them all)
 *
 * The kinds are the repository's registry (MEETING_SNAPSHOT_RESOURCES), which refuses any other name;
 * MEETING_RESOURCES only names them for the code that uses them.
 */
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { DECISION_LIMITS } from '@/utils/decisions.js'
import { occurrencesBetween } from '@/utils/meetingOccurrences.js'
import { OFFLINE_ACCESS_MS } from '@/platform/offlineAccess.js'
import { MEETING_SNAPSHOT_RESOURCES } from './localRepository.js'

export const MEETING_RESOURCES = Object.freeze({
  MEETINGS: 'meetings',
  MEETING: 'meeting',
  PAST: 'past',
  DECISIONS: 'decisions',
  TEMPLATES: 'templates',
  WORK_ITEMS: 'work_items',
  ATTACHMENTS: 'attachments',
  MINUTES_OVERVIEW: 'minutes_overview',
  MINUTES: 'minutes',
  MINUTES_REVISION: 'minutes_revision',
  HISTORY: 'history',
  STANDUP: 'standup',
  BUG_REVIEW: 'bug_review',
  SPRINT_REVIEW: 'sprint_review',
})

for (const name of Object.values(MEETING_RESOURCES)) {
  if (!MEETING_SNAPSHOT_RESOURCES.includes(name)) throw new Error(`"${name}" isn't a registered meeting snapshot kind.`)
}

/** The days of meetings kept per project: the API's longest range, so the list stays right offline for weeks. */
export const MEETINGS_WINDOW_DAYS = 62
/** How often, at most, a project's Meetings are brought up to date ahead of time (prefetch, Step 7). */
export const PREFETCH_INTERVAL_MS = 15 * 60_000
/** Per project, the upcoming meetings (soonest first) whose own sections are kept ahead of time. */
export const PREFETCH_MEETINGS_PER_PROJECT = 10
/** The first page of Past meetings (the API's newest 30 days), as a scope key. */
export const LATEST_PAGE = 'latest'

/** Whether `resource` is one of the kinds kept (the repository's registry). */
export function isMeetingResource(resource) {
  return MEETING_SNAPSHOT_RESOURCES.includes(resource)
}

/** "a|b": a scope key of several parts; each part must be text without "|". */
function joinKey(...parts) {
  for (const part of parts) {
    if (typeof part !== 'string' || !part.trim() || part.includes('|')) {
      throw new TypeError(`A meeting snapshot key part must be text without "|": ${JSON.stringify(part)}`)
    }
  }
  return parts.join('|')
}

/** Scope keys, one per resource kind (see the table above). */
export const snapshotKeys = Object.freeze({
  project: (projectId) => joinKey(projectId),
  meeting: (meetingId) => joinKey(meetingId),
  past: (projectId, before = null) => joinKey(projectId, before ? String(before) : LATEST_PAGE),
  minutes: (meetingId, date) => joinKey(meetingId, date),
  revision: (minutesId, revision) => joinKey(minutesId, String(revision)),
  standup: (meetingId, date = null) => joinKey(meetingId, date || 'today'),
})

// ---------- Attachments: metadata only ----------

const ATTACHMENT_FIELDS = [
  'id',
  'meetingId',
  'name',
  'extension',
  'contentType',
  'size',
  'uploadedById',
  'createdAt',
  'category',
  'occurrenceDate',
]

/** An attachment as the phone keeps it: what it is and who added it; no link, no preview, nothing to delete. */
export function attachmentMetadata(attachment) {
  const kept = {}
  for (const field of ATTACHMENT_FIELDS) {
    if (attachment?.[field] !== undefined) kept[field] = attachment[field]
  }
  return { ...kept, url: null, downloadUrl: null, preview: null, canDelete: false }
}

const metadataList = (files) => (Array.isArray(files) ? files.map(attachmentMetadata) : files)

/**
 * The answer as the phone keeps it: the attachments it lists without their links (a meeting's files,
 * the minutes overview's documents per date, one date's minutes documents). Other answers stay as they are.
 */
export function forKeeping(resource, payload) {
  if (!payload || typeof payload !== 'object') return payload
  if (resource === MEETING_RESOURCES.ATTACHMENTS) {
    return { ...payload, attachments: metadataList(payload.attachments), canUpload: false }
  }
  if (resource === MEETING_RESOURCES.MINUTES_OVERVIEW) {
    const dates = Array.isArray(payload.dates)
      ? payload.dates.map((entry) => ({ ...entry, files: metadataList(entry.files) }))
      : payload.dates
    return { ...payload, dates }
  }
  if (resource === MEETING_RESOURCES.MINUTES) {
    return { ...payload, files: metadataList(payload.files) }
  }
  return payload
}

// ---------- Decision Log, filtered on the phone ----------

const STATUSES = ['active', 'superseded', 'reversed', 'withdrawn']
const SOURCES = ['manual', 'minutes']
const DATE = /^(\d{4})-(\d{2})-(\d{2})$/
/** The longest search, after trimming (DecisionService.QUERY_MAX, the same for the online form). */
export const DECISION_QUERY_MAX = DECISION_LIMITS.query

/**
 * A filter the server would refuse with 400 validation_failed, refused the same way on the phone: the
 * same field messages (errors), so the Decision Log shows them as it does online.
 */
export class DecisionFilterError extends Error {
  constructor(errors) {
    super(Object.values(errors)[0])
    this.name = 'DecisionFilterError'
    this.status = 400
    this.code = 'validation_failed'
    this.errors = errors
  }
}

/** A real calendar day as YYYY-MM-DD (as Java's LocalDate.parse accepts it), else null. */
function calendarDay(text) {
  const match = DATE.exec(text)
  if (!match) return null
  const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])]
  const date = new Date(Date.UTC(year, month - 1, day))
  return date.getUTCFullYear() === year && date.getUTCMonth() === month - 1 && date.getUTCDate() === day ? text : null
}

/** Lower case without accents: the server's search ignores both (MySQL's accent- and case-insensitive collation). */
function folded(text) {
  return String(text ?? '')
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '')
    .toLowerCase()
}

/**
 * The Decision Log as GET /projects/{id}/decisions would answer these filters, from the whole log kept
 * (the unfiltered answer): q in what was decided or why; status, one or several (an array, or
 * comma-separated); source; meetingId; from and to (YYYY-MM-DD, decided on or between). Newest decided
 * first, as kept. A filter the server would refuse throws DecisionFilterError with the server's messages:
 * a search over DECISION_QUERY_MAX characters (after trimming), an unknown status or source, a date that
 * isn't a real YYYY-MM-DD day, or an end before the start. Offline nothing can be changed, so canManage
 * and each decision's canEdit are false.
 *
 * Only what the latest kept answer holds is searched: the server sends at most its newest LIST_MAX (500)
 * decisions (`truncated`), as of the last sync. Older decisions, and anything recorded or changed since,
 * aren't on the phone and never match.
 */
export function filterDecisions(kept, { q = '', status = '', source = '', meetingId = '', from = '', to = '' } = {}) {
  const items = Array.isArray(kept?.items) ? kept.items : []
  const query = String(q ?? '').trim()
  const statuses = (Array.isArray(status) ? status : String(status ?? '').split(','))
    .map((value) => String(value).trim())
    .filter(Boolean)
  const sourceText = String(source ?? '').trim()
  const meeting = String(meetingId ?? '').trim()
  const fromText = String(from ?? '').trim()
  const toText = String(to ?? '').trim()

  const errors = {}
  if (query.length > DECISION_QUERY_MAX) errors.q = `Search for at most ${DECISION_QUERY_MAX} characters.`
  if (statuses.some((value) => !STATUSES.includes(value))) errors.status = 'Choose active, superseded, reversed or withdrawn.'
  if (sourceText && !SOURCES.includes(sourceText)) errors.source = 'Choose manual or minutes.'
  const fromDay = fromText ? calendarDay(fromText) : null
  const toDay = toText ? calendarDay(toText) : null
  if (fromText && !fromDay) errors.from = 'Use a date like 2026-12-09.'
  if (toText && !toDay) errors.to = 'Use a date like 2026-12-09.'
  if (fromDay && toDay && toDay < fromDay) errors.to = 'The end date can’t be before the start date.'
  if (Object.keys(errors).length) throw new DecisionFilterError(errors)

  const text = folded(query)
  const matches = items.filter(
    (decision) =>
      (!text || folded(decision.title).includes(text) || folded(decision.rationale).includes(text)) &&
      (!statuses.length || statuses.includes(decision.status)) &&
      (!sourceText || decision.source === sourceText) &&
      (!meeting || decision.meetingId === meeting) &&
      (!fromDay || String(decision.decidedOn) >= fromDay) &&
      (!toDay || String(decision.decidedOn) <= toDay),
  )
  return {
    projectId: kept?.projectId ?? null,
    items: matches.map((decision) => ({ ...decision, canEdit: false })),
    total: matches.length,
    // The kept log was cut at the server's limit: some older decisions may match but aren't on the phone.
    truncated: Boolean(kept?.truncated),
    canManage: false,
  }
}

// ---------- A copy from the phone offers no changes ----------

/** Read flags stay as the server said (they decide what's shown, e.g. a standup's canSeeAll). */
const READ_FLAG = /^can(See|View)[A-Z]/
const CHANGE_FLAG = /^can[A-Z]/

/**
 * A kept answer as the pages show it from the phone: every change flag (a boolean `can…`, at any depth:
 * canManage, canEdit, canUpload, canDelete, canSubmit, a minutes' permissions, an item's canUpdate...)
 * is false, since nothing changes offline; read flags (canSee…, canView…) and everything else as kept.
 * The copy kept is left as it is.
 */
export function readOnlyCopy(value) {
  if (Array.isArray(value)) return value.map(readOnlyCopy)
  if (value === null || typeof value !== 'object') return value
  const copy = {}
  for (const [key, inner] of Object.entries(value)) {
    copy[key] = typeof inner === 'boolean' && CHANGE_FLAG.test(key) && !READ_FLAG.test(key) ? false : readOnlyCopy(inner)
  }
  return copy
}

// ---------- How long a kept answer may be shown ----------

/** A kept answer is shown for as long as offline access lasts (7 days), counted from when it was kept. */
export const SNAPSHOT_MAX_AGE_MS = OFFLINE_ACCESS_MS
/** How far ahead of the phone's clock a time kept may be before the clock counts as set back. */
const CLOCK_SLACK_MS = 5 * 60_000
const KEPT_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/

/**
 * Whether an answer kept at `cachedAt` (ISO, UTC) may still be shown at `now`: kept less than 7 days
 * ago. A missing or unreadable time, or one ahead of the clock (set back since), never may.
 */
export function isSnapshotCurrent(cachedAt, now = Date.now()) {
  if (typeof cachedAt !== 'string' || !KEPT_TIME.test(cachedAt)) return false
  const kept = Date.parse(cachedAt)
  const time = now instanceof Date ? now.getTime() : now
  if (!Number.isFinite(kept) || !Number.isFinite(time)) return false
  return kept <= time + CLOCK_SLACK_MS && time - kept < SNAPSHOT_MAX_AGE_MS
}

/** Whether a kept answer is the meeting `meetingId` (GET /meetings/{id}), as far as the page needs it. */
export function isMeetingRecord(meeting, meetingId) {
  return (
    meeting !== null &&
    typeof meeting === 'object' &&
    !Array.isArray(meeting) &&
    meeting.id === meetingId &&
    typeof meeting.projectId === 'string' &&
    typeof meeting.startsAt === 'string'
  )
}

// ---------- Meetings and their occurrences, from what was kept ----------

/** The days a meeting opened on its own shows (GET /meetings/{id}: MeetingService.NEXT_RANGE). */
export const MEETING_NEXT_DAYS = 14
const DAY_MS = 86_400_000

const isoOf = (value) => new Date(value).toISOString()

/** The meeting's starts in [from, to), as the server works them out (MeetingOccurrences.between); none if cancelled. */
function startsBetween(meeting, from, to) {
  if (meeting.cancelledAt) return []
  return occurrencesBetween(meeting.startsAt, meeting.timeZone, meeting.repeat, meeting.durationMinutes, from, to)
}

/** By first occurrence, then title: the order of GET /projects/{id}/meetings. */
const byFirstOccurrence = (a, b) => a.occurrences[0].localeCompare(b.occurrences[0]) || a.title.localeCompare(b.title)

/**
 * The kept meetings with their occurrences in [from, to), worked out on the phone (the days have moved
 * on since they were kept): as GET /projects/{id}/meetings would list them for that range. Cancelled
 * meetings and meetings with no occurrence in it are left out.
 */
export function meetingsBetween(meetings, from, to) {
  if (!Array.isArray(meetings)) return []
  return meetings
    .filter((meeting) => typeof meeting?.id === 'string' && isMeetingRecord(meeting, meeting.id))
    .map((meeting) => ({ ...meeting, occurrences: startsBetween(meeting, from, to) }))
    .filter((meeting) => meeting.occurrences.length)
    .sort(byFirstOccurrence)
}

/**
 * A wider answer of the server cut to [from, to): each meeting's occurrences in it, as the server sent
 * them (online, nothing is worked out on the phone); meetings left with none are left out.
 */
export function meetingsWithin(meetings, from, to) {
  if (!Array.isArray(meetings)) return []
  const start = isoOf(from)
  const end = isoOf(to)
  return meetings
    .map((meeting) => ({
      ...meeting,
      occurrences: (meeting.occurrences ?? []).filter((startsAt) => isoOf(startsAt) < end && isoOf(startsAt) >= start),
    }))
    .filter((meeting) => meeting.occurrences.length)
    .sort(byFirstOccurrence)
}

/**
 * A kept meeting as GET /meetings/{id} would answer it now: its occurrences in the next 14 days from
 * `now` (none when cancelled).
 */
export function meetingAsOf(meeting, now = new Date()) {
  const from = new Date(now)
  return { ...meeting, occurrences: startsBetween(meeting, from, new Date(from.getTime() + MEETING_NEXT_DAYS * DAY_MS)) }
}

// ---------- Kept ahead of time, and kept only while allowed (Step 7) ----------

/**
 * The kinds kept ahead of time (platform/meetingPrefetch.js). Not minutes_revision: a revision is kept
 * only when opened online. Each is one of the registry's (checked below).
 */
export const PREFETCH_RESOURCES = Object.freeze([
  MEETING_RESOURCES.MEETINGS,
  MEETING_RESOURCES.PAST,
  MEETING_RESOURCES.DECISIONS,
  MEETING_RESOURCES.TEMPLATES,
  MEETING_RESOURCES.MEETING,
  MEETING_RESOURCES.WORK_ITEMS,
  MEETING_RESOURCES.ATTACHMENTS,
  MEETING_RESOURCES.MINUTES_OVERVIEW,
  MEETING_RESOURCES.MINUTES,
  MEETING_RESOURCES.HISTORY,
  MEETING_RESOURCES.STANDUP,
  MEETING_RESOURCES.BUG_REVIEW,
  MEETING_RESOURCES.SPRINT_REVIEW,
])
for (const name of PREFETCH_RESOURCES) {
  if (!MEETING_SNAPSHOT_RESOURCES.includes(name)) throw new Error(`"${name}" isn't a registered meeting snapshot kind.`)
}

const isId = (value) => typeof value === 'string' && value.trim() !== ''
const isPlainObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/**
 * The IDs of the projects whose Meetings the person sees (`permission`, meetings.view by default), from
 * what the server just sent: the projects it lists and the permissions it gives in each. Null when that
 * answer isn't one that can be trusted (not a list of projects with IDs, or permissions that aren't
 * lists): then nothing is removed or kept on its say-so. An empty list is a real answer: no project.
 */
export function meetingProjectIdsOf(projects, permissionsByProject, permission = PROJECT_PERMISSIONS.VIEW_MEETINGS) {
  if (!Array.isArray(projects) || !isPlainObject(permissionsByProject)) return null
  if (!projects.every((project) => isPlainObject(project) && isId(project.id))) return null
  const ids = []
  for (const project of projects) {
    const granted = permissionsByProject[project.id]
    if (granted === undefined) continue // no permissions in it: nothing of its Meetings
    if (!Array.isArray(granted)) return null
    if (granted.includes(permission) && !ids.includes(project.id)) ids.push(project.id)
  }
  return ids
}

/**
 * What to keep ahead of time for the state the server just confirmed (offlineSnapshots.offlineStateOf):
 * { userId, projects: [{ id, manages }] } for the projects whose Meetings the person sees (`manages`:
 * meetings.manage there, for its templates), or null when there's no such state or it can't be trusted.
 */
export function prefetchPlanOf(state) {
  const userId = state?.session?.user?.id
  if (!isId(userId)) return null
  const ids = meetingProjectIdsOf(state.projects, state.permissionsByProject)
  if (!ids) return null
  return {
    userId,
    projects: ids.map((id) => ({ id, manages: state.permissionsByProject[id].includes(PROJECT_PERMISSIONS.MANAGE_MEETINGS) })),
  }
}

/** The newest date (YYYY-MM-DD) the server listed with minutes in a minutes overview, or null. */
export function newestMinutesDate(overview) {
  if (!Array.isArray(overview?.dates)) return null
  const dates = overview.dates
    .filter((entry) => isPlainObject(entry) && entry.minutes && typeof entry.date === 'string' && DATE.test(entry.date))
    .map((entry) => entry.date)
    .sort()
  return dates.length ? dates[dates.length - 1] : null
}
