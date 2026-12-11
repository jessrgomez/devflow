import { describe, expect, it } from 'vitest'
import { MEETING_SNAPSHOT_RESOURCES } from './localRepository.js'
import {
  DECISION_QUERY_MAX,
  DecisionFilterError,
  LATEST_PAGE,
  MEETING_RESOURCES,
  SNAPSHOT_MAX_AGE_MS,
  isMeetingRecord,
  isSnapshotCurrent,
  meetingAsOf,
  meetingProjectIdsOf,
  newestMinutesDate,
  PREFETCH_RESOURCES,
  prefetchPlanOf,
  readOnlyCopy,
  meetingsBetween,
  meetingsWithin,
  attachmentMetadata,
  filterDecisions,
  forKeeping,
  isMeetingResource,
  snapshotKeys,
} from './meetingSnapshots.js'

const file = (extra = {}) => ({
  id: 'ma-1',
  meetingId: 'mtg-web-review',
  name: 'Demo notes.pdf',
  extension: 'pdf',
  contentType: 'application/pdf',
  size: 120_000,
  uploadedById: 'u-4',
  createdAt: '2026-12-03T14:00:00.000Z',
  url: '/api/meeting-attachments/ma-1',
  downloadUrl: '/api/meeting-attachments/ma-1?download=true',
  preview: 'pdf',
  canDelete: true,
  category: 'file',
  occurrenceDate: null,
  ...extra,
})

describe('meeting snapshots: kinds and keys', () => {
  it('names exactly the kinds the repository accepts', () => {
    expect([...Object.values(MEETING_RESOURCES)].sort()).toEqual([...MEETING_SNAPSHOT_RESOURCES].sort())
    expect(isMeetingResource(MEETING_RESOURCES.DECISIONS)).toBe(true)
    expect(isMeetingResource('tasks')).toBe(false)
    expect(Object.isFrozen(MEETING_RESOURCES)).toBe(true)
  })

  it('builds one scope key per kind, refusing parts that would make keys collide', () => {
    expect(snapshotKeys.project('p-web')).toBe('p-web')
    expect(snapshotKeys.past('p-web')).toBe(`p-web|${LATEST_PAGE}`)
    expect(snapshotKeys.past('p-web', '2026-11-10T00:00:00.000Z')).toBe('p-web|2026-11-10T00:00:00.000Z')
    expect(snapshotKeys.minutes('mtg-web-review', '2026-12-03')).toBe('mtg-web-review|2026-12-03')
    expect(snapshotKeys.revision('mm-1', 2)).toBe('mm-1|2')
    expect(snapshotKeys.standup('mtg-web-standup')).toBe('mtg-web-standup|today')
    expect(snapshotKeys.standup('mtg-web-standup', '2026-12-09')).toBe('mtg-web-standup|2026-12-09')
    expect(() => snapshotKeys.minutes('mtg|x', '2026-12-03')).toThrow(TypeError)
    expect(() => snapshotKeys.project('')).toThrow(TypeError)
    expect(() => snapshotKeys.meeting(null)).toThrow(TypeError)
  })
})

describe('meeting snapshots: attachments are kept as metadata only', () => {
  it('drops links and previews, and nothing can be deleted', () => {
    expect(attachmentMetadata(file())).toEqual({
      id: 'ma-1',
      meetingId: 'mtg-web-review',
      name: 'Demo notes.pdf',
      extension: 'pdf',
      contentType: 'application/pdf',
      size: 120_000,
      uploadedById: 'u-4',
      createdAt: '2026-12-03T14:00:00.000Z',
      category: 'file',
      occurrenceDate: null,
      url: null,
      downloadUrl: null,
      preview: null,
      canDelete: false,
    })
  })

  it('strips the files of every answer that lists them, leaving the rest as the server sent it', () => {
    const attachments = forKeeping(MEETING_RESOURCES.ATTACHMENTS, { meetingId: 'mtg-web-review', canUpload: true, attachments: [file()] })
    expect(attachments.canUpload).toBe(false) // nothing is attached from the phone's copy (the screens hide it offline too)
    expect(attachments.attachments[0]).toMatchObject({ url: null, downloadUrl: null, canDelete: false })

    const overview = forKeeping(MEETING_RESOURCES.MINUTES_OVERVIEW, {
      meetingId: 'mtg-web-review',
      dates: [{ date: '2026-12-03', minutes: null, files: [file({ category: 'minutes' })] }],
    })
    expect(overview.dates[0].files[0]).toMatchObject({ name: 'Demo notes.pdf', downloadUrl: null })

    const minutes = forKeeping(MEETING_RESOURCES.MINUTES, { id: 'mm-1', revision: 2, files: [file()] })
    expect(minutes).toMatchObject({ id: 'mm-1', revision: 2 })
    expect(minutes.files[0].url).toBeNull()

    const decisions = { items: [{ id: 'dec-1' }] }
    expect(forKeeping(MEETING_RESOURCES.DECISIONS, decisions)).toBe(decisions)
    expect(forKeeping(MEETING_RESOURCES.ATTACHMENTS, null)).toBeNull()
  })
})

describe('meeting snapshots: the Decision Log filtered on the phone', () => {
  const decision = (number, extra = {}) => ({
    id: `dec-${number}`,
    number,
    title: `Decision ${number}`,
    rationale: '',
    decidedOn: '2026-12-01',
    status: 'active',
    source: 'manual',
    meetingId: null,
    ...extra,
  })
  const kept = {
    projectId: 'p-web',
    canManage: true,
    truncated: false,
    items: [
      decision(4, { title: 'Use Stripe Connect for payouts', decidedOn: '2026-12-08', source: 'minutes', meetingId: 'mtg-web-review' }),
      decision(3, { title: 'Ship behind a flag', rationale: 'Safari café tests failed', status: 'reversed', decidedOn: '2026-12-05' }),
      decision(2, { title: 'Keep weekly releases', status: 'superseded', decidedOn: '2026-12-03', meetingId: 'mtg-web-review' }),
      decision(1, { title: 'Use Stripe', decidedOn: '2026-11-26' }),
    ],
  }
  const numbers = (filters) => filterDecisions(kept, filters).items.map((item) => item.number)

  it('answers with no filters as the server did, but never offers changes offline', () => {
    expect(filterDecisions(kept)).toEqual({
      projectId: 'p-web',
      items: kept.items.map((item) => ({ ...item, canEdit: false })),
      total: 4,
      truncated: false,
      canManage: false,
    })
    // Each decision says it can't be edited; the copy kept is left as it was.
    kept.items[0].canEdit = true
    expect(filterDecisions(kept).items[0].canEdit).toBe(false)
    expect(kept.items[0].canEdit).toBe(true)
  })

  it('searches what was decided and why, ignoring case and accents', () => {
    expect(numbers({ q: 'stripe' })).toEqual([4, 1])
    expect(numbers({ q: '  CAFE ' })).toEqual([3])
    expect(numbers({ q: 'nothing like this' })).toEqual([])
  })

  it('filters by status (one or several), source, meeting and decision date', () => {
    expect(numbers({ status: 'reversed' })).toEqual([3])
    expect(numbers({ status: 'active,superseded' })).toEqual([4, 2, 1])
    expect(numbers({ status: ['superseded', 'reversed'] })).toEqual([3, 2])
    expect(numbers({ source: 'minutes' })).toEqual([4])
    expect(numbers({ meetingId: 'mtg-web-review' })).toEqual([4, 2])
    expect(numbers({ from: '2026-12-03' })).toEqual([4, 3, 2])
    expect(numbers({ to: '2026-12-03' })).toEqual([2, 1])
    expect(numbers({ from: '2026-12-03', to: '2026-12-05', status: 'reversed' })).toEqual([3])
  })

  it('allows a search of up to 200 characters, trimmed first, as the server does', () => {
    expect(DECISION_QUERY_MAX).toBe(200)
    const atLimit = 'stripe'.padEnd(DECISION_QUERY_MAX, 'x')
    expect(atLimit).toHaveLength(200)
    expect(numbers({ q: atLimit })).toEqual([])
    // Spaces around it don't count: still 200 once trimmed.
    expect(numbers({ q: `   ${atLimit}   ` })).toEqual([])
    expect(numbers({ q: `  ${'x'.repeat(DECISION_QUERY_MAX - 1)}  ` })).toEqual([])
  })

  it('refuses a search over 200 characters with the server’s message', () => {
    const over = () => filterDecisions(kept, { q: 'x'.repeat(DECISION_QUERY_MAX + 1) })
    expect(over).toThrow(DecisionFilterError)
    expect(over).toThrow('Search for at most 200 characters.')
    try {
      over()
    } catch (error) {
      expect(error).toMatchObject({ status: 400, code: 'validation_failed', errors: { q: 'Search for at most 200 characters.' } })
    }
  })

  it('refuses the other filters the server would refuse, with its messages', () => {
    const errorsOf = (filters) => {
      try {
        filterDecisions(kept, filters)
        return null
      } catch (error) {
        expect(error).toBeInstanceOf(DecisionFilterError)
        return error.errors
      }
    }
    expect(errorsOf({ status: 'deleted' })).toEqual({ status: 'Choose active, superseded, reversed or withdrawn.' })
    expect(errorsOf({ status: 'active,deleted' })).toEqual({ status: 'Choose active, superseded, reversed or withdrawn.' })
    expect(errorsOf({ source: 'email' })).toEqual({ source: 'Choose manual or minutes.' })
    expect(errorsOf({ from: 'last week' })).toEqual({ from: 'Use a date like 2026-12-09.' })
    expect(errorsOf({ to: '2026-02-30' })).toEqual({ to: 'Use a date like 2026-12-09.' })
    expect(errorsOf({ from: '2026-12-05', to: '2026-12-01' })).toEqual({ to: 'The end date can’t be before the start date.' })
    expect(errorsOf({ q: 'x'.repeat(201), source: 'email' })).toEqual({
      q: 'Search for at most 200 characters.',
      source: 'Choose manual or minutes.',
    })
    expect(errorsOf({ status: ' , ', from: ' ', to: '' })).toBeNull() // blank filters are no filters
  })

  it('says when the kept log was cut short, and answers nothing kept with an empty log', () => {
    expect(filterDecisions({ ...kept, truncated: true }, { q: 'stripe' })).toMatchObject({ total: 2, truncated: true })
    expect(filterDecisions(null)).toEqual({ projectId: null, items: [], total: 0, truncated: false, canManage: false })
  })
})

describe('meeting snapshots: occurrences worked out from the kept meetings', () => {
  // Weekdays 9:30 in Manila (01:30 UTC) from Mon Nov 2; Thursdays 14:00 in Berlin (13:00 UTC) from Nov 5;
  // a one-off on Dec 18; and a cancelled weekly one.
  const standup = { id: 'mtg-standup', projectId: 'p-web', title: 'Daily standup', startsAt: '2026-11-02T01:30:00.000Z', timeZone: 'Asia/Manila', repeat: 'weekdays', durationMinutes: 15, cancelledAt: null, occurrences: ['stale'] }
  const review = { id: 'mtg-review', projectId: 'p-web', title: 'Sprint review prep', startsAt: '2026-11-05T13:00:00.000Z', timeZone: 'Europe/Berlin', repeat: 'weekly', durationMinutes: 45, cancelledAt: null, occurrences: [] }
  const retro = { id: 'mtg-retro', projectId: 'p-web', title: 'Retro', startsAt: '2026-12-18T08:00:00.000Z', timeZone: 'UTC', repeat: 'none', durationMinutes: 60, cancelledAt: null, occurrences: [] }
  const gone = { id: 'mtg-gone', projectId: 'p-web', title: 'Old sync', startsAt: '2026-11-02T02:00:00.000Z', timeZone: 'UTC', repeat: 'weekly', durationMinutes: 30, cancelledAt: '2026-11-20T00:00:00.000Z', occurrences: [] }
  const kept = [retro, review, standup, gone]

  it('lists the meetings of a range as the server would, today’s occurrences worked out again', () => {
    // Mon Dec 14 to Thu Dec 17 (exclusive): 3 standups, no review (Thursday is the 17th), no retro.
    const shown = meetingsBetween(kept, new Date('2026-12-14T00:00:00Z'), new Date('2026-12-17T00:00:00Z'))
    expect(shown.map((meeting) => meeting.id)).toEqual(['mtg-standup'])
    expect(shown[0].occurrences).toEqual(['2026-12-14T01:30:00.000Z', '2026-12-15T01:30:00.000Z', '2026-12-16T01:30:00.000Z'])

    // Dec 14 to Dec 28: by first occurrence, then title; the cancelled one never.
    const twoWeeks = meetingsBetween(kept, new Date('2026-12-14T00:00:00Z'), new Date('2026-12-28T00:00:00Z'))
    expect(twoWeeks.map((meeting) => meeting.id)).toEqual(['mtg-standup', 'mtg-review', 'mtg-retro'])
    expect(twoWeeks[1].occurrences).toEqual(['2026-12-17T13:00:00.000Z', '2026-12-24T13:00:00.000Z'])
    expect(twoWeeks[2].occurrences).toEqual(['2026-12-18T08:00:00.000Z'])
    expect(twoWeeks.some((meeting) => meeting.id === 'mtg-gone')).toBe(false)
    // The kept meetings themselves are left as they were.
    expect(standup.occurrences).toEqual(['stale'])
  })

  it('keeps a meeting that is still going on at the start of the range, as the server does', () => {
    const shown = meetingsBetween([standup], new Date('2026-12-14T01:40:00Z'), new Date('2026-12-15T00:00:00Z'))
    expect(shown[0].occurrences).toEqual(['2026-12-14T01:30:00.000Z'])
    expect(meetingsBetween(null, new Date(), new Date())).toEqual([])
  })

  it('cuts a wider answer of the server to the range, without working anything out', () => {
    const answer = [
      { ...review, occurrences: ['2026-12-17T13:00:00.000Z', '2026-12-31T13:00:00.000Z'] },
      { ...retro, occurrences: ['2027-01-20T08:00:00.000Z'] },
      { ...standup, occurrences: ['2026-12-14T01:30:00.000Z'] },
    ]
    const shown = meetingsWithin(answer, new Date('2026-12-14T00:00:00Z'), new Date('2026-12-28T00:00:00Z'))
    expect(shown.map((meeting) => [meeting.id, meeting.occurrences])).toEqual([
      ['mtg-standup', ['2026-12-14T01:30:00.000Z']],
      ['mtg-review', ['2026-12-17T13:00:00.000Z']],
    ])
    expect(meetingsWithin(undefined, new Date(), new Date())).toEqual([])
  })

  it('answers a meeting opened on its own with its next 14 days from now, none when cancelled', () => {
    const now = new Date('2026-12-14T12:00:00Z')
    expect(meetingAsOf(review, now).occurrences).toEqual(['2026-12-17T13:00:00.000Z', '2026-12-24T13:00:00.000Z'])
    expect(meetingAsOf(retro, now).occurrences).toEqual(['2026-12-18T08:00:00.000Z'])
    expect(meetingAsOf(gone, now)).toMatchObject({ id: 'mtg-gone', occurrences: [] })
  })
})

describe('meeting snapshots: how long a kept answer may be shown', () => {
  const now = Date.parse('2026-12-11T09:00:00.000Z')

  it('shows a copy for the 7 days of offline access after it was kept, never after', () => {
    expect(SNAPSHOT_MAX_AGE_MS).toBe(7 * 24 * 60 * 60 * 1000)
    expect(isSnapshotCurrent('2026-12-11T08:59:00.000Z', now)).toBe(true)
    expect(isSnapshotCurrent('2026-12-04T09:00:01.000Z', now)).toBe(true) // 6 days 23:59:59
    expect(isSnapshotCurrent('2026-12-04T09:00:00.000Z', now)).toBe(false) // exactly 7 days
    expect(isSnapshotCurrent('2026-11-01T09:00:00.000Z', now)).toBe(false)
    expect(isSnapshotCurrent('2026-12-10T08:00:00.000Z', new Date(now))).toBe(true)
  })

  it('never shows a copy whose time is missing, unreadable, or ahead of the clock', () => {
    for (const cachedAt of [null, undefined, '', 'yesterday', '2026-12-10', '2026-12-10 08:00:00', 1765357200000, '2026-13-40T99:00:00.000Z']) {
      expect(isSnapshotCurrent(cachedAt, now)).toBe(false)
    }
    expect(isSnapshotCurrent('2026-12-11T09:04:00.000Z', now)).toBe(true) // within 5 minutes of the clock
    expect(isSnapshotCurrent('2026-12-11T09:10:00.000Z', now)).toBe(false) // the clock was set back
    expect(isSnapshotCurrent('2026-12-11T08:00:00.000Z', Number.NaN)).toBe(false)
  })

  it('tells a kept meeting from anything else', () => {
    const meeting = { id: 'mtg-1', projectId: 'p-web', startsAt: '2026-12-14T01:30:00.000Z' }
    expect(isMeetingRecord(meeting, 'mtg-1')).toBe(true)
    expect(isMeetingRecord(meeting, 'mtg-2')).toBe(false)
    for (const other of [null, [], 'mtg-1', { id: 'mtg-1' }, { ...meeting, projectId: null }, { ...meeting, startsAt: 5 }]) {
      expect(isMeetingRecord(other, 'mtg-1')).toBe(false)
    }
  })

  it('leaves malformed entries of a kept list out instead of failing', () => {
    const standup = { id: 'mtg-standup', projectId: 'p-web', title: 'Daily standup', startsAt: '2026-11-02T01:30:00.000Z', timeZone: 'Asia/Manila', repeat: 'weekdays', durationMinutes: 15, cancelledAt: null }
    const shown = meetingsBetween([null, 'x', { id: 7 }, standup], new Date('2026-12-14T00:00:00Z'), new Date('2026-12-15T00:00:00Z'))
    expect(shown.map((meeting) => meeting.id)).toEqual(['mtg-standup'])
  })
})

describe('meeting snapshots: a copy from the phone offers no changes', () => {
  it('turns every change flag off, at any depth, and leaves read flags and the rest as kept', () => {
    const minutes = {
      id: 'mm-1',
      canWrite: true,
      permissions: { canEdit: true, canPublish: true, canRevise: true, canArchive: true, canExportDraft: true },
      items: [{ id: 'i-1', status: 'open', canUpdate: true }],
      files: [{ id: 'f-1', canDelete: true }],
    }
    const standup = { canSubmit: true, canSeeAll: true, canViewCounts: true, updates: [{ userId: 'u-1', canEdit: true }] }
    expect(readOnlyCopy(minutes)).toEqual({
      id: 'mm-1',
      canWrite: false,
      permissions: { canEdit: false, canPublish: false, canRevise: false, canArchive: false, canExportDraft: false },
      items: [{ id: 'i-1', status: 'open', canUpdate: false }],
      files: [{ id: 'f-1', canDelete: false }],
    })
    expect(readOnlyCopy(standup)).toEqual({ canSubmit: false, canSeeAll: true, canViewCounts: true, updates: [{ userId: 'u-1', canEdit: false }] })
    // The copy kept is left as it was.
    expect(minutes.permissions.canEdit).toBe(true)
  })

  it('touches only boolean flags named can + a capital', () => {
    const answer = { canManage: 'yes', candidate: true, cancelled: true, canned: false, count: 3, note: null, tags: ['canEdit'] }
    expect(readOnlyCopy(answer)).toEqual(answer)
    expect(readOnlyCopy([{ canApply: true }, null, 7])).toEqual([{ canApply: false }, null, 7])
    expect(readOnlyCopy(null)).toBeNull()
    expect(readOnlyCopy('text')).toBe('text')
  })
})

describe('meeting snapshots: which projects are kept (Step 7)', () => {
  const projects = [{ id: 'p-web' }, { id: 'p-pay' }, { id: 'p-ops' }]
  const permissions = {
    'p-web': ['projects.view', 'meetings.view', 'meetings.manage'],
    'p-pay': ['projects.view', 'meetings.view'],
    'p-ops': ['projects.view'],
  }

  it('lists the projects the server gives meetings.view, and none when it gives it nowhere', () => {
    expect(meetingProjectIdsOf(projects, permissions)).toEqual(['p-web', 'p-pay'])
    expect(meetingProjectIdsOf(projects, { 'p-ops': ['projects.view'] })).toEqual([])
    expect(meetingProjectIdsOf([], {})).toEqual([]) // a real answer: no project at all
    // A project the answer no longer lists is left out, whatever permissions it had.
    expect(meetingProjectIdsOf([{ id: 'p-pay' }], permissions)).toEqual(['p-pay'])
  })

  it('never answers for what can’t be read: missing, null or malformed lists and permissions', () => {
    for (const [list, perms] of [
      [undefined, permissions],
      [null, permissions],
      [projects, undefined],
      [projects, null],
      [projects, ['meetings.view']],
      ['p-web', permissions],
      [[{ id: 'p-web' }, null], permissions],
      [[{ id: '' }], permissions],
      [[{ name: 'no id' }], permissions],
      [projects, { ...permissions, 'p-pay': 'meetings.view' }],
    ]) {
      expect(meetingProjectIdsOf(list, perms)).toBeNull()
    }
  })

  it('plans the projects to keep ahead of time, templates only where meetings.manage is given', () => {
    const state = { session: { user: { id: 'u-1' } }, projects, permissionsByProject: permissions }
    expect(prefetchPlanOf(state)).toEqual({
      userId: 'u-1',
      projects: [
        { id: 'p-web', manages: true },
        { id: 'p-pay', manages: false },
      ],
    })
    expect(prefetchPlanOf(null)).toBeNull()
    expect(prefetchPlanOf({ ...state, session: { user: null } })).toBeNull()
    expect(prefetchPlanOf({ ...state, permissionsByProject: null })).toBeNull()
  })

  it('keeps ahead of time only registered kinds, never a revision', () => {
    expect(PREFETCH_RESOURCES.every((name) => MEETING_SNAPSHOT_RESOURCES.includes(name))).toBe(true)
    expect(PREFETCH_RESOURCES).not.toContain('minutes_revision')
    expect(Object.isFrozen(PREFETCH_RESOURCES)).toBe(true)
  })

  it('picks the newest date the overview lists with minutes, never one without', () => {
    const overview = {
      dates: [
        { date: '2026-12-10', minutes: null },
        { date: '2026-11-26', minutes: { id: 'mm-1' } },
        { date: '2026-12-03', minutes: { id: 'mm-2' } },
        { date: 'not a date', minutes: { id: 'mm-3' } },
      ],
    }
    expect(newestMinutesDate(overview)).toBe('2026-12-03')
    expect(newestMinutesDate({ dates: [{ date: '2026-12-10', minutes: null }] })).toBeNull()
    expect(newestMinutesDate(null)).toBeNull()
  })
})
