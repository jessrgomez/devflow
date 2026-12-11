/*
 * Android app: the Meetings of the projects the person may see, kept on the phone ahead of time
 * (Step 1A, Step 7), so they're there offline without having been opened. Imported only in the app
 * (main.js), never in a browser.
 *
 * When: right after offline access is renewed with what the server just confirmed (offlineSnapshots:
 * the session, the projects and the permissions in each, for the person signed in, online), and when
 * the app comes back online or to the foreground: at most once per PREFETCH_INTERVAL_MS (15 minutes)
 * per person and server, one run at a time. No timer of its own.
 *
 * Which projects: only those the server's answer gives meetings.view (prefetchPlanOf); templates only
 * where it gives meetings.manage. Never from the offline snapshot (offlineStateOf needs the server's
 * answer), and nothing at all when that answer can't be read.
 *
 * What, per project, through the pages' own loaders (useMeetingsPageData, so the same requests, ranges
 * and scopes, kept by useMeetingCache: forKeeping, the size limit, the request order, and only for the
 * person signed in): the upcoming list (the 62-day window), the newest page of Past meetings, the
 * unfiltered Decision Log (the server's newest 500 at most) and the templates; then for the first
 * PREFETCH_MEETINGS_PER_PROJECT upcoming meetings: the meeting, its related work (metadata), its files
 * (metadata only), its minutes overview and the minutes of the newest date the overview lists with
 * minutes, the first page of its history, and its Standup (latest day), Bug Review or Sprint Review.
 * Not kept ahead of time: other dates' minutes, revisions, earlier pages (kept when opened online).
 *
 * A request that fails keeps nothing, so the copy kept before stays; the others go on (a refusal is
 * noted with its status only, never the answer). The server out of reach, offline, signed out or
 * someone else signed in: the run stops, and nothing it fetched is kept for anyone else.
 */
import { MeetingCacheError, isUnreachable } from '@/composables/useMeetingCache.js'
import { useMeetingsPageData } from '@/composables/useMeetingsPageData.js'
import {
  MEETING_NEXT_DAYS,
  MEETING_RESOURCES,
  PREFETCH_INTERVAL_MS,
  PREFETCH_MEETINGS_PER_PROJECT,
  PREFETCH_RESOURCES,
  isMeetingRecord,
  newestMinutesDate,
  prefetchPlanOf,
  snapshotKeys,
} from '@/offline/meetingSnapshots.js'
import { meetingTypeOf } from '@/utils/meetingWorkflows.js'
import { offlineStateOf } from './offlineSnapshots.js'
import { apiBaseUrl } from './platform.js'

const DAY_MS = 86_400_000

/** The run can't go on: offline, the server out of reach, or not the same person or server any more. */
class Stopped extends Error {}

/** The Meetings page's range: today (from its start, on this phone) and the next 14 days. */
function pageRange(now) {
  const today = new Date(now)
  const from = new Date(today.getFullYear(), today.getMonth(), today.getDate())
  return { from, to: new Date(from.getTime() + MEETING_NEXT_DAYS * DAY_MS) }
}

/**
 * @param auth       the auth store
 * @param workspace  the workspace store
 * @returns {{ maybeRun: () => Promise<object|null> }} maybeRun: a run if one is due (else null, or the
 *          run already going); resolves to { fetched, skipped, stopped }, never rejects
 */
export function createMeetingPrefetch(
  auth,
  workspace,
  {
    pageData = useMeetingsPageData(),
    now = () => Date.now(),
    intervalMs = PREFETCH_INTERVAL_MS,
    workspaceKey = () => apiBaseUrl() || window.location.origin,
  } = {},
) {
  /** When each person's run (on this server) last started. */
  const lastRun = new Map()
  let running = null
  let askedAgain = false

  function maybeRun() {
    if (running) {
      // One run at a time; once it's done, see whether another is due (e.g. someone else signed in).
      askedAgain = true
      return running
    }
    const plan = prefetchPlanOf(offlineStateOf(auth, workspace))
    if (!plan) return Promise.resolve(null)
    const context = { userId: plan.userId, workspace: workspaceKey() }
    const key = `${context.workspace}\u0000${context.userId}`
    const last = lastRun.get(key)
    if (last !== undefined && now() - last < intervalMs) return Promise.resolve(null)
    lastRun.set(key, now())
    running = prefetch(plan, context)
      .then((summary) => {
        // Stopped before anything came (e.g. the server dropped at once): the next chance may try again.
        if (summary.stopped && summary.fetched === 0) lastRun.delete(key)
        return summary
      })
      .catch((error) => {
        console.warn('Meetings: not kept ahead of time:', error?.code ?? '', error?.message ?? error)
        return { fetched: 0, skipped: 0, stopped: true }
      })
      .finally(() => {
        running = null
        if (askedAgain) {
          askedAgain = false
          maybeRun()
        }
      })
    return running
  }

  async function prefetch(plan, context) {
    const summary = { fetched: 0, skipped: 0, stopped: false }
    const asked = new Set()
    const stillCurrent = () =>
      auth.user?.id === context.userId &&
      auth.mode === 'online' &&
      !auth.signingOut &&
      workspaceKey() === context.workspace

    /** One request, once per run; null when it was refused (what was kept before stays). */
    async function step(resource, scopeKey, load) {
      if (!PREFETCH_RESOURCES.includes(resource)) throw new TypeError(`Not kept ahead of time: ${String(resource)}`)
      if (!stillCurrent()) throw new Stopped()
      const key = `${resource}\u0000${scopeKey}`
      if (asked.has(key)) return null
      asked.add(key)
      let result
      try {
        result = await load()
      } catch (error) {
        if (isUnreachable(error) || error?.code === 'signed_out' || error instanceof MeetingCacheError) throw new Stopped()
        summary.skipped += 1
        console.warn(`Meetings: ${resource} not kept ahead of time:`, error?.status ?? '', error?.code ?? '')
        return null
      }
      // Online, the phone's copy only comes back when the server can't be reached: stop, keep nothing.
      if (result?.fromCache) throw new Stopped()
      summary.fetched += 1
      return result
    }

    async function prefetchMeeting(meeting) {
      const id = meeting.id
      await step(MEETING_RESOURCES.MEETING, snapshotKeys.meeting(id), () => pageData.loadMeeting(id))
      await step(MEETING_RESOURCES.WORK_ITEMS, snapshotKeys.meeting(id), () => pageData.loadWorkItems(meeting))
      await step(MEETING_RESOURCES.ATTACHMENTS, snapshotKeys.meeting(id), () => pageData.loadAttachments(meeting))
      const overview = await step(MEETING_RESOURCES.MINUTES_OVERVIEW, snapshotKeys.meeting(id), () =>
        pageData.loadMinutesOverview(meeting),
      )
      // Only a date the server listed with minutes: never one it didn't.
      const date = newestMinutesDate(overview?.data)
      if (date) await step(MEETING_RESOURCES.MINUTES, snapshotKeys.minutes(id, date), () => pageData.loadMinutes(meeting, date))
      await step(MEETING_RESOURCES.HISTORY, snapshotKeys.meeting(id), () => pageData.loadHistory(meeting))
      const type = meetingTypeOf(meeting)
      if (type === 'standup') {
        await step(MEETING_RESOURCES.STANDUP, snapshotKeys.standup(id), () => pageData.loadStandup(meeting))
      } else if (type === 'bug_review') {
        await step(MEETING_RESOURCES.BUG_REVIEW, snapshotKeys.meeting(id), () => pageData.loadBugReview(meeting))
      } else if (type === 'sprint_review' && meeting.sprintId) {
        await step(MEETING_RESOURCES.SPRINT_REVIEW, snapshotKeys.meeting(id), () => pageData.loadSprintReview(meeting))
      }
    }

    async function prefetchProject({ id, manages }) {
      const upcoming = await step(MEETING_RESOURCES.MEETINGS, snapshotKeys.project(id), () =>
        pageData.loadUpcoming(id, pageRange(now())),
      )
      await step(MEETING_RESOURCES.PAST, snapshotKeys.past(id), () => pageData.loadPast(id))
      // Unfiltered: the whole log the server sends (a filtered one is never kept in its place).
      await step(MEETING_RESOURCES.DECISIONS, snapshotKeys.project(id), () => pageData.loadDecisions(id, {}))
      if (manages) await step(MEETING_RESOURCES.TEMPLATES, snapshotKeys.project(id), () => pageData.loadTemplates(id))
      const meetings = (Array.isArray(upcoming?.kept) ? upcoming.kept : [])
        .filter((meeting) => isMeetingRecord(meeting, meeting?.id) && meeting.projectId === id)
        .slice(0, PREFETCH_MEETINGS_PER_PROJECT)
      for (const meeting of meetings) await prefetchMeeting(meeting)
    }

    try {
      for (const project of plan.projects) await prefetchProject(project)
    } catch (error) {
      if (!(error instanceof Stopped)) throw error
      summary.stopped = true
    }
    return summary
  }

  return { maybeRun }
}

/**
 * Started once (main.js): a run after each renewal of offline access (call maybeRun), and when the app
 * comes back online or to the foreground. Each is a run only if one is due.
 */
export function keepMeetingsPrefetched(auth, workspace, options) {
  const prefetch = createMeetingPrefetch(auth, workspace, options)
  window.addEventListener('online', () => prefetch.maybeRun())
  window.addEventListener('devflow:resume', () => prefetch.maybeRun())
  return prefetch
}
