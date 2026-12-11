import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// The Android app (or a browser), with the server and the phone's local data faked.
const platform = vi.hoisted(() => ({ native: true }))
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => platform.native, apiBaseUrl: () => '' }))

const api = vi.hoisted(() => ({ fetchProjectMeetings: vi.fn(), fetchMeeting: vi.fn() }))
vi.mock('@/services/meetingService.js', () => api)

const phone = vi.hoisted(() => ({
  keepMeetingSnapshot: vi.fn(),
  readMeetingSnapshot: vi.fn(),
  readMeetingSnapshots: vi.fn(),
}))
vi.mock('@/platform/offlineMeetings.js', () => phone)

let useMeetingsPageData, useAuthStore, useWorkspaceStore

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
  ;({ useMeetingsPageData } = await import('./useMeetingsPageData.js'))
  ;({ useAuthStore } = await import('@/stores/authStore.js'))
  ;({ useWorkspaceStore } = await import('@/stores/workspaceStore.js'))
  const { createPinia, setActivePinia } = await import('pinia')
  setActivePinia(createPinia())
  platform.native = true
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new Error('no network in tests'))))
  for (const fn of [...Object.values(api), ...Object.values(phone)]) fn.mockReset()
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
