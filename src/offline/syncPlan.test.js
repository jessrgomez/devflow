import { describe, expect, it } from 'vitest'
import { ApiError } from '@/services/http.js'
import { LocalDatabaseError } from './database.js'
import {
  MAX_ATTEMPTS,
  buildRequest,
  classifyFailure,
  conflictRows,
  conflictingFields,
  localRefs,
  nextAttemptAt,
  planSteps,
  recordSyncState,
  resolvedChange,
  rewriteRefs,
  statusMoves,
  syncOrder,
} from './syncPlan.js'

const taskUpdate = (changes, original, extra = {}) => ({
  id: 'op-1', entity: 'task', entityId: 't-1', operation: 'update', payload: { changes, original }, baseVersion: 3,
  progress: {}, updatedAt: '2026-11-18T09:00:00.000Z', ...extra,
})
const bugUpdate = (payload) => ({ id: 'op-2', entity: 'bug', entityId: 't-9', operation: 'update', payload, progress: {} })
const result = (id, handoffTaskId, previousResultId = null) => ({
  id: `op-${id}`,
  entity: 'test_result',
  entityId: id,
  operation: 'create',
  payload: {
    testCaseId: 'tc-1',
    input: { status: 'failed', notes: 'x', links: [], handoff: handoffTaskId ? { type: 'link', taskId: handoffTaskId } : null },
    base: { previousResultId },
  },
})
const bugDraft = (id, relatedTaskId = null) => ({
  id: `op-${id}`, entity: 'bug', entityId: id, operation: 'create', payload: { projectId: 'p-web', input: { title: 'x', relatedTaskId } },
})

describe('sync plan: dependencies', () => {
  it('finds the drafts an operation refers to, including the ones dependsOn doesn’t list', () => {
    expect(localRefs(bugDraft('local-b1', 'local-t1'))).toEqual([{ entity: 'task', localId: 'local-t1' }])
    expect(localRefs(result('local-r2', 'local-b1', 'local-r1'))).toEqual([
      { entity: 'bug', localId: 'local-b1' },
      { entity: 'test_result', localId: 'local-r1' },
    ])
    expect(localRefs(result('local-r3', 't-9', 'r-1'))).toEqual([]) // server ids
  })

  it('orders prerequisites first and finds loops (and what depends on them)', () => {
    expect(syncOrder([result('local-r1', 'local-b1'), bugDraft('local-b1')]).order.map((op) => op.id))
      .toEqual(['op-local-b1', 'op-local-r1'])
    const { cyclic } = syncOrder([bugDraft('local-a', 'local-b'), bugDraft('local-b', 'local-a'), result('local-r9', 'local-a')])
    expect([...cyclic].sort()).toEqual(['op-local-a', 'op-local-b', 'op-local-r9'])
  })

  it('swaps a draft’s local id for the server’s only in references, never in place', () => {
    const base = result('local-r1', 'local-b1')
    const op = { ...base, payload: { ...base.payload, dependsOn: [{ entity: 'bug', entityId: 'local-b1' }] } }
    const payload = rewriteRefs(op, 'local-b1', 't-101')
    expect(payload.input.handoff.taskId).toBe('t-101')
    expect(payload.dependsOn).toEqual([])
    expect(op.payload.input.handoff.taskId).toBe('local-b1')
    expect(rewriteRefs(op, 'local-zzz', 't-1')).toBeNull()
  })
})

describe('sync plan: steps and requests', () => {
  it('moves a task forward one status at a time, and back in one', () => {
    expect(statusMoves('todo', 'in_review')).toEqual(['in_progress', 'in_review'])
    expect(statusMoves('in_review', 'todo')).toEqual(['todo'])
    expect(statusMoves('todo', 'todo')).toEqual([])
  })

  it('plans field changes first, then status moves or workflow steps', () => {
    expect(planSteps(taskUpdate({ title: 'A', status: 'in_review' }, { title: 'O', status: 'todo' }))).toEqual([
      { kind: 'patch', fields: { title: 'A' } },
      { kind: 'status', status: 'in_progress' },
      { kind: 'status', status: 'in_review' },
    ])
    const transition = { id: 's-1', action: 'triage', from: 'open', to: 'triaged', note: '' }
    expect(planSteps(bugUpdate({ changes: {}, original: {}, transitions: [transition] }))).toEqual([{ kind: 'transition', transition }])
  })

  it('builds requests with the operation’s keys, versions and recorded time; a new round, new keys', () => {
    const op = taskUpdate({ dueDate: '2026-11-18' }, { dueDate: null })
    expect(buildRequest(op, planSteps(op)[0], 0, { version: 3, resolve: () => null })).toEqual({
      key: 'op-1',
      method: 'PATCH',
      path: '/tasks/t-1',
      body: { dueDate: '2026-11-18' },
      headers: { 'Idempotency-Key': 'op-1', 'If-Match': '"3"', 'Recorded-At': '2026-11-18T09:00:00.000Z' },
    })
    const rebased = buildRequest({ ...op, progress: { round: 2 } }, planSteps(op)[0], 0, { version: 5, resolve: () => null })
    expect(rebased.headers).toMatchObject({ 'Idempotency-Key': 'op-1:r2', 'If-Match': '"5"' })
  })

  it('never builds a request with a local id: it waits for the draft', () => {
    const op = result('local-r1', 'local-b1')
    expect(() => buildRequest(op, { kind: 'create' }, 0, { resolve: () => null })).toThrow(expect.objectContaining({ code: 'dependency' }))
    expect(buildRequest(op, { kind: 'create' }, 0, { resolve: () => 't-101' }).body.handoff.taskId).toBe('t-101')
  })
})

describe('sync plan: conflicts', () => {
  it('is a conflict only when the server changed a field this change also changes', () => {
    const op = taskUpdate({ title: 'Mine', priority: 'high' }, { title: 'Old', priority: 'low' })
    expect(conflictingFields(op, { title: 'Old', priority: 'low', dueDate: '2026-12-01' })).toEqual([])
    expect(conflictingFields(op, { title: 'Theirs', priority: 'low' })).toEqual(['title'])
    expect(conflictingFields(op, { title: 'Mine', priority: 'low' })).toEqual([]) // they made the same change
  })

  it('counts a bug’s steps as a status change from the status they started on', () => {
    const op = bugUpdate({ baseStatus: 'open', changes: {}, original: {}, transitions: [{ id: 's', from: 'open', to: 'triaged' }] })
    expect(conflictingFields(op, { status: 'open' })).toEqual([])
    expect(conflictingFields(op, { status: 'closed' })).toEqual(['status'])
  })

  it('shows only the fields the change makes, never the rest of the server’s record', () => {
    const op = taskUpdate({ title: 'Mine' }, { title: 'Old' })
    expect(conflictRows(op, { title: 'Theirs', description: 'secret', version: 4 })).toEqual([
      { field: 'title', mine: 'Mine', server: 'Theirs', base: 'Old', conflicting: true },
    ])
  })

  it('resolves into a change made against the server’s record now, with only the kept fields', () => {
    const op = taskUpdate({ title: 'Mine', priority: 'high' }, { title: 'Old', priority: 'low' })
    expect(resolvedChange(op, { title: 'Theirs', priority: 'low', version: 4 }, ['priority'])).toEqual({
      payload: { changes: { priority: 'high' }, original: { priority: 'low' } },
      baseVersion: 4,
    })
    expect(resolvedChange(op, { title: 'Theirs', version: 4 }, [])).toBeNull()
    const steps = [{ id: 'a', from: 'open', to: 'triaged' }, { id: 'b', from: 'triaged', to: 'in_progress' }]
    const bug = bugUpdate({ baseStatus: 'open', changes: {}, original: {}, transitions: steps })
    expect(resolvedChange(bug, { status: 'triaged', version: 7, updatedAt: 'x' }, ['status']).payload.transitions).toEqual([steps[1]])
  })
})

describe('sync plan: a record’s badge (Step 9)', () => {
  const op = (status, extra = {}) => ({ status, nextAttemptAt: null, ...extra })
  it('follows the queue: saved locally offline, pending online, and each state that needs attention', () => {
    expect(recordSyncState(null)).toBeNull() // nothing waiting (or it was sent): no badge
    expect(recordSyncState(null, { pending: true, offline: true })).toBe('local')
    expect(recordSyncState(null, { pending: true })).toBe('pending')
    expect(recordSyncState(op('pending'), { offline: true })).toBe('local')
    expect(recordSyncState(op('blocked_dependency'))).toBe('pending')
    expect(recordSyncState(op('syncing'))).toBe('syncing')
    expect(recordSyncState(op('failed_retryable', { nextAttemptAt: '2026-11-19T10:00:00.000Z' }))).toBe('retrying')
    expect(recordSyncState(op('failed_retryable'))).toBe('failed') // waits for Retry
    expect(recordSyncState(op('failed_permanent'))).toBe('failed')
    expect(recordSyncState(op('conflict'))).toBe('conflict')
    expect(recordSyncState(op('blocked_authorization'))).toBe('access')
  })
})

describe('sync plan: failures', () => {
  const error = (status, code = null, extra = {}) => new ApiError('Refused.', { status, code, ...extra })

  it('tells no answer, sign-in ended, refusals and conflicts apart', () => {
    expect(classifyFailure(error(0)).kind).toBe('transient')
    expect(classifyFailure(error(503)).kind).toBe('transient')
    expect(classifyFailure(error(429, 'rate_limited', { retryAfter: 9 }))).toMatchObject({ kind: 'transient', retryAfter: 9 })
    expect(classifyFailure(error(409, 'write_conflict')).kind).toBe('transient')
    expect(classifyFailure(error(409, 'idempotency_in_progress')).kind).toBe('transient')
    expect(classifyFailure(error(401)).kind).toBe('session')
    expect(classifyFailure(error(403, 'not_member')).kind).toBe('authorization')
    expect(classifyFailure(error(409, 'version_conflict')).kind).toBe('conflict')
    expect(classifyFailure(error(409, 'conflict')).kind).toBe('permanent')
    expect(classifyFailure(error(422, 'idempotency_key_reused')).kind).toBe('permanent')
    expect(classifyFailure(error(404, 'not_found')).kind).toBe('permanent')
    expect(classifyFailure(error(404)).kind).toBe('transient') // not the API's (a proxy, a wrong address)
    expect(classifyFailure(error(500))).toMatchObject({ kind: 'transient', stopsRun: false }) // this change's
    expect(classifyFailure(error(503))).toMatchObject({ kind: 'transient', stopsRun: true })
    expect(classifyFailure(new LocalDatabaseError('query_failed', 'disk full')).kind).toBe('local')
    expect(classifyFailure(new TypeError('x is undefined')).kind).toBe('permanent') // never stalls the queue
  })

  it('backs off exponentially with jitter, honours Retry-After, and stops after the last try', () => {
    const now = Date.parse('2026-11-18T09:00:00.000Z')
    expect(nextAttemptAt(1, { now, random: () => 1 })).toBe('2026-11-18T09:00:02.000Z')
    expect(nextAttemptAt(3, { now, random: () => 1 })).toBe('2026-11-18T09:00:08.000Z')
    expect(nextAttemptAt(3, { now, random: () => 0 })).toBe('2026-11-18T09:00:04.000Z')
    expect(nextAttemptAt(7, { now, random: () => 1 })).toBe('2026-11-18T09:02:08.000Z')
    expect(nextAttemptAt(2, { now, random: () => 0, retryAfter: 60 })).toBe('2026-11-18T09:01:00.000Z')
    expect(nextAttemptAt(MAX_ATTEMPTS, { now })).toBeNull()
    expect(nextAttemptAt(MAX_ATTEMPTS + 3, { now, random: () => 1, limited: false })).toBe('2026-11-18T09:05:00.000Z') // no answer: never gives up
  })
})
