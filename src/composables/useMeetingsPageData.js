/*
 * The Meetings page's own data, read through the phone's copy in the Android app (Step 1A):
 * the upcoming list and a meeting opened by its ID (?meeting=). See useMeetingCache for when the
 * server is asked and when the phone's copy is read (offline: never the server).
 *
 * - The upcoming list: in a browser, the page's range ([from, to): the next 14 days), as before. In the
 *   app, a wider window (MEETINGS_WINDOW_DAYS) is asked for and kept, so the list stays right offline as
 *   the days go by (offline access lasts 7 days); the page shows [from, to) of it. Online the server's
 *   occurrences are only cut to the range; from the phone's copy they are worked out again for today.
 * - A meeting by ID: GET /meetings/{id}, kept; offline, the copy kept, with its next occurrences worked
 *   out now. A meeting never opened on its own while online is only in the list kept: that copy is
 *   answered as a summary (summaryOnly), never as the meeting's own details, and the page says so.
 * - Past meetings (Step 5): each page as the server sent it, kept by its `before` (the first as
 *   "latest"); offline, the pages kept, and an earlier page never kept is said to be missing.
 * - The Decision Log (Step 5): the unfiltered log is kept; a filtered one is asked of the server online
 *   (and not kept: it isn't the whole log), and filtered on the phone from the copy kept offline or when
 *   the server can't be reached (filterDecisions: the server's rules, nothing editable).
 * - Meeting templates (Step 5): the project's list, kept; offline, the list kept, read-only.
 * - An opened meeting's sections (Step 6): its minutes (the dates, each date's minutes, a revision),
 *   related work items (their metadata as listed), attachments (metadata only: no file can be opened or
 *   downloaded), the first page of its history, and its Standup (each day), Bug Review or Sprint
 *   Review. Each is kept under the meeting's project; offline, the copy kept, read-only. Earlier history
 *   pages aren't kept.
 *
 * Whatever comes from the phone is a read-only copy (useMeetingCache: every change flag false), and
 * useSavedAsyncData tells a section whether what it shows is that copy, and when it was kept.
 *
 * syncNoteOf and offlineProblemOf word the note above a section shown from the phone's copy and the
 * empty state when there's none to show.
 */
import { computed } from 'vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useMeetingCache, MeetingCacheError, MEETING_CACHE_ERRORS, OFFLINE_NO_DATA_MESSAGE } from '@/composables/useMeetingCache.js'
import {
  filterDecisions,
  MEETING_RESOURCES,
  MEETINGS_WINDOW_DAYS,
  isMeetingRecord,
  meetingAsOf,
  meetingsBetween,
  meetingsWithin,
  snapshotKeys,
} from '@/offline/meetingSnapshots.js'
import { fetchDecisions } from '@/services/decisionService.js'
import {
  fetchMeeting,
  fetchMeetingAttachments,
  fetchMeetingHistory,
  fetchMeetingWorkItems,
  fetchPastMeetings,
  fetchProjectMeetings,
} from '@/services/meetingService.js'
import { fetchMinutes, fetchMinutesOverview, fetchMinutesRevision } from '@/services/meetingMinutesService.js'
import { fetchMeetingTemplates } from '@/services/meetingTemplateService.js'
import { fetchBugReview, fetchSprintReview, fetchStandup } from '@/services/meetingWorkflowService.js'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'
import { hasFilters } from '@/utils/decisions.js'

const DAY_MS = 86_400_000

/** "Dec 10, 2026, 4:00 PM (2 hours ago)": when a copy was saved on the phone, or '' when unknown. */
export function savedWhen(cachedAt) {
  return cachedAt ? `${formatDateTime(cachedAt)} (${formatRelativeTime(cachedAt)})` : ''
}

/**
 * The note above a section shown from the phone's copy (Android app): why (offline, or the server out
 * of reach) and when it was saved on the phone; '' when it's the server's answer. Read-only copies
 * never say "synced" (they're never sent anywhere: Step 9 UX, approved 2026-12-11). `offlineText`:
 * what it says offline (what is shown, what needs a connection).
 */
export function syncNoteOf(loaded, offlineText) {
  if (!loaded?.fromCache) return ''
  const when = savedWhen(loaded.cachedAt)
  const saved = when ? ` Saved on this phone: ${when}.` : ' Saved on this phone.'
  return loaded.error ? `DevFlow can’t reach the server right now.${saved}` : `${offlineText}${saved}`
}

/**
 * useAsyncData over a loader answering { data, cachedAt, fromCache, error } (the loaders below): `data`
 * is the answer, as with useAsyncData (a section may still set it, e.g. with what a save returned), and
 * `saved` is { fromCache, cachedAt, error } while what's shown is what that loader answered (null for
 * anything set otherwise). An older answer never replaces a newer one (useAsyncData).
 */
export function useSavedAsyncData(source, load) {
  const savedOf = new WeakMap()
  const result = useAsyncData(source, async (key) => {
    const loaded = await load(key)
    if (loaded.data !== null && typeof loaded.data === 'object') {
      savedOf.set(loaded.data, { fromCache: loaded.fromCache, cachedAt: loaded.cachedAt, error: loaded.error })
    }
    return loaded.data
  })
  const saved = computed(() => {
    const shown = result.data.value
    return shown !== null && typeof shown === 'object' ? savedOf.get(shown) ?? null : null
  })
  return { ...result, saved }
}

/**
 * The empty state for a section with nothing on the phone to show, as { icon, title, description }, or
 * null when `error` is another failure (shown as an error). `noDataText`: how to keep it (open it online).
 */
export function offlineProblemOf(error, noDataText) {
  switch (error?.code) {
    case MEETING_CACHE_ERRORS.OFFLINE_NO_DATA:
      return { icon: 'wifi-off', title: 'No offline data yet', description: noDataText }
    case MEETING_CACHE_ERRORS.OFFLINE_EXPIRED:
      return { icon: 'wifi-off', title: 'Offline data is too old', description: error.message }
    case MEETING_CACHE_ERRORS.OFFLINE_NOT_ALLOWED:
      return {
        icon: 'lock',
        title: 'Access removed',
        description: 'You no longer have access to this project’s Meetings, so what this phone saved isn’t shown.',
      }
    default:
      return null
  }
}

export function useMeetingsPageData() {
  const cache = useMeetingCache()

  /**
   * The project's meetings with occurrences in [from, to), as { meetings, kept, cachedAt, fromCache,
   * error }: `meetings` as the page lists them; `kept` the whole answer (the app's wider window);
   * cachedAt, fromCache and error as useMeetingCache says (the phone's copy, and why).
   */
  async function loadUpcoming(projectId, { from, to }) {
    const asked = cache.enabled ? { from, to: new Date(new Date(from).getTime() + MEETINGS_WINDOW_DAYS * DAY_MS) } : { from, to }
    const result = await cache.read({
      resource: MEETING_RESOURCES.MEETINGS,
      scopeKey: snapshotKeys.project(projectId),
      projectId,
      fetch: () => fetchProjectMeetings(projectId, asked),
    })
    const kept = Array.isArray(result.data) ? result.data : []
    let meetings = kept
    if (cache.enabled) meetings = result.fromCache ? meetingsBetween(kept, from, to) : meetingsWithin(kept, from, to)
    return { meetings, kept, cachedAt: result.cachedAt, fromCache: result.fromCache, error: result.error }
  }

  /**
   * One meeting by its ID (cancelled ones too), as GET /meetings/{id} answers it, as { meeting,
   * fromCache, cachedAt, summaryOnly }. From the phone's copy, its occurrences are those of the next 14
   * days from `now`.
   *
   * `kept` and `keptAt`: the list kept (loadUpcoming) and when. A meeting whose own details were never
   * kept is answered from it with summaryOnly: true (what the list said, not the meeting's own answer).
   * Neither: OFFLINE_NO_DATA.
   */
  async function loadMeeting(meetingId, { kept = [], keptAt = null, now = new Date() } = {}) {
    const fromList = (error) => {
      const inList = Array.isArray(kept) ? kept.find((meeting) => isMeetingRecord(meeting, meetingId)) : null
      if (!inList) throw error
      return { meeting: meetingAsOf(inList, now), fromCache: true, cachedAt: keptAt, summaryOnly: true }
    }
    let result
    try {
      result = await cache.read({
        resource: MEETING_RESOURCES.MEETING,
        scopeKey: snapshotKeys.meeting(meetingId),
        projectId: (meeting) => meeting?.projectId ?? null,
        fetch: () => fetchMeeting(meetingId),
      })
    } catch (error) {
      if (error?.code === MEETING_CACHE_ERRORS.OFFLINE_NO_DATA) return fromList(error)
      throw error
    }
    if (!result.fromCache) return { meeting: result.data, fromCache: false, cachedAt: null, summaryOnly: false }
    // A copy that isn't this meeting (it can't be shown as one) counts as none.
    if (!isMeetingRecord(result.data, meetingId)) {
      return fromList(new MeetingCacheError(MEETING_CACHE_ERRORS.OFFLINE_NO_DATA, OFFLINE_NO_DATA_MESSAGE))
    }
    return { meeting: meetingAsOf(result.data, now), fromCache: true, cachedAt: result.cachedAt, summaryOnly: false }
  }

  /**
   * One page of the project's past meetings (GET /projects/{id}/meetings/past; `before`: the previous
   * page's nextBefore, none for the newest), as { page, cachedAt, fromCache, error }.
   */
  async function loadPast(projectId, { before = null } = {}) {
    const result = await cache.read({
      resource: MEETING_RESOURCES.PAST,
      scopeKey: snapshotKeys.past(projectId, before),
      projectId,
      fetch: () => fetchPastMeetings(projectId, { before }),
    })
    return { page: result.data, cachedAt: result.cachedAt, fromCache: result.fromCache, error: result.error }
  }

  /**
   * The project's Decision Log with `filters` (DecisionLog's), as { list, cachedAt, fromCache, error }.
   * From the phone's copy it's filtered here, and nothing in it can be changed (canManage, canEdit).
   * A filter the server would refuse throws DecisionFilterError there too.
   */
  async function loadDecisions(projectId, filters = {}) {
    const filtered = hasFilters(filters)
    const result = await cache.read({
      resource: MEETING_RESOURCES.DECISIONS,
      scopeKey: snapshotKeys.project(projectId),
      projectId,
      fetch: () => fetchDecisions(projectId, { ...filters }),
      keep: !filtered,
    })
    const list = result.fromCache ? filterDecisions(result.data, filters) : result.data
    return { list, cachedAt: result.cachedAt, fromCache: result.fromCache, error: result.error }
  }

  /** The project's meeting templates (GET /projects/{id}/meeting-templates), as { templates, cachedAt, fromCache, error }. */
  async function loadTemplates(projectId) {
    const result = await cache.read({
      resource: MEETING_RESOURCES.TEMPLATES,
      scopeKey: snapshotKeys.project(projectId),
      projectId,
      fetch: () => fetchMeetingTemplates(projectId),
    })
    return { templates: result.data, cachedAt: result.cachedAt, fromCache: result.fromCache, error: result.error }
  }

  // ---------- An opened meeting's sections (Step 6) ----------

  /** One section's answer about `meeting`, kept under its project: { data, cachedAt, fromCache, error }. */
  function readSection(meeting, resource, scopeKey, fetch) {
    return cache.read({ resource, scopeKey, projectId: meeting.projectId ?? null, fetch })
  }

  const loadWorkItems = (meeting) =>
    readSection(meeting, MEETING_RESOURCES.WORK_ITEMS, snapshotKeys.meeting(meeting.id), () => fetchMeetingWorkItems(meeting.id))

  /** Metadata only: the copy kept has no link to any file (forKeeping). */
  const loadAttachments = (meeting) =>
    readSection(meeting, MEETING_RESOURCES.ATTACHMENTS, snapshotKeys.meeting(meeting.id), () => fetchMeetingAttachments(meeting.id))

  const loadMinutesOverview = (meeting) =>
    readSection(meeting, MEETING_RESOURCES.MINUTES_OVERVIEW, snapshotKeys.meeting(meeting.id), () => fetchMinutesOverview(meeting.id))

  const loadMinutes = (meeting, date) =>
    readSection(meeting, MEETING_RESOURCES.MINUTES, snapshotKeys.minutes(meeting.id, date), () => fetchMinutes(meeting.id, date))

  const loadMinutesRevision = (meeting, minutesId, revision) =>
    readSection(meeting, MEETING_RESOURCES.MINUTES_REVISION, snapshotKeys.revision(minutesId, revision), () =>
      fetchMinutesRevision(minutesId, revision),
    )

  /**
   * A page of the meeting's history. The first is kept; an earlier one (`before`) is asked of the server
   * only and never kept, so offline there's none (OFFLINE_NO_DATA).
   */
  async function loadHistory(meeting, { before = null } = {}) {
    if (!before) {
      return readSection(meeting, MEETING_RESOURCES.HISTORY, snapshotKeys.meeting(meeting.id), () => fetchMeetingHistory(meeting.id))
    }
    if (cache.offline.value) throw new MeetingCacheError(MEETING_CACHE_ERRORS.OFFLINE_NO_DATA, OFFLINE_NO_DATA_MESSAGE)
    return { data: await fetchMeetingHistory(meeting.id, { before }), cachedAt: null, fromCache: false, error: null }
  }

  /** A standup day ('' or none: its latest up to today, kept as "today"). */
  const loadStandup = (meeting, day = '') =>
    readSection(meeting, MEETING_RESOURCES.STANDUP, snapshotKeys.standup(meeting.id, day || null), () =>
      fetchStandup(meeting.id, day || undefined),
    )

  const loadBugReview = (meeting) =>
    readSection(meeting, MEETING_RESOURCES.BUG_REVIEW, snapshotKeys.meeting(meeting.id), () => fetchBugReview(meeting.id))

  const loadSprintReview = (meeting) =>
    readSection(meeting, MEETING_RESOURCES.SPRINT_REVIEW, snapshotKeys.meeting(meeting.id), () => fetchSprintReview(meeting.id))

  return {
    enabled: cache.enabled,
    offline: cache.offline,
    loadUpcoming,
    loadMeeting,
    loadPast,
    loadDecisions,
    loadTemplates,
    loadWorkItems,
    loadAttachments,
    loadMinutesOverview,
    loadMinutes,
    loadMinutesRevision,
    loadHistory,
    loadStandup,
    loadBugReview,
    loadSprintReview,
  }
}
