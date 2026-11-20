import { describe, expect, it, vi } from 'vitest'

// The runner is given its local data access (withData); the app's own needs a browser.
vi.mock('./offlineSession.js', () => ({ withLocalData: vi.fn() }))

import { LocalDatabaseError, createLocalDatabase } from '@/offline/database.js'
import { createLocalRepository } from '@/offline/localRepository.js'
import { nodeSqliteAvailable, openNodeSqlite } from '@/offline/nodeSqliteDriver.js'
import { draftOperation, mergeChange } from '@/offline/taskChanges.js'
import { addBugTransition, draftBugOperation, mergeBugChange } from '@/offline/bugChanges.js'
import { resultOperations } from '@/offline/qaChanges.js'
import { ApiError } from '@/services/http.js'
import { createSyncRunner } from './offlineSync.js'

const sqlite = await nodeSqliteAvailable()
const T = '2026-11-18T09:00:00.000Z'

/**
 * A fake DevFlow API with the server's rules that matter here: Idempotency-Key (the same key
 * answers the first answer again, once a 2xx was given), If-Match on tasks and bugs (409
 * version_conflict with `current`), ids and keys made by the server.
 */
function fakeServer() {
  const records = new Map() // id -> record (tasks and bugs; bugs keyed by id, found by key)
  const answers = new Map() // Idempotency-Key -> answer
  const calls = []
  let number = 100
  let failNext = null // (call) => error | null
  const conflict = (current) => new ApiError('Changed meanwhile.', { status: 409, code: 'version_conflict', current })
  const checkVersion = (record, headers) => {
    const match = headers?.['If-Match']
    if (match !== undefined && match !== `"${record.version}"`) throw conflict({ ...record })
  }
  function handle(name, target, body, options, work) {
    const call = { name, target, body, headers: options?.headers ?? {} }
    calls.push(call)
    const key = call.headers['Idempotency-Key']
    const failure = failNext?.(call)
    if (failure?.before) throw failure.before
    if (key && answers.has(key)) return structuredClone(answers.get(key))
    const answer = work()
    if (key) answers.set(key, structuredClone(answer))
    if (failure?.after) throw failure.after // committed, but the answer is lost on the way
    return structuredClone(answer)
  }
  const services = {
    createTask: (projectId, body, options) => handle('createTask', projectId, body, options, () => {
      number += 1
      const task = { id: `t-${number}`, key: `WEB-${number}`, projectId, type: 'task', ...body, version: 0, updatedAt: T }
      records.set(task.id, task)
      return task
    }),
    updateTask: (id, body, options) => handle('updateTask', id, body, options, () => {
      const task = records.get(id)
      if (!task) throw new ApiError('Not found.', { status: 404, code: 'not_found' })
      checkVersion(task, options?.headers)
      Object.assign(task, body, { version: task.version + 1 })
      return { ...task }
    }),
    fetchTask: (id) => {
      calls.push({ name: 'fetchTask', target: id })
      return { ...records.get(id) }
    },
    createBug: (projectId, body, options) => handle('createBug', projectId, body, options, () => {
      number += 1
      const bug = { id: `t-${number}`, key: `WEB-${number}`, projectId, status: 'open', ...body, version: 0, updatedAt: T }
      records.set(bug.id, bug)
      return bug
    }),
    updateBug: (key, body, options) => handle('updateBug', key, body, options, () => {
      const bug = [...records.values()].find((r) => r.key === key)
      checkVersion(bug, options?.headers)
      Object.assign(bug, body, { version: bug.version + 1 })
      return { ...bug }
    }),
    transitionBug: (key, body, options) => handle('transitionBug', key, body, options, () => {
      const bug = [...records.values()].find((r) => r.key === key)
      checkVersion(bug, options?.headers)
      if (body.expectedStatus !== bug.status) throw conflict({ ...bug })
      const to = { triage: 'triaged', start: 'in_progress', submit_for_qa: 'ready_for_qa' }[body.action]
      Object.assign(bug, { status: to, version: bug.version + 1 })
      return { ...bug }
    }),
    fetchBug: (key) => {
      calls.push({ name: 'fetchBug', target: key })
      return { ...[...records.values()].find((r) => r.key === key) }
    },
    recordTestResult: (testCaseId, body, options) => handle('recordTestResult', testCaseId, body, options, () => {
      number += 1
      return { result: { id: `r-${number}`, testCaseId, projectId: 'p-web', status: body.status, bugTaskId: body.handoff?.taskId ?? null, executedAt: T }, bugTask: null }
    }),
  }
  return {
    services,
    records,
    calls,
    writes: () => calls.filter((call) => !call.name.startsWith('fetch')),
    failWhen: (fn) => (failNext = fn),
  }
}

function setUp({ failWrites = null } = {}) {
  const db = createLocalDatabase(() => openNodeSqlite())
  let ids = 0
  const local = createLocalRepository(db, { workspace: 'https://devflow.acme.com', userId: 'u-1' }, { now: () => T })
  const repo = failWrites ? new Proxy(local, { get: (target, name) => (name === 'recordStep' && failWrites() ? () => Promise.reject(new LocalDatabaseError('query_failed', 'disk full')) : target[name]) }) : local
  const server = fakeServer()
  let now = Date.parse(T)
  const runner = createSyncRunner({
    services: server.services,
    withData: (userId, work, isCurrent) => {
      if (!isCurrent()) return Promise.reject(Object.assign(new Error('signed out'), { code: 'signed_out' }))
      return work(repo)
    },
    now: () => now,
    random: () => 0,
  })
  const newId = () => `op-${++ids}`
  const save = (entity, entityId, decide) => local.changePendingOperation(entity, entityId, decide, { newId })
  const run = (args = {}) => runner.run({ userId: 'u-1', isCurrent: () => true, ...args })
  return { db, local, server, save, run, later: (ms) => (now += ms) }
}

const serverTask = (extra = {}) => ({
  id: 't-1', key: 'WEB-1', projectId: 'p-web', type: 'task', status: 'todo', title: 'Old', priority: 'medium',
  dueDate: null, version: 3, updatedAt: T, ...extra,
})

describe.skipIf(!sqlite)('sync: tasks', () => {
  it('creates a task saved offline exactly once, and notes its server id', async () => {
    const { local, server, save, run } = setUp()
    const draft = await save('task', 'local-aaa', () =>
      draftOperation({ projectId: 'p-web', reporterId: 'u-1', input: { title: 'Write docs', type: 'task', status: 'todo', priority: 'low' } }))

    expect(await run()).toMatchObject({ sent: 1, stopped: null })
    expect(server.writes()).toEqual([{
      name: 'createTask',
      target: 'p-web',
      body: { title: 'Write docs', type: 'task', status: 'todo', priority: 'low' },
      headers: { 'Idempotency-Key': draft.id, 'Recorded-At': T },
    }])
    expect(await local.pendingOperations()).toEqual([])
    expect(await local.serverIdOf('local-aaa')).toEqual({ entity: 'task', serverId: 't-101', serverKey: 'WEB-101' })
    expect(await local.get('tasks', 't-101')).toMatchObject({ key: 'WEB-101', version: 0 })
    // When changes last reached the server, kept on the phone (the Sync panel, after a restart too).
    expect(await local.getSyncState('changes_sent')).toMatchObject({ syncedAt: T })
  })

  it('retries a create whose answer was lost with the same request, and the server keeps one task', async () => {
    const { local, server, save, run, later } = setUp()
    await save('task', 'local-aaa', () => draftOperation({ projectId: 'p-web', reporterId: 'u-1', input: { title: 'Write docs', type: 'task', status: 'todo' } }))
    server.failWhen((call) => (call.name === 'createTask' && server.calls.length === 1 ? { after: new ApiError('No answer.', { status: 0 }) } : null))

    expect(await run()).toMatchObject({ sent: 0, failed: 1, stopped: 'offline' })
    const [waiting] = await local.pendingOperations()
    expect(waiting).toMatchObject({ status: 'failed_retryable', attempts: 1, nextAttemptAt: '2026-11-18T09:00:01.000Z' })
    expect(server.records.size).toBe(1) // the server did create it

    // Not due yet: an automatic run leaves it.
    expect(await run()).toMatchObject({ sent: 0 })
    later(1_000)
    expect(await run()).toMatchObject({ sent: 1 })
    const [first, second] = server.writes()
    expect(second.headers).toEqual(first.headers)
    expect(JSON.stringify(second.body)).toBe(JSON.stringify(first.body))
    expect(server.records.size).toBe(1)
    expect(await local.serverIdOf('local-aaa')).toMatchObject({ serverId: 't-101' })
  })

  it('sends field changes, then each status move one step at a time, chaining versions', async () => {
    const { local, server, save, run } = setUp()
    server.records.set('t-1', serverTask())
    await local.put('tasks', [serverTask()])
    await save('task', 't-1', (existing) => mergeChange(existing, serverTask(), { title: 'New', status: 'in_progress' }))
    await save('task', 't-1', (existing) => mergeChange(existing, serverTask(), { status: 'in_review' }))

    expect(await run()).toMatchObject({ sent: 1 })
    expect(server.writes().map(({ body, headers }) => [body, headers['If-Match'], headers['Idempotency-Key']])).toEqual([
      [{ title: 'New' }, '"3"', 'op-1'],
      [{ status: 'in_progress' }, '"4"', 'op-1:1'],
      [{ status: 'in_review' }, '"5"', 'op-1:2'],
    ])
    expect(server.records.get('t-1')).toMatchObject({ title: 'New', status: 'in_review', version: 6 })
    expect(await local.get('tasks', 't-1')).toMatchObject({ status: 'in_review', version: 6 })
    expect(await local.pendingOperations()).toEqual([])
  })

  it('goes on top of a newer version by itself when the server changed something else', async () => {
    const { local, server, save, run } = setUp()
    server.records.set('t-1', serverTask({ priority: 'high', version: 4 })) // someone changed the priority
    await save('task', 't-1', (existing) => mergeChange(existing, serverTask(), { title: 'New' }))

    expect(await run()).toMatchObject({ sent: 1, conflicts: 0 })
    expect(server.writes().map(({ headers }) => [headers['If-Match'], headers['Idempotency-Key']])).toEqual([
      ['"3"', 'op-1'],
      ['"4"', 'op-1:r1'],
    ])
    expect(server.records.get('t-1')).toMatchObject({ title: 'New', priority: 'high' })
    expect(await local.pendingOperations()).toEqual([])
  })

  it('stops at a real conflict: the change stays, with the server’s copy, and nothing is overwritten', async () => {
    const { local, server, save, run } = setUp()
    server.records.set('t-1', serverTask({ title: 'Theirs', version: 4 }))
    await save('task', 't-1', (existing) => mergeChange(existing, serverTask(), { title: 'Mine' }))

    expect(await run()).toMatchObject({ sent: 0, conflicts: 1 })
    const [op] = await local.pendingOperations()
    expect(op).toMatchObject({ status: 'conflict', payload: { changes: { title: 'Mine' } }, conflict: { title: 'Theirs', version: 4 } })
    expect(server.records.get('t-1').title).toBe('Theirs')
    // Not tried again until the person decides.
    expect(await run({ manual: true })).toMatchObject({ sent: 0 })
    expect(server.writes()).toHaveLength(1)
  })
})

describe.skipIf(!sqlite)('sync: bugs and QA', () => {
  const serverBug = (extra = {}) => ({ id: 't-9', key: 'WEB-9', projectId: 'p-web', status: 'open', title: 'Crash', severity: 'minor', version: 2, updatedAt: T, ...extra })

  it('checks a bug against the server, then sends its edit and each workflow step with its own key', async () => {
    const { local, server, save, run } = setUp()
    server.records.set('t-9', serverBug())
    await local.put('bugs', [serverBug()])
    await save('bug', 't-9', (existing) => mergeBugChange(existing, serverBug(), { severity: 'major' }))
    await save('bug', 't-9', (existing) => addBugTransition(existing, serverBug(), { id: 'step-1', action: 'triage', note: '', at: T }))

    expect(await run()).toMatchObject({ sent: 1 })
    expect(server.calls.map((call) => [call.name, call.body, call.headers?.['If-Match'], call.headers?.['Idempotency-Key']])).toEqual([
      ['fetchBug', undefined, undefined, undefined],
      ['updateBug', { severity: 'major' }, '"2"', 'op-1'],
      ['transitionBug', { action: 'triage', expectedStatus: 'open', note: '' }, '"3"', 'step-1'],
    ])
    expect(await local.get('bugs', 't-9')).toMatchObject({ status: 'triaged', severity: 'major', version: 4 })
  })

  it('sends a failed result’s bug first, then the result linked to the bug’s server id', async () => {
    const { local, server, run } = setUp()
    const testCase = { id: 'tc-1', key: 'TC-1', title: 'Checkout', projectId: 'p-web', steps: [{ action: 'Pay', expected: 'Paid' }], updatedAt: T }
    const { bug, result } = resultOperations({
      testCase, previous: null, userId: 'u-1', resultId: 'local-r1', bugId: 'local-b1', recordedAt: T,
      input: { status: 'failed', notes: 'Error 500', links: [], handoff: { type: 'create', title: 'Checkout fails', priority: 'high' } },
    })
    await local.changePendingOperations([
      { entity: 'bug', entityId: 'local-b1', decide: () => bug },
      { entity: 'test_result', entityId: 'local-r1', decide: () => result },
    ], { newId: (() => { let n = 0; return () => `op-${++n}` })() })

    expect(await run()).toMatchObject({ sent: 2 })
    const [createBug, record] = server.writes()
    expect(createBug).toMatchObject({ name: 'createBug', body: { title: 'Checkout fails', relatedTaskId: null } })
    expect(createBug.body).not.toHaveProperty('source')
    expect(record).toMatchObject({
      name: 'recordTestResult',
      target: 'tc-1',
      body: { status: 'failed', handoff: { type: 'link', taskId: 't-101', reopen: false }, expectedTestCaseUpdatedAt: T },
      headers: { 'Idempotency-Key': 'op-2' },
    })
    expect(await local.pendingOperations()).toEqual([])
    expect(await local.get('test_results', 'r-102')).toMatchObject({ bugTaskId: 't-101' })
  })

  it('never sends a result whose bug report couldn’t be sent: it waits, blocked', async () => {
    const { local, server, save, run } = setUp()
    await save('bug', 'local-b1', () => draftBugOperation({ projectId: 'p-web', reporterId: 'u-1', input: { title: 'Crash', severity: 'minor', priority: 'low' } }))
    await save('test_result', 'local-r1', () => ({
      operation: 'create',
      payload: { projectId: 'p-web', testCaseId: 'tc-1', input: { status: 'failed', notes: 'x', links: [], handoff: { type: 'link', taskId: 'local-b1', reopen: false } }, base: {}, dependsOn: [] },
    }))
    server.failWhen((call) => (call.name === 'createBug' ? { before: new ApiError('Reporting bugs is turned off for you.', { status: 403, code: 'restricted' }) } : null))

    expect(await run()).toMatchObject({ sent: 0, blocked: 2 })
    const ops = await local.pendingOperations()
    expect(ops.map((op) => [op.entityId, op.status, op.lastErrorCode])).toEqual([
      ['local-b1', 'blocked_authorization', 'restricted'],
      ['local-r1', 'blocked_dependency', null],
    ])
    expect(server.writes().map((call) => call.name)).toEqual(['createBug'])
  })

  it('marks a result whose test case changed as a conflict', async () => {
    const { local, server, save, run } = setUp()
    await save('test_result', 'local-r1', () => ({
      operation: 'create',
      payload: { projectId: 'p-web', testCaseId: 'tc-1', input: { status: 'passed', notes: '', links: [], handoff: null }, base: { testCaseUpdatedAt: T }, dependsOn: [] },
    }))
    server.failWhen(() => ({ before: new ApiError('Edited.', { status: 409, code: 'version_conflict', current: { id: 'tc-1', title: 'New steps' } }) }))
    expect(await run()).toMatchObject({ conflicts: 1 })
    expect((await local.pendingOperations())[0]).toMatchObject({ status: 'conflict', conflict: { title: 'New steps' } })
  })
})

describe.skipIf(!sqlite)('sync: safety', () => {
  const draft = (save, id) => save('task', id, () => draftOperation({ projectId: 'p-web', reporterId: 'u-1', input: { title: `Task ${id}`, type: 'task', status: 'todo' } }))

  it('sends nothing the person may no longer do, and keeps it', async () => {
    const { local, server, save, run } = setUp()
    await draft(save, 'local-a')
    expect(await run({ denial: () => 'You no longer have access to this project.' })).toMatchObject({ sent: 0, blocked: 1 })
    expect(server.calls).toEqual([])
    expect((await local.pendingOperations())[0]).toMatchObject({ status: 'blocked_authorization', lastError: 'You no longer have access to this project.' })
  })

  it('stops as soon as someone else is signed in, before any request', async () => {
    const { server, save, run } = setUp()
    await draft(save, 'local-a')
    await draft(save, 'local-b')
    let checks = 0
    const summary = await run({ isCurrent: () => (checks += 1) < 6 })
    expect(summary.stopped).toBe('signed_out')
    expect(server.writes().length).toBeLessThan(2)
  })

  it('stops on no answer or 503, keeps the rest for later, and backs off', async () => {
    const { local, server, save, run } = setUp()
    await draft(save, 'local-a')
    await draft(save, 'local-b')
    server.failWhen(() => ({ before: new ApiError('Busy.', { status: 503, retryAfter: 30 }) }))
    expect(await run()).toMatchObject({ sent: 0, failed: 1, stopped: 'offline' })
    const [a, b] = await local.pendingOperations()
    expect(a).toMatchObject({ status: 'failed_retryable', nextAttemptAt: '2026-11-18T09:00:30.000Z' }) // Retry-After
    expect(b).toMatchObject({ status: 'pending', attempts: 0 })
    expect(server.writes()).toHaveLength(1)
  })

  it('stops when the sign-in ended (401), leaving the change waiting', async () => {
    const { local, server, save, run } = setUp()
    await draft(save, 'local-a')
    server.failWhen(() => ({ before: new ApiError('Signed out.', { status: 401 }) }))
    expect(await run()).toMatchObject({ stopped: 'session' })
    expect((await local.pendingOperations())[0]).toMatchObject({ status: 'pending' })
  })

  it('picks up after the app stopped mid-send: the same request again, answered once', async () => {
    let failing = true
    const { local, db, server, save, run } = setUp({ failWrites: () => failing })
    await draft(save, 'local-a')
    expect(await run()).toMatchObject({ stopped: 'local' }) // the answer couldn't be kept on the phone
    expect((await local.pendingOperations())[0]).toMatchObject({ status: 'pending' }) // put back when the run stopped
    failing = false
    await db.run("UPDATE pending_operations SET status = 'syncing'") // as left by the stopped app
    expect(await run()).toMatchObject({ sent: 1 })
    const [first, again] = server.writes()
    expect(again.headers['Idempotency-Key']).toBe(first.headers['Idempotency-Key'])
    expect(server.records.size).toBe(1)
  })

  it('a permanent refusal stays, marked, and the next change still goes', async () => {
    const { local, server, save, run } = setUp()
    await draft(save, 'local-a')
    await draft(save, 'local-b')
    server.failWhen((call) => (call.body.title === 'Task local-a'
      ? { before: new ApiError('Use a valid due date.', { status: 400, code: 'validation_failed', errors: { dueDate: 'Not in the past.' } }) }
      : null))
    expect(await run()).toMatchObject({ sent: 1, failed: 1 })
    const [kept] = await local.pendingOperations()
    expect(kept).toMatchObject({ entityId: 'local-a', status: 'failed_permanent', lastError: 'Use a valid due date. Not in the past.' })
  })

  it('skips a step the server already reached (someone made the same move) instead of sending it again', async () => {
    const { local, server, save, run } = setUp()
    server.records.set('t-1', serverTask({ status: 'in_review', title: 'Old', version: 5 }))
    await save('task', 't-1', (existing) => mergeChange(existing, serverTask(), { title: 'New', status: 'in_progress' }))
    await save('task', 't-1', (existing) => mergeChange(existing, serverTask(), { status: 'in_review' }))
    expect(await run()).toMatchObject({ sent: 1, conflicts: 0 })
    // The title went on top of version 5 (a rebase); no status move was sent.
    expect(server.writes().map(({ body, headers }) => [body, headers['If-Match']])).toEqual([
      [{ title: 'New' }, '"3"'],
      [{ title: 'New' }, '"5"'],
    ])
    expect(await local.pendingOperations()).toEqual([])
  })

  it('never holds a result back because an earlier result of its case was discarded', async () => {
    const { local, server, save, run } = setUp()
    await save('test_result', 'local-r2', () => ({
      operation: 'create',
      payload: { projectId: 'p-web', testCaseId: 'tc-1', input: { status: 'passed', notes: '', links: [], handoff: null }, base: { previousResultId: 'local-r1' }, dependsOn: [] },
    }))
    expect(await run()).toMatchObject({ sent: 1 })
    expect(server.writes()).toHaveLength(1)
    expect(await local.pendingOperations()).toEqual([])
  })

  it('a 500 is this change’s: it backs off, and the next change still goes', async () => {
    const { local, server, save, run } = setUp()
    await draft(save, 'local-a')
    await draft(save, 'local-b')
    server.failWhen((call) => (call.body.title === 'Task local-a' ? { before: new ApiError('Oops.', { status: 500, code: 'server_error' }) } : null))
    expect(await run()).toMatchObject({ sent: 1, failed: 1, stopped: null })
    expect((await local.pendingOperations())[0]).toMatchObject({ entityId: 'local-a', status: 'failed_retryable' })
  })

})
