import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { reactive } from 'vue'

// The pages' loaders are faked here (meetingPrefetch.integration.test.js runs the real ones).
vi.mock('@/composables/useMeetingsPageData.js', () => ({ useMeetingsPageData: () => ({}) }))
vi.mock('./platform.js', () => ({ apiBaseUrl: () => 'https://devflow.acme.com', isNativeApp: () => true }))

const { createMeetingPrefetch } = await import('./meetingPrefetch.js')

const SERVER = 'https://devflow.acme.com'
const T0 = Date.parse('2026-12-11T01:00:00Z')
const MINUTE = 60_000
const alex = { id: 'u-1', name: 'Alex' }
const bea = { id: 'u-2', name: 'Bea' }

const answer = (data) => ({ data, cachedAt: null, fromCache: false, error: null })
const standup = { id: 'mtg-standup', projectId: 'p-web', title: 'Daily standup', meetingType: 'standup', startsAt: '2026-11-02T01:30:00.000Z' }
const bugs = { id: 'mtg-bugs', projectId: 'p-web', title: 'Bug triage', meetingType: 'bug_review', startsAt: '2026-11-03T05:00:00.000Z' }
const sprint = { id: 'mtg-sprint', projectId: 'p-web', title: 'Sprint review', meetingType: 'sprint_review', sprintId: 'sp-9', startsAt: '2026-11-05T13:00:00.000Z' }
const noSprint = { ...sprint, id: 'mtg-nosprint', sprintId: null }

function setUp({ auth: authChanges = {}, workspace: workspaceChanges = {}, kept = [standup, bugs, sprint, noSprint] } = {}) {
  const auth = reactive({ isSignedIn: true, mode: 'online', signingOut: false, lastVerifiedAt: T0, user: alex, permissions: [], ...authChanges })
  const workspace = reactive({
    status: 'ready',
    loadedAt: T0,
    loadedFor: 'u-1',
    users: [alex],
    projects: [{ id: 'p-web' }, { id: 'p-pay' }, { id: 'p-ops' }],
    permissionsByProject: {
      'p-web': ['projects.view', 'meetings.view', 'meetings.manage'],
      'p-pay': ['projects.view', 'meetings.view'],
      'p-ops': ['projects.view'],
    },
    settings: { name: 'Acme' },
    ...workspaceChanges,
  })
  const calls = []
  const record = (name, value) =>
    vi.fn(async (...args) => {
      calls.push([name, ...args.map((arg) => (arg && typeof arg === 'object' && 'id' in arg ? arg.id : arg))])
      return typeof value === 'function' ? value(...args) : value
    })
  const pageData = {
    loadUpcoming: record('upcoming', (projectId) => ({ meetings: [], kept: projectId === 'p-web' ? kept : [], fromCache: false })),
    loadPast: record('past', answer({ items: [], nextBefore: null })),
    loadDecisions: record('decisions', { list: { items: [] }, fromCache: false }),
    loadTemplates: record('templates', answer({ items: [] })),
    loadMeeting: record('meeting', (id) => ({ meeting: { id }, fromCache: false, cachedAt: null, summaryOnly: false })),
    loadWorkItems: record('work_items', answer([])),
    loadAttachments: record('attachments', answer({ attachments: [] })),
    loadMinutesOverview: record('minutes_overview', (meeting) =>
      answer({ dates: meeting.id === 'mtg-standup' ? [{ date: '2026-12-10', minutes: { id: 'mm-1' } }, { date: '2026-12-11', minutes: null }] : [] }),
    ),
    loadMinutes: record('minutes', answer({ id: 'mm-1' })),
    loadMinutesRevision: record('minutes_revision', answer({})),
    loadHistory: record('history', answer({ entries: [], nextCursor: 'c-1' })),
    loadStandup: record('standup', answer({ canSubmit: false })),
    loadBugReview: record('bug_review', answer({ bugs: [] })),
    loadSprintReview: record('sprint_review', answer({ sprint: {} })),
  }
  let time = T0
  const clock = { now: () => time, advance: (ms) => (time += ms) }
  const prefetch = createMeetingPrefetch(auth, workspace, { pageData, now: clock.now, workspaceKey: () => SERVER })
  return { auth, workspace, pageData, calls, clock, prefetch }
}

beforeEach(() => vi.spyOn(console, 'warn').mockImplementation(() => {}))
afterEach(() => vi.restoreAllMocks())

describe('meetings kept ahead of time: what is asked for', () => {
  it('only projects the server gives meetings.view; templates only where meetings.manage', async () => {
    const { prefetch, calls } = setUp()
    expect(await prefetch.maybeRun()).toMatchObject({ stopped: false, skipped: 0 })
    const perProject = calls.filter(([name]) => ['upcoming', 'past', 'decisions', 'templates'].includes(name))
    expect(perProject).toEqual([
      ['upcoming', 'p-web', expect.any(Object)],
      ['past', 'p-web'],
      ['decisions', 'p-web', {}], // the unfiltered log
      ['templates', 'p-web'],
      ['upcoming', 'p-pay', expect.any(Object)],
      ['past', 'p-pay'],
      ['decisions', 'p-pay', {}],
    ])
    expect(calls.some((call) => call.includes('p-ops'))).toBe(false)
  })

  it('asks for the page’s range (today and the next 14 days), which the loader widens to 62', async () => {
    const { prefetch, pageData } = setUp()
    await prefetch.maybeRun()
    const [, range] = pageData.loadUpcoming.mock.calls[0]
    expect(range.to.getTime() - range.from.getTime()).toBe(14 * 24 * 60 * MINUTE)
  })

  it('each upcoming meeting: its own answer, sections, and its kind’s workflow (no sprint, no review)', async () => {
    const { prefetch, calls } = setUp()
    await prefetch.maybeRun()
    const of = (id) => calls.filter((call) => call[1] === id).map(([name]) => name)
    expect(of('mtg-standup')).toEqual(['meeting', 'work_items', 'attachments', 'minutes_overview', 'minutes', 'history', 'standup'])
    expect(of('mtg-bugs')).toEqual(['meeting', 'work_items', 'attachments', 'minutes_overview', 'history', 'bug_review'])
    expect(of('mtg-sprint')).toEqual(['meeting', 'work_items', 'attachments', 'minutes_overview', 'history', 'sprint_review'])
    expect(of('mtg-nosprint')).toEqual(['meeting', 'work_items', 'attachments', 'minutes_overview', 'history'])
  })

  it('minutes only of the newest date the server listed with minutes; never a revision', async () => {
    const { prefetch, calls } = setUp()
    await prefetch.maybeRun()
    expect(calls.filter(([name]) => name === 'minutes')).toEqual([['minutes', 'mtg-standup', '2026-12-10']])
    expect(calls.some(([name]) => name === 'minutes_revision')).toBe(false)
  })

  it('never a meeting twice in a run, nor one of another project or that isn’t a meeting', async () => {
    const elsewhere = { ...bugs, id: 'mtg-pay', projectId: 'p-pay' }
    const { prefetch, calls } = setUp({ kept: [standup, standup, elsewhere, null, { id: 'x' }] })
    await prefetch.maybeRun()
    expect(calls.filter(([name]) => name === 'meeting')).toEqual([['meeting', 'mtg-standup']])
  })

  it('at most 10 meetings per project, the soonest', async () => {
    const many = Array.from({ length: 14 }, (_, n) => ({ ...noSprint, id: `mtg-${String(n).padStart(2, '0')}`, meetingType: 'general' }))
    const { prefetch, calls } = setUp({ kept: many })
    await prefetch.maybeRun()
    expect(calls.filter(([name]) => name === 'meeting').map(([, id]) => id)).toEqual(many.slice(0, 10).map((meeting) => meeting.id))
  })
})

describe('meetings kept ahead of time: when', () => {
  it('at most once per 15 minutes for the same person', async () => {
    const { prefetch, pageData, clock } = setUp()
    await prefetch.maybeRun()
    expect(await prefetch.maybeRun()).toBeNull()
    clock.advance(14 * MINUTE)
    expect(await prefetch.maybeRun()).toBeNull()
    expect(pageData.loadUpcoming).toHaveBeenCalledTimes(2) // one run: two projects
    clock.advance(MINUTE)
    expect(await prefetch.maybeRun()).toMatchObject({ stopped: false })
    expect(pageData.loadUpcoming).toHaveBeenCalledTimes(4)
  })

  it('one run at a time: asked again meanwhile (resume, reconnect), no second run', async () => {
    const { prefetch, pageData } = setUp()
    const first = prefetch.maybeRun()
    const second = prefetch.maybeRun()
    expect(second).toBe(first)
    await first
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(pageData.loadUpcoming).toHaveBeenCalledTimes(2)
  })

  it('nothing offline, without the server’s answer, or for a workspace that failed to load (401, 403, 500)', async () => {
    for (const changes of [
      { auth: { mode: 'offline' } },
      { auth: { signingOut: true } },
      { auth: { isSignedIn: false } },
      { workspace: { status: 'error' } }, // the permissions request failed
      { workspace: { loadedAt: 0 } }, // the offline snapshot, not the server's answer
      { workspace: { loadedFor: 'u-4' } }, // another person's workspace
      { workspace: { permissionsByProject: null } }, // malformed
      { workspace: { projects: undefined } },
    ]) {
      const { prefetch, calls } = setUp(changes)
      expect(await prefetch.maybeRun()).toBeNull()
      expect(calls).toEqual([])
    }
  })

  it('nothing for a person with no project that gives meetings.view', async () => {
    const { prefetch, calls } = setUp({ workspace: { permissionsByProject: { 'p-web': ['projects.view'] } } })
    expect(await prefetch.maybeRun()).toMatchObject({ fetched: 0, stopped: false })
    expect(calls).toEqual([])
  })

  it('someone else signing in has their own run; the first person’s stops', async () => {
    const { prefetch, auth, workspace, pageData } = setUp()
    let release
    pageData.loadPast.mockImplementationOnce(() => new Promise((resolve) => (release = () => resolve(answer({ items: [] })))))
    const first = prefetch.maybeRun()
    await vi.waitFor(() => expect(release).toBeTypeOf('function'))
    auth.user = bea
    workspace.loadedFor = 'u-2'
    prefetch.maybeRun() // Bea's renewal, while Alex's run is still going
    release()
    expect(await first).toMatchObject({ stopped: true })
    // Alex's run asked nothing more; Bea's started once it ended.
    await vi.waitFor(() => expect(pageData.loadUpcoming.mock.calls.length).toBe(3))
    expect(pageData.loadDecisions.mock.calls.filter(([id]) => id === 'p-web').length).toBe(1) // Bea's only
  })
})

describe('meetings kept ahead of time: failures', () => {
  it('a refusal skips that answer only (the copy kept before stays); the rest go on', async () => {
    const { prefetch, pageData, calls } = setUp()
    pageData.loadWorkItems.mockRejectedValue(Object.assign(new Error('Forbidden'), { status: 403, code: 'forbidden' }))
    pageData.loadDecisions.mockRejectedValueOnce(Object.assign(new Error('Server error'), { status: 500 }))
    const summary = await prefetch.maybeRun()
    expect(summary.stopped).toBe(false)
    expect(summary.skipped).toBe(5) // 4 meetings' related work, 1 Decision Log
    expect(calls.filter(([name]) => name === 'history')).toHaveLength(4)
    // Noted by status and code only, never with the answer or the person.
    expect(console.warn).toHaveBeenCalledWith('Meetings: work_items not kept ahead of time:', 403, 'forbidden')
  })

  it('the server out of reach stops the run; with nothing fetched, the next chance may try again', async () => {
    const { prefetch, pageData } = setUp()
    pageData.loadUpcoming.mockRejectedValueOnce(Object.assign(new Error('Network'), { status: 0 }))
    expect(await prefetch.maybeRun()).toMatchObject({ fetched: 0, stopped: true })
    expect(pageData.loadPast).not.toHaveBeenCalled()
    expect(await prefetch.maybeRun()).toMatchObject({ stopped: false }) // e.g. back online at once
  })

  it('the phone’s copy coming back online means the server is out of reach: stop, keep nothing new', async () => {
    const { prefetch, pageData } = setUp()
    pageData.loadPast.mockResolvedValueOnce({ data: { items: [] }, cachedAt: '2026-12-10T08:00:00.000Z', fromCache: true, error: new Error('x') })
    expect(await prefetch.maybeRun()).toMatchObject({ fetched: 1, stopped: true })
    expect(pageData.loadDecisions).not.toHaveBeenCalled()
  })

  it('going offline in the middle stops the run before its next request', async () => {
    const { prefetch, pageData, auth } = setUp()
    pageData.loadPast.mockImplementationOnce(async () => {
      auth.mode = 'offline'
      return answer({ items: [] })
    })
    expect(await prefetch.maybeRun()).toMatchObject({ stopped: true })
    expect(pageData.loadDecisions).not.toHaveBeenCalled()
  })

  it('never rejects: a loader’s own failure (thrown or rejected) is only that answer skipped', async () => {
    const { prefetch, pageData } = setUp()
    pageData.loadUpcoming.mockImplementationOnce(() => {
      throw new TypeError('boom')
    })
    pageData.loadUpcoming.mockRejectedValueOnce(new TypeError('boom'))
    await expect(prefetch.maybeRun()).resolves.toMatchObject({ stopped: false, skipped: 2 })
    expect(pageData.loadPast).toHaveBeenCalledTimes(2) // both projects went on
  })
})
