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
 */
import { useMeetingCache, MeetingCacheError, MEETING_CACHE_ERRORS, OFFLINE_NO_DATA_MESSAGE } from '@/composables/useMeetingCache.js'
import {
  MEETING_RESOURCES,
  MEETINGS_WINDOW_DAYS,
  isMeetingRecord,
  meetingAsOf,
  meetingsBetween,
  meetingsWithin,
  snapshotKeys,
} from '@/offline/meetingSnapshots.js'
import { fetchMeeting, fetchProjectMeetings } from '@/services/meetingService.js'

const DAY_MS = 86_400_000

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

  return { enabled: cache.enabled, offline: cache.offline, loadUpcoming, loadMeeting }
}
