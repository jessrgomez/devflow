import { beforeEach, describe, expect, it } from 'vitest'
import { CAPTURED_AT, capturedResponses } from './mockData.js'
import { demoPersonas, handleDemoRequest, resetDemoData, setUpForTests, switchPersona } from './mockServer.js'
import { DEMO_EMAIL, DEMO_PASSWORD } from './demoMode.js'

const at = Date.parse(CAPTURED_AT) // no time shift: answers must equal the captured ones
const get = (path) => handleDemoRequest('GET', path)
const send = (method, path, body) => handleDemoRequest(method, path, { body })

async function outcome(path) {
  try {
    const body = await get(path)
    return { status: body === null ? 204 : 200, body }
  } catch (error) {
    return { status: error.status, detail: error.message }
  }
}

describe('DevFlow Demo server', () => {
  beforeEach(() => setUpForTests({ now: at }))

  it('answers every captured request like the API did, for each demo person', async () => {
    const mismatches = []
    for (const persona of capturedResponses()) {
      switchPersona(persona.userId)
      for (const [path, captured] of Object.entries(persona.responses)) {
        const actual = await outcome(path)
        const expected = captured.status === 200 || captured.status === 204
          ? { status: captured.status, body: captured.status === 204 ? null : captured.body }
          : { status: captured.status, detail: captured.body?.detail }
        const same = actual.status === expected.status
          && (expected.body === undefined || JSON.stringify(actual.body) === JSON.stringify(expected.body))
        if (!same) mismatches.push(`${persona.email.split('@')[0]} GET ${path}: ${expected.status} → ${actual.status}`)
      }
    }
    expect(mismatches).toEqual([])
  })

  it('signs in with the demo account only, and needs a sign-in for everything else', async () => {
    await expect(get('/projects')).rejects.toMatchObject({ status: 401 })
    expect(await get('/auth/session')).toMatchObject({ authenticated: false })
    await expect(send('POST', '/auth/login', { email: DEMO_EMAIL, password: 'wrong' })).rejects.toMatchObject({ status: 401 })
    const session = await send('POST', '/auth/login', { email: DEMO_EMAIL, password: DEMO_PASSWORD })
    expect(session).toMatchObject({ authenticated: true, user: { role: 'admin' } })
    await send('POST', '/auth/logout')
    expect(await get('/auth/session')).toMatchObject({ authenticated: false })
  })

  it('keeps a new task everywhere it shows: the board, My Tasks, the dashboard counts and search', async () => {
    const [admin] = demoPersonas()
    switchPersona(admin.userId)
    const before = (await get('/projects/stats')).find((s) => s.projectId === 'p-web')
    await expect(send('POST', '/projects/p-web/tasks', { title: '' })).rejects.toMatchObject({ status: 400, errors: { title: 'Enter a title.' } })
    const task = await send('POST', '/projects/p-web/tasks', { title: 'Fix mobile navigation', type: 'task', status: 'todo', priority: 'high', assigneeId: admin.userId })
    expect(task.key).toBe('WEB-153')
    expect((await get('/projects/p-web/tasks')).map((t) => t.id)).toContain(task.id)
    expect((await get(`/tasks?assigneeId=${admin.userId}`)).map((t) => t.id)).toContain(task.id)
    expect((await get('/projects/stats')).find((s) => s.projectId === 'p-web')).toMatchObject({ totalCount: before.totalCount + 1, openCount: before.openCount + 1 })
    expect((await get('/search?q=mobile%20navigation&limit=5')).results[0]).toMatchObject({ type: 'task', key: 'WEB-153' })
    const moved = await send('PATCH', `/tasks/${task.id}`, { status: 'in_progress' })
    expect(moved).toMatchObject({ status: 'in_progress', version: 1 })
    expect((await get('/projects/p-web/activity?limit=1'))[0]).toMatchObject({ target: 'WEB-153', detail: 'to In progress' })
  })

  it('moves a bug through its workflow with the same rules, and counts it', async () => {
    switchPersona(demoPersonas()[0].userId)
    const bug = await send('POST', '/projects/p-web/bugs', { title: 'Login button stays disabled', severity: 'major', priority: 'high' })
    expect(bug).toMatchObject({ status: 'open', boardStatus: 'todo', availableActions: ['triage'] })
    const triaged = await send('POST', `/bugs/${bug.key}/transitions`, { action: 'triage' })
    expect(triaged.status).toBe('triaged')
    await expect(send('POST', `/bugs/${bug.key}/transitions`, { action: 'start' })).rejects.toMatchObject({ status: 400 })
    await expect(send('POST', `/bugs/${bug.key}/transitions`, { action: 'close' })).rejects.toMatchObject({ status: 409 })
    const list = await get('/bugs?projectId=p-web&sort=newest&page=0&size=20')
    expect(list.items[0].key).toBe(bug.key)
    expect(list.counts.open).toBe(3)
    expect((await get(`/bugs/${bug.key}/history`)).map((e) => e.toStatus)).toEqual(['open', 'triaged'])
  })

  it('records a failed test with a new bug, and the QA summary follows', async () => {
    switchPersona(demoPersonas()[0].userId)
    const before = await get('/projects/p-web/qa/summary')
    const tc = (await get('/projects/p-web/test-cases')).find((c) => !c.taskId) ?? (await get('/projects/p-web/test-cases'))[0]
    const { result, bugTask } = await send('POST', `/test-cases/${tc.id}/results`, {
      status: 'failed', notes: 'Fails on a 360 px screen.', handoff: { type: 'create', title: 'Cards overlap on small screens', priority: 'medium', assigneeId: null },
    })
    expect(result).toMatchObject({ status: 'failed', bugTaskId: bugTask.id })
    expect(bugTask.type).toBe('bug')
    const after = await get('/projects/p-web/qa/summary')
    expect(after.passed + after.failed + after.blocked + after.notRun).toBe(before.passed + before.failed + before.blocked + before.notRun)
  })

  it('shows each role what the API showed it: a viewer can’t change anything', async () => {
    const viewer = demoPersonas().find((p) => p.label === 'Viewer')
    switchPersona(viewer.userId)
    await expect(send('POST', '/projects/p-web/tasks', { title: 'Not allowed' })).rejects.toMatchObject({ status: 403 })
    await expect(get('/admin/settings')).rejects.toMatchObject({ status: 403 })
  })

  it('schedules meetings and announces calls like the API: one call every 3 minutes, viewers may start one', async () => {
    const member = demoPersonas().find((p) => p.label === 'Member')
    switchPersona(member.userId)
    await expect(send('POST', '/projects/p-web/meetings', { title: 'Hi' })).rejects.toMatchObject({
      status: 400,
      errors: { title: 'Use at least 3 characters.', startsAt: 'Choose a date and time.' },
    })
    const startsAt = new Date(at + 2 * 24 * 60 * 60 * 1000).toISOString()
    const meeting = await send('POST', '/projects/p-web/meetings', {
      title: 'Bug bash', agenda: '', startsAt, timeZone: 'UTC', durationMinutes: 30, repeat: 'none', allMembers: true,
      attendeeIds: [], url: null,
    })
    expect(meeting).toMatchObject({ title: 'Bug bash', joinUrl: 'https://meet.google.com/abc-defg-hij', occurrences: [startsAt] })
    expect((await get('/projects/p-web/meetings')).map((m) => m.id)).toContain(meeting.id)

    const call = await send('POST', '/projects/p-web/calls')
    expect(call).toMatchObject({ startedBy: member.userId, url: 'https://meet.google.com/abc-defg-hij' })
    const lastMessage = (await get('/channels/c-web-general/messages')).messages.at(-1)
    expect(lastMessage).toMatchObject({ kind: 'system', body: 'Alex Rivera started a call.', linkUrl: call.url })
    switchPersona(demoPersonas().find((p) => p.label === 'Viewer').userId)
    await expect(send('POST', '/projects/p-web/calls')).rejects.toMatchObject({ status: 429, code: 'rate_limited' })
    await expect(send('POST', '/projects/p-web/meetings', { title: 'Not allowed' })).rejects.toMatchObject({ status: 403 })
    await expect(send('POST', '/projects/p-fld/calls')).rejects.toMatchObject({ status: 409 }) // no call link

    await send('POST', `/meetings/${meeting.id}/cancel`).catch((error) => expect(error.status).toBe(403))
    switchPersona(member.userId)
    expect((await send('POST', `/meetings/${meeting.id}/cancel`)).cancelledAt).toBeTruthy()
    expect((await get('/projects/p-web/meetings')).map((m) => m.id)).not.toContain(meeting.id)
  })

  it('keeps a meeting’s agenda like the API: in order, checked, and only for those who schedule meetings', async () => {
    const member = demoPersonas().find((p) => p.label === 'Member')
    switchPersona(member.userId)
    const review = await get('/meetings/mtg-web-review')
    expect(review.agendaItems.map((item) => item.title)).toEqual([
      'Review the previous sprint', 'Discuss pending tasks', 'Assign development tasks', 'Review blockers',
    ])
    await expect(send('PATCH', '/meetings/mtg-web-review', { agendaItems: [{ title: ' ', durationMinutes: 0 }, { title: 'Ok', durationMinutes: 2.5 }] }))
      .rejects.toMatchObject({
        status: 400,
        errors: {
          'agendaItems.0.title': 'Enter a title for this item.',
          'agendaItems.0.durationMinutes': 'Use between 1 and 480 minutes.',
          'agendaItems.1.durationMinutes': 'Enter whole minutes, like 10.',
        },
      })
    const reordered = [...review.agendaItems].reverse()
    const saved = await send('PATCH', '/meetings/mtg-web-review', { agendaItems: reordered })
    expect(saved.agendaItems).toEqual(reordered)
    expect(saved.version).toBe(review.version + 1)
    expect((await get('/meetings/mtg-web-review')).agendaItems).toEqual(reordered)
    expect((await send('PATCH', '/meetings/mtg-web-review', { title: 'Sprint review' })).agendaItems).toEqual(reordered)

    const startsAt = new Date(at + 2 * 24 * 60 * 60 * 1000).toISOString()
    const planning = await send('POST', '/projects/p-web/meetings', {
      title: 'Sprint planning', agenda: '', startsAt, timeZone: 'UTC', durationMinutes: 60, repeat: 'none', allMembers: true,
      attendeeIds: [], url: null, agendaItems: [{ title: ' Review blockers ', description: '', durationMinutes: null }],
    })
    expect(planning.agendaItems).toEqual([{ title: 'Review blockers', description: '', durationMinutes: null }])
    const noAgenda = await send('POST', '/projects/p-web/meetings', {
      title: 'Retro', agenda: '', startsAt, timeZone: 'UTC', durationMinutes: 30, repeat: 'none', allMembers: true,
      attendeeIds: [], url: null, agendaItems: null,
    })
    expect(noAgenda.agendaItems).toEqual([])
    await expect(send('POST', '/projects/p-web/meetings', { title: 'Retro', agendaItems: 'Review' }))
      .rejects.toMatchObject({ status: 400, code: 'invalid_request' })
    await expect(send('PATCH', `/meetings/${planning.id}`, { agendaItems: Array.from({ length: 21 }, () => ({ title: '' })) }))
      .rejects.toMatchObject({ status: 400, errors: { agendaItems: 'An agenda can have up to 20 items.' } })
    await expect(send('PATCH', `/meetings/${planning.id}`, {
      agendaItems: [{ title: 't'.repeat(121), description: 'd'.repeat(1001), durationMinutes: -5 }, { title: 'Big', durationMinutes: 3000000000 }, { title: 'Text', durationMinutes: '10' }],
    })).rejects.toMatchObject({
      errors: {
        'agendaItems.0.title': 'Keep the title under 120 characters.',
        'agendaItems.0.description': 'Keep the details under 1000 characters.',
        'agendaItems.0.durationMinutes': 'Use between 1 and 480 minutes.',
        'agendaItems.1.durationMinutes': 'Use between 1 and 480 minutes.',
        'agendaItems.2.durationMinutes': 'Enter whole minutes, like 10.',
      },
    })

    switchPersona(demoPersonas().find((p) => p.label === 'Viewer').userId)
    expect((await get('/meetings/mtg-web-review')).agendaItems).toEqual(reordered)
    await expect(send('PATCH', '/meetings/mtg-web-review', { agendaItems: [] })).rejects.toMatchObject({ status: 403 })
  })

  it('posts chat messages with mentions, and resets to the starting data', async () => {
    switchPersona(demoPersonas()[0].userId)
    const message = await send('POST', '/channels/c-web-general/messages', { body: 'Thanks @Alex Rivera!' })
    expect(message.mentionIds).toEqual(['u-1'])
    expect((await get('/channels/c-web-general/messages')).messages.at(-1).id).toBe(message.id)
    resetDemoData()
    expect((await get('/channels/c-web-general/messages')).messages.map((m) => m.id)).not.toContain(message.id)
  })
})
