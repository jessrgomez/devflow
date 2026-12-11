import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// The Android app (or a browser), with the server and the phone's local data faked.
const platform = vi.hoisted(() => ({ native: true }))
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => platform.native, apiBaseUrl: () => '' }))

const api = vi.hoisted(() => ({
  fetchProjectMeetings: vi.fn(),
  fetchMeeting: vi.fn(),
  fetchPastMeetings: vi.fn(),
  fetchMeetingWorkItems: vi.fn(),
  fetchMeetingAttachments: vi.fn(),
  fetchMeetingHistory: vi.fn(),
}))
vi.mock('@/services/meetingService.js', () => api)
const decisionApi = vi.hoisted(() => ({ fetchDecisions: vi.fn() }))
vi.mock('@/services/decisionService.js', () => decisionApi)
const templateApi = vi.hoisted(() => ({ fetchMeetingTemplates: vi.fn() }))
vi.mock('@/services/meetingTemplateService.js', () => templateApi)
const minutesApi = vi.hoisted(() => ({ fetchMinutesOverview: vi.fn(), fetchMinutes: vi.fn(), fetchMinutesRevision: vi.fn() }))
vi.mock('@/services/meetingMinutesService.js', () => minutesApi)
const workflowApi = vi.hoisted(() => ({ fetchStandup: vi.fn(), fetchBugReview: vi.fn(), fetchSprintReview: vi.fn() }))
vi.mock('@/services/meetingWorkflowService.js', () => workflowApi)

const phone = vi.hoisted(() => ({
  keepMeetingSnapshot: vi.fn(),
  readMeetingSnapshot: vi.fn(),
  readMeetingSnapshots: vi.fn(),
}))
vi.mock('@/platform/offlineMeetings.js', () => phone)

let useMeetingsPageData, useSavedAsyncData, syncNoteOf, offlineProblemOf, useAuthStore, useWorkspaceStore

const alex = { id: 'u-1', name: 'Alex Rivera' }
const KEPT_AT = '2026-12-10T08:00:00.000Z'
// The page's range: Mon Dec 14 to Mon Dec 28, 2026.
const shown = { from: new Date('2026-12-14T00:00:00Z'), to: new Date('2026-12-28T00:00:00Z') }
const review = {
  id: 'mtg-review',
  projectId: 'p-web',
  title: 'Sprint review prep',
  startsAt: '2026-11-05T13:00:00.000Z',
  timeZone: 'Europe/Berlin',
  repeat: 'weekly',
  durationMinutes: 45,
  cancelledAt: null,
  agendaItems: [{ title: 'Demo', description: '', durationMinutes: 20 }],
}
const serverList = [
  { ...review, occurrences: ['2026-12-17T13:00:00.000Z', '2026-12-24T13:00:00.000Z', '2027-01-07T13:00:00.000Z'] },
]

// Past meetings, the Decision Log and the templates as the server answers them.
const pastPage = { items: [{ meetingId: 'mtg-review', date: '2026-12-10', title: 'Sprint review prep' }], nextBefore: '2026-11-10T00:00:00.000Z' }
const decision = (number, extra = {}) => ({
  id: `dec-${number}`,
  number,
  title: `Decision ${number}`,
  rationale: '',
  status: 'active',
  source: 'manual',
  meetingId: null,
  decidedOn: '2026-12-01',
  canEdit: true,
  ...extra,
})
const decisionLog = {
  projectId: 'p-web',
  items: [decision(2, { title: 'Use Postgres for reports', status: 'superseded' }), decision(1, { title: 'Ship weekly' })],
  total: 2,
  truncated: false,
  canManage: true,
}
const templateList = { items: [{ id: 'mt-1', name: 'Standup', meetingType: 'standup' }] }

function signIn({ offline = false } = {}) {
  const auth = useAuthStore()
  auth.user = alex
  auth.status = 'signed-in'
  auth.mode = offline ? 'offline' : 'online'
  auth.permissions = ['projects.work_in_own']
  useWorkspaceStore().applySnapshot({
    session: { user: alex },
    users: [alex],
    projects: [{ id: 'p-web', key: 'WEB', name: 'Customer Portal', memberIds: ['u-1'] }],
    permissionsByProject: { 'p-web': ['projects.view', 'meetings.view', 'meetings.manage'] },
  })
}

beforeEach(async () => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-12-11T09:00:00.000Z')) // a day after KEPT_AT
  vi.resetModules()
  ;({ useMeetingsPageData, useSavedAsyncData, syncNoteOf, offlineProblemOf } = await import('./useMeetingsPageData.js'))
  ;({ useAuthStore } = await import('@/stores/authStore.js'))
  ;({ useWorkspaceStore } = await import('@/stores/workspaceStore.js'))
  const { createPinia, setActivePinia } = await import('pinia')
  setActivePinia(createPinia())
  platform.native = true
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('no network in tests'))))
  const fakes = [api, decisionApi, templateApi, minutesApi, workflowApi, phone].flatMap((fns) => Object.values(fns))
  for (const fn of fakes) {
    fn.mockReset()
  }
  api.fetchProjectMeetings.mockResolvedValue(serverList)
  api.fetchMeeting.mockResolvedValue({ ...review, occurrences: ['2026-12-17T13:00:00.000Z'] })
  phone.keepMeetingSnapshot.mockResolvedValue(KEPT_AT)
  phone.readMeetingSnapshot.mockResolvedValue(null)
})
afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('the Meetings page in a browser', () => {
  it('asks the server for the page’s range only and shows its answer as it is', async () => {
    platform.native = false
    signIn()
    const loaded = await useMeetingsPageData().loadUpcoming('p-web', shown)
    expect(api.fetchProjectMeetings).toHaveBeenCalledWith('p-web', shown)
    expect(loaded).toEqual({ meetings: serverList, kept: serverList, cachedAt: null, fromCache: false, error: null })
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
  })
})

describe('the Meetings page in the app, online', () => {
  it('asks for a wider window, keeps it, and shows the page’s range of the server’s occurrences', async () => {
    signIn()
    const loaded = await useMeetingsPageData().loadUpcoming('p-web', shown)
    const [, asked] = api.fetchProjectMeetings.mock.calls[0]
    expect(asked.from).toEqual(shown.from)
    expect(asked.to).toEqual(new Date('2027-02-14T00:00:00Z')) // 62 days
    expect(loaded.meetings[0].occurrences).toEqual(['2026-12-17T13:00:00.000Z', '2026-12-24T13:00:00.000Z'])
    expect(loaded.kept).toEqual(serverList)
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalled())
    expect(phone.keepMeetingSnapshot.mock.calls[0][1]).toMatchObject({ resource: 'meetings', scopeKey: 'p-web', projectId: 'p-web', payload: serverList })
  })

  it('keeps a meeting opened on its own under its project', async () => {
    signIn()
    const loaded = await useMeetingsPageData().loadMeeting('mtg-review')
    expect(loaded).toMatchObject({ fromCache: false, cachedAt: null, summaryOnly: false })
    expect(loaded.meeting.occurrences).toEqual(['2026-12-17T13:00:00.000Z'])
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalled())
    expect(phone.keepMeetingSnapshot.mock.calls[0][1]).toMatchObject({ resource: 'meeting', scopeKey: 'mtg-review', projectId: 'p-web' })
  })
})

describe('the Meetings page in the app, offline', () => {
  it('lists the kept meetings with today’s occurrences worked out again, asking the server nothing', async () => {
    signIn({ offline: true })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: serverList, cachedAt: KEPT_AT })
    // Days later, offline: Dec 21 to Jan 4.
    const later = { from: new Date('2026-12-21T00:00:00Z'), to: new Date('2027-01-04T00:00:00Z') }
    const loaded = await useMeetingsPageData().loadUpcoming('p-web', later)
    expect(loaded.meetings[0].occurrences).toEqual(['2026-12-24T13:00:00.000Z', '2026-12-31T13:00:00.000Z'])
    expect(loaded).toMatchObject({ cachedAt: KEPT_AT, fromCache: true, error: null })
    expect(api.fetchProjectMeetings).not.toHaveBeenCalled()
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it('says there is nothing kept yet, so the page can say to open it online once', async () => {
    signIn({ offline: true })
    await expect(useMeetingsPageData().loadUpcoming('p-web', shown)).rejects.toMatchObject({ code: 'offline_no_data' })
    expect(api.fetchProjectMeetings).not.toHaveBeenCalled()
  })

  it('opens a kept meeting with its next 14 days worked out from now', async () => {
    signIn({ offline: true })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: { ...review, occurrences: ['old'] }, cachedAt: KEPT_AT })
    const loaded = await useMeetingsPageData().loadMeeting('mtg-review', { now: new Date('2026-12-14T00:00:00Z') })
    // Its own details, kept: not a summary.
    expect(loaded).toMatchObject({ fromCache: true, cachedAt: KEPT_AT, summaryOnly: false })
    expect(loaded.meeting.occurrences).toEqual(['2026-12-17T13:00:00.000Z', '2026-12-24T13:00:00.000Z'])
    expect(loaded.meeting.agendaItems).toEqual(review.agendaItems)
    expect(api.fetchMeeting).not.toHaveBeenCalled()
  })

  it('opens a meeting never opened on its own from the list kept, said to be only a summary', async () => {
    signIn({ offline: true })
    const page = useMeetingsPageData()
    const listAt = '2026-12-09T07:00:00.000Z'
    const fromList = await page.loadMeeting('mtg-review', { kept: serverList, keptAt: listAt, now: new Date('2026-12-14T00:00:00Z') })
    expect(fromList).toMatchObject({ fromCache: true, cachedAt: listAt, summaryOnly: true })
    expect(fromList.meeting.occurrences).toEqual(['2026-12-17T13:00:00.000Z', '2026-12-24T13:00:00.000Z'])

    // A kept copy that isn't this meeting can't be shown as its details: the list's summary instead.
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: { id: 'mtg-other' }, cachedAt: KEPT_AT })
    expect(await page.loadMeeting('mtg-review', { kept: serverList, keptAt: listAt })).toMatchObject({ summaryOnly: true })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: null, cachedAt: KEPT_AT })
    await expect(page.loadMeeting('mtg-review')).rejects.toMatchObject({ code: 'offline_no_data' })
  })

  it('opens a cancelled meeting with no occurrences', async () => {
    signIn({ offline: true })
    const page = useMeetingsPageData()

    phone.readMeetingSnapshot.mockResolvedValue({
      projectId: 'p-web',
      payload: { ...review, cancelledAt: '2026-12-01T00:00:00.000Z', occurrences: ['2026-12-03T13:00:00.000Z'] },
      cachedAt: KEPT_AT,
    })
    expect((await page.loadMeeting('mtg-review')).meeting.occurrences).toEqual([])
  })

  it('shows nothing of a list or a meeting kept 7 days ago or more, not even the list’s summary', async () => {
    signIn({ offline: true })
    const page = useMeetingsPageData()
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: serverList, cachedAt: '2026-12-02T08:00:00.000Z' })
    await expect(page.loadUpcoming('p-web', shown)).rejects.toMatchObject({ code: 'offline_expired' })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: review, cachedAt: '2026-12-02T08:00:00.000Z' })
    await expect(page.loadMeeting('mtg-review', { kept: serverList })).rejects.toMatchObject({ code: 'offline_expired' })
  })

  it('still says nothing is kept for a meeting in neither copy', async () => {
    signIn({ offline: true })
    await expect(useMeetingsPageData().loadMeeting('mtg-unknown', { kept: serverList })).rejects.toMatchObject({
      code: 'offline_no_data',
    })
    expect(api.fetchMeeting).not.toHaveBeenCalled()
  })
})

describe('Past meetings, the Decision Log and templates in a browser', () => {
  it('asks the server as before, with the filters, and keeps nothing', async () => {
    platform.native = false
    signIn()
    api.fetchPastMeetings.mockResolvedValue(pastPage)
    decisionApi.fetchDecisions.mockResolvedValue(decisionLog)
    templateApi.fetchMeetingTemplates.mockResolvedValue(templateList)
    const page = useMeetingsPageData()
    expect(await page.loadPast('p-web', { before: '2026-11-10T00:00:00.000Z' })).toEqual({ page: pastPage, cachedAt: null, fromCache: false, error: null })
    expect(api.fetchPastMeetings).toHaveBeenCalledWith('p-web', { before: '2026-11-10T00:00:00.000Z' })
    expect((await page.loadDecisions('p-web', { q: 'postgres', status: '' })).list).toBe(decisionLog)
    expect(decisionApi.fetchDecisions).toHaveBeenCalledWith('p-web', { q: 'postgres', status: '' })
    expect((await page.loadTemplates('p-web')).templates).toBe(templateList)
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
  })
})

describe('Past meetings in the app', () => {
  it('online, keeps each page under its project and its `before` (the newest as “latest”)', async () => {
    signIn()
    api.fetchPastMeetings.mockResolvedValue(pastPage)
    const page = useMeetingsPageData()
    await page.loadPast('p-web')
    await page.loadPast('p-web', { before: '2026-11-10T00:00:00.000Z' })
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(2))
    expect(phone.keepMeetingSnapshot.mock.calls.map((call) => call[1].scopeKey)).toEqual(['p-web|latest', 'p-web|2026-11-10T00:00:00.000Z'])
    expect(phone.keepMeetingSnapshot.mock.calls[0][1]).toMatchObject({ resource: 'past', projectId: 'p-web', payload: pastPage })
  })

  it('offline, reads a page kept, and says an earlier page never kept is missing', async () => {
    signIn({ offline: true })
    phone.readMeetingSnapshot.mockImplementation(async (userId, { scopeKey }) =>
      scopeKey === 'p-web|latest' ? { projectId: 'p-web', payload: pastPage, cachedAt: KEPT_AT } : null,
    )
    const page = useMeetingsPageData()
    expect(await page.loadPast('p-web')).toEqual({ page: pastPage, cachedAt: KEPT_AT, fromCache: true, error: null })
    await expect(page.loadPast('p-web', { before: pastPage.nextBefore })).rejects.toMatchObject({ code: 'offline_no_data' })
    expect(api.fetchPastMeetings).not.toHaveBeenCalled()
  })
})

describe('the Decision Log in the app', () => {
  it('online, keeps the whole log, but never a filtered one in its place', async () => {
    signIn()
    decisionApi.fetchDecisions.mockResolvedValue(decisionLog)
    const page = useMeetingsPageData()
    expect((await page.loadDecisions('p-web', { q: '', status: '' })).list).toBe(decisionLog)
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(1))
    expect(phone.keepMeetingSnapshot.mock.calls[0][1]).toMatchObject({ resource: 'decisions', scopeKey: 'p-web', payload: decisionLog })

    const onlyFirst = { ...decisionLog, items: [decisionLog.items[1]], total: 1 }
    decisionApi.fetchDecisions.mockResolvedValue(onlyFirst)
    const filtered = await page.loadDecisions('p-web', { q: 'ship' })
    expect(filtered.list).toBe(onlyFirst) // the server filtered it, and may still allow changes
    expect(decisionApi.fetchDecisions).toHaveBeenLastCalledWith('p-web', { q: 'ship' })
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(1)
  })

  it('offline, searches and filters the log kept on the phone, with nothing editable', async () => {
    signIn({ offline: true })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisionLog, cachedAt: KEPT_AT })
    const page = useMeetingsPageData()
    const all = await page.loadDecisions('p-web', {})
    expect(all).toMatchObject({ cachedAt: KEPT_AT, fromCache: true, error: null })
    expect(all.list).toMatchObject({ total: 2, canManage: false })
    expect(all.list.items.every((item) => item.canEdit === false)).toBe(true)
    const found = await page.loadDecisions('p-web', { q: 'POSTGRES', status: 'superseded' })
    expect(found.list.items.map((item) => item.number)).toEqual([2])
    expect(decisionApi.fetchDecisions).not.toHaveBeenCalled()
    // The server's rules: refused the same way offline.
    await expect(page.loadDecisions('p-web', { from: '2026-12-09', to: '2026-12-01' })).rejects.toMatchObject({
      code: 'validation_failed',
      errors: { to: 'The end date can’t be before the start date.' },
    })
  })

  it('with the server out of reach, filters the log kept instead, read-only', async () => {
    signIn()
    decisionApi.fetchDecisions.mockRejectedValue(Object.assign(new Error('Network'), { status: 0 }))
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: decisionLog, cachedAt: KEPT_AT })
    const result = await useMeetingsPageData().loadDecisions('p-web', { q: 'ship' })
    expect(result).toMatchObject({ fromCache: true, cachedAt: KEPT_AT })
    expect(result.list.items.map((item) => [item.number, item.canEdit])).toEqual([[1, false]])
    expect(result.list.canManage).toBe(false)
  })
})

describe('meeting templates in the app', () => {
  it('online, keeps the list; offline, reads it with nothing asked of the server', async () => {
    signIn()
    templateApi.fetchMeetingTemplates.mockResolvedValue(templateList)
    expect(await useMeetingsPageData().loadTemplates('p-web')).toEqual({ templates: templateList, cachedAt: null, fromCache: false, error: null })
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalled())
    expect(phone.keepMeetingSnapshot.mock.calls[0][1]).toMatchObject({ resource: 'templates', scopeKey: 'p-web', payload: templateList })

    useAuthStore().mode = 'offline'
    templateApi.fetchMeetingTemplates.mockClear()
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: templateList, cachedAt: KEPT_AT })
    expect(await useMeetingsPageData().loadTemplates('p-web')).toEqual({ templates: templateList, cachedAt: KEPT_AT, fromCache: true, error: null })
    expect(templateApi.fetchMeetingTemplates).not.toHaveBeenCalled()
  })

  it('offline with nothing kept, or kept too long ago, says so', async () => {
    signIn({ offline: true })
    const page = useMeetingsPageData()
    await expect(page.loadTemplates('p-web')).rejects.toMatchObject({ code: 'offline_no_data' })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: templateList, cachedAt: '2026-12-01T08:00:00.000Z' })
    await expect(page.loadTemplates('p-web')).rejects.toMatchObject({ code: 'offline_expired' })
  })
})

describe('the note and the empty states of a section shown from the phone', () => {
  it('says when the copy was saved on the phone (and how long ago), and why it is shown; never “synced”', () => {
    expect(syncNoteOf({ fromCache: false, cachedAt: null }, 'Offline.')).toBe('')
    expect(syncNoteOf(null, 'Offline.')).toBe('')
    const offline = syncNoteOf({ fromCache: true, cachedAt: KEPT_AT, error: null }, 'Offline, read-only.')
    expect(offline).toMatch(/^Offline, read-only\. Saved on this phone: .+ \(.+\)\.$/)
    expect(offline).toContain('(yesterday)') // KEPT_AT is a day before the clock here (formatRelativeTime)
    expect(syncNoteOf({ fromCache: true, cachedAt: KEPT_AT, error: new Error('x') }, 'Offline.')).toMatch(
      /^DevFlow can’t reach the server right now\. Saved on this phone: /,
    )
    expect(syncNoteOf({ fromCache: true, cachedAt: null, error: null }, 'Offline.')).toBe('Offline. Saved on this phone.')
    expect(offline).not.toMatch(/sync/i)
  })

  it('words nothing kept, a copy too old and no access; other failures are left to the error state', () => {
    expect(offlineProblemOf({ code: 'offline_no_data', message: 'x' }, 'Open it online.')).toEqual({
      icon: 'wifi-off',
      title: 'No offline data yet',
      description: 'Open it online.',
    })
    expect(offlineProblemOf({ code: 'offline_expired', message: 'Too old.' }, '')).toMatchObject({ title: 'Offline data is too old', description: 'Too old.' })
    expect(offlineProblemOf({ code: 'offline_not_allowed', message: 'No.' }, '')).toEqual({
      icon: 'lock',
      title: 'Access removed',
      description: 'You no longer have access to this project’s Meetings, so what this phone saved isn’t shown.',
    })
    expect(offlineProblemOf({ code: 'validation_failed', message: 'x' }, '')).toBeNull()
    expect(offlineProblemOf(null, '')).toBeNull()
  })
})

describe('an opened meeting’s sections in the app (Step 6)', () => {
  const meeting = { ...review, id: 'mtg-review', projectId: 'p-web' }
  const sections = [
    // [loader call, API fake, resource, scope key]
    [(page) => page.loadWorkItems(meeting), () => api.fetchMeetingWorkItems, 'work_items', 'mtg-review'],
    [(page) => page.loadAttachments(meeting), () => api.fetchMeetingAttachments, 'attachments', 'mtg-review'],
    [(page) => page.loadMinutesOverview(meeting), () => minutesApi.fetchMinutesOverview, 'minutes_overview', 'mtg-review'],
    [(page) => page.loadMinutes(meeting, '2026-12-10'), () => minutesApi.fetchMinutes, 'minutes', 'mtg-review|2026-12-10'],
    [(page) => page.loadMinutesRevision(meeting, 'mm-1', 2), () => minutesApi.fetchMinutesRevision, 'minutes_revision', 'mm-1|2'],
    [(page) => page.loadHistory(meeting), () => api.fetchMeetingHistory, 'history', 'mtg-review'],
    [(page) => page.loadStandup(meeting), () => workflowApi.fetchStandup, 'standup', 'mtg-review|today'],
    [(page) => page.loadStandup(meeting, '2026-12-09'), () => workflowApi.fetchStandup, 'standup', 'mtg-review|2026-12-09'],
    [(page) => page.loadBugReview(meeting), () => workflowApi.fetchBugReview, 'bug_review', 'mtg-review'],
    [(page) => page.loadSprintReview(meeting), () => workflowApi.fetchSprintReview, 'sprint_review', 'mtg-review'],
  ]

  it('online, keeps each answer under the meeting’s project, with its own scope', async () => {
    signIn()
    for (const [, fake] of sections) fake().mockResolvedValue({ answer: true })
    const page = useMeetingsPageData()
    for (const [load] of sections) expect(await load(page)).toEqual({ data: { answer: true }, cachedAt: null, fromCache: false, error: null })
    await vi.waitFor(() => expect(phone.keepMeetingSnapshot).toHaveBeenCalledTimes(sections.length))
    expect(phone.keepMeetingSnapshot.mock.calls.map((call) => [call[1].resource, call[1].scopeKey, call[1].projectId])).toEqual(
      sections.map(([, , resource, scopeKey]) => [resource, scopeKey, 'p-web']),
    )
    expect(api.fetchMeetingWorkItems).toHaveBeenCalledWith('mtg-review')
    expect(minutesApi.fetchMinutes).toHaveBeenCalledWith('mtg-review', '2026-12-10')
    expect(minutesApi.fetchMinutesRevision).toHaveBeenCalledWith('mm-1', 2)
    expect(workflowApi.fetchStandup.mock.calls).toEqual([['mtg-review', undefined], ['mtg-review', '2026-12-09']])
  })

  it('offline, reads each from the phone, asks the server nothing, and offers no change', async () => {
    signIn({ offline: true })
    const kept = {
      work_items: [{ taskId: 't-1', key: 'WEB-1' }],
      attachments: { attachments: [{ id: 'f-1', name: 'spec.pdf', url: null, downloadUrl: null, canDelete: false }], canUpload: false },
      minutes: { id: 'mm-1', permissions: { canEdit: true, canPublish: true }, items: [{ id: 'i-1', canUpdate: true }] },
      standup: { canSubmit: true, canSeeAll: true, updates: [] },
      bug_review: { canAddBugs: true, canPropose: true, canApprove: true, canApply: true, bugs: [] },
      sprint_review: { canAssess: true, canApprove: true },
    }
    phone.readMeetingSnapshot.mockImplementation(async (userId, { resource }) => ({
      projectId: 'p-web',
      payload: kept[resource] ?? { kept: resource },
      cachedAt: KEPT_AT,
    }))
    const page = useMeetingsPageData()
    for (const [load] of sections) expect(await load(page)).toMatchObject({ cachedAt: KEPT_AT, fromCache: true, error: null })
    expect((await page.loadMinutes(meeting, '2026-12-10')).data).toEqual({
      id: 'mm-1',
      permissions: { canEdit: false, canPublish: false },
      items: [{ id: 'i-1', canUpdate: false }],
    })
    expect((await page.loadStandup(meeting)).data).toEqual({ canSubmit: false, canSeeAll: true, updates: [] })
    expect((await page.loadBugReview(meeting)).data).toMatchObject({ canAddBugs: false, canPropose: false, canApprove: false, canApply: false })
    expect((await page.loadSprintReview(meeting)).data).toEqual({ canAssess: false, canApprove: false })
    expect((await page.loadAttachments(meeting)).data.attachments[0]).toMatchObject({ url: null, downloadUrl: null, canDelete: false })
    expect([...sections.map(([, fake]) => fake())].every((fake) => fake.mock.calls.length === 0)).toBe(true)
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it('history: an earlier page is the server’s only, never kept; offline there’s none', async () => {
    signIn()
    api.fetchMeetingHistory.mockResolvedValue({ entries: [{ id: 'a-1' }], nextCursor: null })
    const page = useMeetingsPageData()
    expect(await page.loadHistory(meeting, { before: 'cursor-1' })).toEqual({
      data: { entries: [{ id: 'a-1' }], nextCursor: null },
      cachedAt: null,
      fromCache: false,
      error: null,
    })
    expect(api.fetchMeetingHistory).toHaveBeenCalledWith('mtg-review', { before: 'cursor-1' })
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(phone.keepMeetingSnapshot).not.toHaveBeenCalled()

    useAuthStore().mode = 'offline'
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: 'p-web', payload: { entries: [], nextCursor: 'cursor-1' }, cachedAt: KEPT_AT })
    await expect(page.loadHistory(meeting, { before: 'cursor-1' })).rejects.toMatchObject({ code: 'offline_no_data' })
    expect(api.fetchMeetingHistory).toHaveBeenCalledTimes(1)
  })

  it('offline, a section never kept, or of a meeting with no project, says so', async () => {
    signIn({ offline: true })
    const page = useMeetingsPageData()
    await expect(page.loadMinutes(meeting, '2026-12-03')).rejects.toMatchObject({ code: 'offline_no_data' })
    phone.readMeetingSnapshot.mockResolvedValue({ projectId: null, payload: {}, cachedAt: KEPT_AT })
    await expect(page.loadBugReview({ id: 'mtg-x' })).rejects.toMatchObject({ code: 'offline_not_allowed' })
  })
})

describe('useSavedAsyncData: whether a section shows the phone’s copy', () => {
  it('says so for what the loader answered, and not for what the section sets itself', async () => {
    const { effectScope, nextTick, ref } = await import('vue')
    const scope = effectScope()
    const key = ref('a')
    const answers = { a: { id: 'a' }, b: { id: 'b' } }
    const section = scope.run(() =>
      useSavedAsyncData(key, async (k) => ({ data: answers[k], cachedAt: KEPT_AT, fromCache: k === 'a', error: null })),
    )
    await vi.waitFor(() => expect(section.status.value).toBe('success'))
    expect(section.saved.value).toEqual({ fromCache: true, cachedAt: KEPT_AT, error: null })
    section.data.value = { id: 'saved by the section' } // e.g. what a save returned
    expect(section.saved.value).toBeNull()
    key.value = 'b'
    await nextTick()
    await vi.waitFor(() => expect(section.data.value).toEqual({ id: 'b' }))
    expect(section.saved.value).toMatchObject({ fromCache: false })
    scope.stop()
  })

  it('never lets an older answer replace a newer one', async () => {
    const { effectScope, nextTick, ref } = await import('vue')
    const scope = effectScope()
    const key = ref('slow')
    let answerSlow
    const section = scope.run(() =>
      useSavedAsyncData(key, (k) =>
        k === 'slow'
          ? new Promise((resolve) => (answerSlow = resolve))
          : Promise.resolve({ data: { id: 'fast' }, cachedAt: null, fromCache: false, error: null }),
      ),
    )
    key.value = 'fast'
    await nextTick()
    await vi.waitFor(() => expect(section.data.value).toEqual({ id: 'fast' }))
    answerSlow({ data: { id: 'slow' }, cachedAt: KEPT_AT, fromCache: true, error: null })
    await new Promise((resolve) => setTimeout(resolve, 10))
    expect(section.data.value).toEqual({ id: 'fast' })
    expect(section.saved.value).toMatchObject({ fromCache: false })
    scope.stop()
  })
})
