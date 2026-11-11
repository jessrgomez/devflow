import { describe, expect, it } from 'vitest'
import {
  QA_MESSAGES,
  bugFromTest,
  casesWithPendingResults,
  draftBugTask,
  localResult,
  localResults,
  offlineResultProblems,
  offlineRunDenial,
  resultOperations,
  withPendingQa,
  withoutBugs,
} from './qaChanges.js'
import { draftBug } from './bugChanges.js'
import { validateBugForm } from '@/utils/bugValidation.js'

const testCase = {
  id: 'tc-1', key: 'TC-311', projectId: 'p-web', suite: 'Checkout', title: 'Pay with a saved card', priority: 'high',
  taskId: 't-5', preconditions: 'A saved card', updatedAt: '2026-11-10T08:00:00.000Z',
  steps: [{ action: 'Open checkout', expected: 'The card shows' }, { action: 'Pay', expected: 'Paid' }],
}
const previous = { id: 'r-9', testCaseId: 'tc-1', status: 'failed', executedAt: '2026-11-10T09:00:00.000Z' }
const op = (entity, entityId, built) => ({
  id: `op-${entityId}`, entity, entityId, ...built, status: 'pending', attempts: 0,
  createdAt: '2026-11-11T09:00:00.000Z', updatedAt: '2026-11-11T09:00:00.000Z',
})
const PERMS = { qa: ['qa.view', 'qa.execute', 'bugs.view', 'bugs.create'], viewer: ['qa.view'] }
const actor = (role, extra = {}) => ({
  canWork: role !== 'viewer', readOnlyReason: 'View only.', has: (permission) => PERMS[role].includes(permission), ...extra,
})

describe('a bug report from a failed test', () => {
  it('is written like the server’s (BugReport.java), valid for the bug form, unassigned', () => {
    const bug = bugFromTest(testCase, { title: 'TC-311 fails: Pay with a saved card', priority: 'high', notes: 'Error 500', links: [{ url: 'https://ci.example/1' }] })
    expect(bug).toMatchObject({
      severity: 'major', priority: 'high', assigneeId: null, relatedTaskId: null, actualResult: 'Error 500',
      stepsToReproduce: 'Preconditions: A saved card\n1. Open checkout\n2. Pay',
      expectedResult: '1. The card shows\n2. Paid',
    })
    expect(bug.description).toContain('Found by test case TC-311 “Pay with a saved card”.')
    expect(bug.description).toContain('Evidence links:\n- https://ci.example/1')
    expect(validateBugForm({ ...bug, environment: '', assigneeId: '', relatedTaskId: '' })).toEqual({})
  })
})

describe('a result recorded offline', () => {
  const base = { testCase, previous, userId: 'u-2', resultId: 'local-r1', recordedAt: '2026-11-11T09:00:00.000Z' }

  it('a failure handed off as a new bug: the bug report first, the result linking to it by its local id', () => {
    const input = { status: 'failed', notes: 'Error 500', links: [], handoff: { type: 'create', title: 'Checkout fails', priority: 'critical', assigneeId: 'u-7' } }
    const { bug, result } = resultOperations({ ...base, input, bugId: 'local-b1' })
    expect(bug).toMatchObject({ operation: 'create', payload: { projectId: 'p-web', reporterId: 'u-2', source: { testCaseId: 'tc-1', testResultId: 'local-r1' } } })
    expect(bug.payload.input).toMatchObject({ title: 'Checkout fails', severity: 'critical', assigneeId: null })
    expect(result).toEqual({
      operation: 'create',
      payload: {
        projectId: 'p-web', testCaseId: 'tc-1',
        input: { status: 'failed', notes: 'Error 500', links: [], handoff: { type: 'link', taskId: 'local-b1', reopen: false }, closeBug: false },
        base: { testCaseUpdatedAt: '2026-11-10T08:00:00.000Z', previousResultId: 'r-9', previousStatus: 'failed' },
        recordedById: 'u-2', recordedAt: '2026-11-11T09:00:00.000Z',
        dependsOn: [{ entity: 'bug', entityId: 'local-b1' }],
      },
      baseVersion: null,
    })
    // The report shows in Issues & Bugs as a draft, and in the QA Center as the result's bug.
    expect(draftBug(op('bug', 'local-b1aaaaaa', bug))).toMatchObject({ key: 'DRAFT-B1AAAAAA', localDraft: true })
    expect(draftBugTask(op('bug', 'local-b1aaaaaa', bug))).toMatchObject({ type: 'bug', status: 'todo', key: 'DRAFT-B1AAAAAA' })
  })

  it('never sends a bug back or verifies it; a pass or block has no handoff', () => {
    const linked = resultOperations({ ...base, input: { status: 'failed', notes: 'x', handoff: { type: 'link', taskId: 't-8', reopen: true } } })
    expect(linked.bug).toBeNull()
    expect(linked.result.payload.input.handoff).toEqual({ type: 'link', taskId: 't-8', reopen: false })
    const passed = resultOperations({ ...base, input: { status: 'passed', notes: '', handoff: { type: 'create' }, closeBug: true } })
    expect(passed.result.payload.input).toMatchObject({ handoff: null, closeBug: false })
  })

  it('shows as a result saved on the phone: its time is the phone’s, a retest of a failure', () => {
    const { result } = resultOperations({ ...base, input: { status: 'passed', notes: '', links: [{ url: 'https://ci.example/2', name: 'CI' }] } })
    const shown = localResult(op('test_result', 'local-r1', result))
    expect(shown).toMatchObject({
      id: 'local-r1', testCaseId: 'tc-1', status: 'passed', retestOfResultId: 'r-9', executedById: 'u-2',
      executedAt: '2026-11-11T09:00:00.000Z', localRecordedAt: '2026-11-11T09:00:00.000Z', pendingSync: true,
      evidence: [{ type: 'link', name: 'CI', url: 'https://ci.example/2' }],
    })
  })

  it('comes after the case’s results, in the order recorded, whatever the phone’s clock says', () => {
    const behind = (id, recordedAt) => {
      const { result } = resultOperations({ ...base, resultId: id, recordedAt, input: { status: 'failed', notes: 'x' } })
      return op('test_result', id, result)
    }
    // The phone is an hour behind: its results would come before the server's at 09:00.
    const shown = localResults([previous], [behind('local-a', '2026-11-10T08:10:00.000Z'), behind('local-b', '2026-11-10T08:20:00.000Z')])
    expect(shown.map((r) => [r.id, r.executedAt, r.localRecordedAt])).toEqual([
      ['local-a', '2026-11-10T09:00:00.001Z', '2026-11-10T08:10:00.000Z'],
      ['local-b', '2026-11-10T09:00:00.002Z', '2026-11-10T08:20:00.000Z'],
    ])
  })

  it('for someone who can no longer see the project’s bugs: no bugs, and no result’s bug', () => {
    const shown = withoutBugs({ testCases: [testCase], results: [{ ...previous, bugTaskId: 't-8' }], tasks: [{ id: 't-8', type: 'bug' }, { id: 't-5', type: 'story' }] })
    expect(shown.results[0].bugTaskId).toBeNull()
    expect(shown.tasks.map((t) => t.id)).toEqual(['t-5'])
  })

  it('the QA Center shows the project’s results and reports saved on the phone on top', () => {
    const input = { status: 'failed', notes: 'Error 500', handoff: { type: 'create', title: 'Checkout fails', priority: 'high' } }
    const { bug, result } = resultOperations({ ...base, input, bugId: 'local-b1aaaaaa' })
    const ops = [op('bug', 'local-b1aaaaaa', bug), op('test_result', 'local-r1', result), { ...op('test_result', 'local-r2', result), payload: { ...result.payload, projectId: 'p-api' } }]
    const shown = withPendingQa({ testCases: [testCase], results: [previous], tasks: [] }, ops, 'p-web')
    expect(shown.results.map((r) => r.id)).toEqual(['r-9', 'local-r1'])
    expect(shown.tasks.map((t) => t.id)).toEqual(['local-b1aaaaaa'])
    expect([...casesWithPendingResults(ops)]).toEqual(['tc-1'])
  })
})

describe('who may record what offline', () => {
  it('needs work access and qa.execute', () => {
    expect(offlineRunDenial(actor('qa'))).toBe('')
    expect(offlineRunDenial(actor('viewer'))).toBe('View only.')
    expect(offlineRunDenial(actor('qa', { has: (p) => p !== 'qa.execute' }))).toMatch(/doesn’t include running tests/)
  })

  it('checks the server’s rules and the offline ones', () => {
    const ok = { status: 'failed', notes: 'Broken', links: [], handoff: { type: 'create', title: 'Bug', priority: 'high', assigneeId: null } }
    expect(offlineResultProblems(ok, { actor: actor('qa') })).toEqual({})
    expect(offlineResultProblems({ status: 'skipped', notes: '' }, { actor: actor('qa') })).toEqual({ status: 'Choose a result.' })
    expect(offlineResultProblems({ status: 'blocked', notes: ' ' }, { actor: actor('qa') }).notes).toMatch(/blocking/)
    expect(offlineResultProblems({ status: 'passed', notes: '', files: [{}] }, { actor: actor('qa') }).evidence).toBe(QA_MESSAGES.filesOffline)
    expect(offlineResultProblems({ status: 'passed', notes: '', links: [{ url: 'ftp://x' }] }, { actor: actor('qa') }).evidence).toMatch(/https/)
    expect(offlineResultProblems({ status: 'passed', notes: '', closeBug: true }, { actor: actor('qa') }).closeBug).toBe(QA_MESSAGES.bugStepsOffline)
    expect(offlineResultProblems({ ...ok, handoff: { ...ok.handoff, assigneeId: 'u-7' } }, { actor: actor('qa') }).bugAssigneeId).toBe(QA_MESSAGES.assigneeOffline)
    expect(offlineResultProblems({ ...ok, handoff: { ...ok.handoff, title: ' ', priority: 'urgent' } }, { actor: actor('qa') })).toMatchObject({
      bugTitle: 'Enter a title for the bug.', bugPriority: 'Choose a priority.',
    })
    expect(offlineResultProblems({ ...ok, handoff: { type: 'email' } }, { actor: actor('qa') }).handoff).toMatch(/Choose how/)
    expect(offlineResultProblems(ok, { actor: actor('qa', { has: (p) => p !== 'bugs.create' }) }).handoff).toMatch(/Reporting bugs/)
    const link = { status: 'failed', notes: 'x', handoff: { type: 'link', taskId: 't-8', reopen: false } }
    expect(offlineResultProblems(link, { actor: actor('qa'), bugTaskIds: ['t-8'] })).toEqual({})
    expect(offlineResultProblems(link, { actor: actor('qa'), bugTaskIds: [] }).bugTaskId).toMatch(/Choose a bug/)
    expect(offlineResultProblems({ ...link, handoff: { ...link.handoff, reopen: true } }, { actor: actor('qa'), bugTaskIds: ['t-8'] }).handoff).toBe(QA_MESSAGES.bugStepsOffline)
  })
})
