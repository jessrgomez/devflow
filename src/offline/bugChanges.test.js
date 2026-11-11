import { describe, expect, it } from 'vitest'
import {
  BUG_MESSAGES,
  addBugTransition,
  cachedBug,
  detailsOutdated,
  draftBug,
  draftBugOperation,
  hasDetails,
  localBugPage,
  mergeBugChange,
  offlineEditDenial,
  offlineStepDenial,
  offlineSteps,
  withBugChanges,
  withBugChangesOnTask,
  withPendingBugs,
} from './bugChanges.js'

const T0 = '2026-11-10T08:00:00.000Z'
const summary = (id, extra = {}) => ({
  id, key: `WEB-${id.slice(2)}`, projectId: 'p-web', title: `Bug ${id}`, status: 'open', severity: 'major',
  priority: 'medium', assigneeId: null, reporterId: 'u-2', createdAt: T0, updatedAt: T0, ...extra,
})
const full = (id, extra = {}) => ({
  ...summary(id), description: 'It breaks', boardStatus: 'todo', stepsToReproduce: '1. Open', expectedResult: 'Works',
  actualResult: 'Breaks', environment: 'staging', browserDevice: 'Chrome', qaTesterId: null, relatedTask: null,
  reopenCount: 0, attachments: [], availableActions: ['triage'], canEdit: true, ...extra,
})
const op = (entityId, operation, payload) => ({
  id: `op-${entityId}`, entity: 'bug', entityId, operation, payload, baseVersion: null, status: 'pending', attempts: 0,
  createdAt: '2026-11-11T09:00:00.000Z', updatedAt: '2026-11-11T09:30:00.000Z',
})
const form = {
  title: 'Crash on save', description: '', stepsToReproduce: '1. Save', expectedResult: 'Saved', actualResult: 'Crash',
  severity: 'critical', priority: 'high', environment: null, browserDevice: '', assigneeId: 'u-9', relatedTaskId: 'local-t1',
}
const PERMS = {
  lead: ['bugs.view', 'bugs.create', 'bugs.update', 'bugs.triage'],
  dev: ['bugs.view', 'bugs.create', 'bugs.update'],
  viewer: ['bugs.view'],
}
const actor = (role, extra = {}) => ({
  userId: 'u-1', canWork: role !== 'viewer', readOnlyReason: 'You can only view this workspace.',
  has: (permission) => PERMS[role].includes(permission), restricted: () => false, ...extra,
})

describe('keeping bugs on the phone', () => {
  it('a summary updates what it has and keeps the details from the bug’s page', () => {
    const kept = cachedBug(null, full('t-1'), { full: true })
    expect(kept.detailUpdatedAt).toBe(T0)
    expect(hasDetails(kept)).toBe(true)
    expect(detailsOutdated(kept)).toBe(false)

    const later = cachedBug(kept, summary('t-1', { status: 'triaged', updatedAt: '2026-11-11T07:00:00.000Z' }))
    expect(later).toMatchObject({ status: 'triaged', stepsToReproduce: '1. Open', detailUpdatedAt: T0 })
    expect(detailsOutdated(later)).toBe(true)
    expect(hasDetails(cachedBug(null, summary('t-2')))).toBe(false)
  })

  it('an answer that arrives late never replaces a newer copy', () => {
    const T1 = '2026-11-11T07:00:00.000Z'
    const opened = cachedBug(null, full('t-1', { status: 'triaged', boardStatus: 'todo', updatedAt: T1 }), { full: true })
    // The whole list was read before the bug was opened, and is written after.
    expect(cachedBug(opened, summary('t-1', { status: 'open' }))).toBe(opened)
    // A summary takes the board column of its status.
    expect(cachedBug(null, summary('t-2', { status: 'ready_for_qa' })).boardStatus).toBe('qa')
    // A full bug older than the summary kept: its details go under the newer summary.
    const listed = cachedBug(null, summary('t-3', { status: 'in_progress', updatedAt: T1 }))
    const late = cachedBug(listed, full('t-3', { status: 'open', stepsToReproduce: '1. Old steps' }), { full: true })
    expect(late).toMatchObject({ status: 'in_progress', boardStatus: 'in_progress', updatedAt: T1, stepsToReproduce: '1. Old steps', detailUpdatedAt: T0 })
    expect(detailsOutdated(late)).toBe(true)
    // ...unless the details kept are newer still.
    expect(cachedBug(opened, full('t-1', { stepsToReproduce: 'older' }), { full: true })).toBe(opened)
  })
})

describe('bug reports saved offline (drafts)', () => {
  it('start open and unassigned, with no key from a project', () => {
    const created = draftBugOperation({ projectId: 'p-web', input: form, reporterId: 'u-1' })
    expect(created).toMatchObject({ operation: 'create', baseVersion: null })
    expect(created.payload.input).toMatchObject({ assigneeId: null, relatedTaskId: 'local-t1', severity: 'critical' })

    const draft = draftBug(op('local-1a2b3c4d-0000', 'create', created.payload))
    expect(draft).toMatchObject({
      key: 'DRAFT-1A2B3C4D', status: 'open', boardStatus: 'todo', assigneeId: null, reporterId: 'u-1',
      localDraft: true, pendingSync: true, availableActions: [], attachments: [],
    })
  })

  it('edits merge into the draft; its steps wait for the server', () => {
    const created = op('local-1', 'create', draftBugOperation({ projectId: 'p-web', input: form, reporterId: 'u-1' }).payload)
    const merged = mergeBugChange(created, null, { title: 'Crash on every save', assigneeId: 'u-9', relatedTaskId: null })
    expect(merged.operation).toBe('create')
    expect(merged.payload.input).toMatchObject({ title: 'Crash on every save', assigneeId: null, relatedTaskId: null })
    expect(() => addBugTransition(created, null, { action: 'triage', at: T0 })).toThrow(BUG_MESSAGES.draftSteps)
    expect(offlineStepDenial('triage', draftBug(created), actor('lead'))).toBe(BUG_MESSAGES.draftSteps)
  })
})

describe('changes to a bug from the server', () => {
  const server = cachedBug(null, full('t-1'), { full: true })

  it('keep only the offline fields, their original values and what the bug was when first changed', () => {
    const first = mergeBugChange(null, server, { severity: 'critical', assigneeId: 'u-9', relatedTaskId: 't-5' })
    expect(first).toEqual({
      operation: 'update',
      payload: { baseUpdatedAt: T0, baseStatus: 'open', changes: { severity: 'critical' }, original: { severity: 'major' }, transitions: [] },
      baseVersion: null,
    })
    const second = mergeBugChange(op('t-1', 'update', first.payload), { ...server, updatedAt: 'later' }, { title: 'New title' })
    expect(second.payload).toMatchObject({ baseUpdatedAt: T0, changes: { severity: 'critical', title: 'New title' } })
  })

  it('changing everything back leaves nothing to send', () => {
    const first = mergeBugChange(null, server, { severity: 'critical' })
    expect(mergeBugChange(op('t-1', 'update', first.payload), server, { severity: 'major' })).toBeNull()
  })

  it('records workflow steps in order, and the bug shows the last one', () => {
    const triaged = addBugTransition(null, server, { action: 'triage', note: '', at: 'a' })
    const started = addBugTransition(op('t-1', 'update', triaged.payload), server, { action: 'start', at: 'b' })
    expect(started.payload.transitions).toEqual([
      { action: 'triage', note: '', from: 'open', to: 'triaged', at: 'a' },
      { action: 'start', note: '', from: 'triaged', to: 'in_progress', at: 'b' },
    ])
    // A field changed back doesn't drop the steps: they are changes of their own.
    const edited = mergeBugChange(op('t-1', 'update', started.payload), server, { severity: 'major' })
    expect(edited.payload.transitions).toHaveLength(2)

    const shown = withBugChanges(server, op('t-1', 'update', started.payload))
    expect(shown).toMatchObject({ status: 'in_progress', boardStatus: 'in_progress', availableActions: [], pendingSync: true })
    expect(() => addBugTransition(op('t-1', 'update', started.payload), server, { action: 'triage', at: 'c' })).toThrow(
      /in progress now/,
    )
    expect(() => addBugTransition(null, server, { action: 'close', at: 'c' })).toThrow(BUG_MESSAGES.actionNeedsServer)
  })

  it('My Tasks and the board show a bug in the column of its last step taken offline', () => {
    const triaged = addBugTransition(null, server, { id: 's-1', action: 'triage', at: 'a' })
    const started = addBugTransition(op('t-1', 'update', triaged.payload), server, { id: 's-2', action: 'start', at: 'b' })
    expect(started.payload.transitions.map((step) => step.id)).toEqual(['s-1', 's-2'])
    const edited = mergeBugChange(op('t-1', 'update', started.payload), server, { title: 'Renamed', severity: 'minor' })
    const task = { id: 't-1', key: 'WEB-1', type: 'bug', status: 'todo', title: 'Bug t-1', priority: 'medium' }
    expect(withBugChangesOnTask(task, op('t-1', 'update', edited.payload))).toEqual({
      ...task, status: 'in_progress', title: 'Renamed', pendingSync: true, pendingSince: '2026-11-11T09:30:00.000Z',
    })
  })

  it('the list shows each change on top of its bug, then the drafts', () => {
    const update = op('t-1', 'update', mergeBugChange(null, server, { title: 'Renamed' }).payload)
    const draft = op('local-2', 'create', draftBugOperation({ projectId: 'p-web', input: form, reporterId: 'u-1' }).payload)
    const taskOp = { ...update, entity: 'task', entityId: 't-2' }
    const shown = withPendingBugs([server, summary('t-2')], [update, draft, taskOp])
    expect(shown.map((bug) => [bug.key, bug.title, Boolean(bug.pendingSync)])).toEqual([
      ['WEB-1', 'Renamed', true],
      ['WEB-2', 'Bug t-2', false],
      ['DRAFT-2', 'Crash on save', true],
    ])
  })
})

describe('what can be done offline', () => {
  const bug = (extra) => cachedBug(null, full('t-1', extra), { full: true })

  it('triage needs bugs.triage', () => {
    expect(offlineStepDenial('triage', bug(), actor('lead'))).toBe('')
    expect(offlineStepDenial('triage', bug(), actor('dev'))).toMatch(/Only the project’s Project Manager/)
  })

  it('start needs an assignee, and the assignee or a lead (the assignee unless triage is restricted for them)', () => {
    expect(offlineStepDenial('start', bug({ status: 'triaged' }), actor('lead'))).toMatch(/Assign someone/)
    const assigned = bug({ status: 'triaged', assigneeId: 'u-1' })
    expect(offlineStepDenial('start', assigned, actor('dev'))).toBe('')
    expect(offlineStepDenial('start', assigned, actor('dev', { restricted: (p) => p === 'bugs.triage' }))).toMatch(/Only the assignee/)
    expect(offlineStepDenial('start', bug({ status: 'triaged', assigneeId: 'u-7' }), actor('dev'))).toMatch(/Only the assignee/)
    expect(offlineSteps(bug({ status: 'in_progress', assigneeId: 'u-1' }), actor('dev'))).toEqual(['submit_for_qa'])
  })

  it('never QA, closing or reopening; never for viewers; never a step that doesn’t fit the status', () => {
    for (const action of ['start_qa', 'pass_qa', 'fail_qa', 'close', 'reopen']) {
      expect(offlineStepDenial(action, bug({ status: 'qa_testing' }), actor('lead'))).toBe(BUG_MESSAGES.actionNeedsServer)
    }
    expect(offlineSteps(bug(), actor('viewer'))).toEqual([])
    expect(offlineStepDenial('triage', bug(), actor('viewer'))).toBe('You can only view this workspace.')
    expect(offlineStepDenial('start', bug(), actor('lead'))).toMatch(/open now/)
  })

  it('editing needs bugs.update, the bug’s details, and the bug not closed; a draft needs bugs.create', () => {
    expect(offlineEditDenial(bug(), actor('dev'))).toBe('')
    expect(offlineEditDenial(bug(), actor('viewer'))).toBe('You can only view this workspace.')
    expect(offlineEditDenial(bug(), actor('dev', { has: (p) => p === 'bugs.view' }))).toMatch(/can’t edit bugs/)
    expect(offlineEditDenial(bug({ status: 'closed' }), actor('dev'))).toMatch(/is closed/)
    expect(offlineEditDenial(cachedBug(null, summary('t-3')), actor('dev'))).toBe(BUG_MESSAGES.summaryOnly)
    const draft = draftBug(op('local-1', 'create', draftBugOperation({ projectId: 'p-web', input: form, reporterId: 'u-1' }).payload))
    expect(offlineEditDenial(draft, actor('dev'))).toBe('')
    expect(offlineEditDenial(draft, actor('dev', { has: (p) => p !== 'bugs.create' }))).toMatch(/Reporting bugs is turned off/)
  })
})

describe('the list offline', () => {
  const bugs = [
    summary('t-1', { title: 'Login fails', severity: 'minor', status: 'open', createdAt: '2026-11-01T00:00:00.000Z' }),
    summary('t-2', { title: 'Export crash', severity: 'critical', status: 'in_progress', assigneeId: 'u-1', createdAt: '2026-11-02T00:00:00.000Z' }),
    summary('t-3', { title: 'Typo', severity: 'trivial', status: 'closed', createdAt: '2026-11-03T00:00:00.000Z', updatedAt: '2026-11-09T00:00:00.000Z' }),
    summary('t-4', { projectId: 'p-api', key: 'API-4', title: 'Timeout', status: 'triaged' }),
  ]
  const state = (extra = {}) => ({ q: '', status: '', severity: '', priority: '', assignee: '', sort: 'newest', page: 0, ...extra })

  it('breaks ties like the API: by the key’s number; reports saved on the phone last', () => {
    const same = [summary('t-a', { key: 'WEB-9' }), summary('t-b', { key: 'WEB-10' }), { ...summary('t-c'), key: 'DRAFT-AB', localDraft: true }]
    expect(localBugPage(same, state({ sort: 'oldest' }), ['p-web']).items.map((bug) => bug.key)).toEqual(['WEB-9', 'WEB-10', 'DRAFT-AB'])
    expect(localBugPage(same, state(), ['p-web']).items.map((bug) => bug.key)).toEqual(['DRAFT-AB', 'WEB-10', 'WEB-9'])
  })

  it('searches, filters and sorts like the API, within the projects shown', () => {
    const page = localBugPage(bugs, state(), ['p-web'])
    expect(page.items.map((bug) => bug.id)).toEqual(['t-3', 't-2', 't-1'])
    expect(page).toMatchObject({ page: 0, totalItems: 3, totalPages: 1, counts: { total: 3, open: 1, inProgress: 1, resolved: 1 } })
    expect(localBugPage(bugs, state({ q: 'EXPORT' }), ['p-web']).items.map((bug) => bug.id)).toEqual(['t-2'])
    expect(localBugPage(bugs, state({ q: 'web-1' }), ['p-web']).items.map((bug) => bug.id)).toEqual(['t-1'])
    expect(localBugPage(bugs, state({ assignee: 'unassigned' }), ['p-web']).items.map((bug) => bug.id)).toEqual(['t-3', 't-1'])
    expect(localBugPage(bugs, state({ assignee: 'u-1' }), ['p-web']).items.map((bug) => bug.id)).toEqual(['t-2'])
    expect(localBugPage(bugs, state({ sort: 'severity' }), ['p-web']).items.map((bug) => bug.id)).toEqual(['t-2', 't-1', 't-3'])
    expect(localBugPage(bugs, state({ sort: 'oldest', status: 'open' }), ['p-web']).items.map((bug) => bug.id)).toEqual(['t-1'])
    expect(localBugPage(bugs, state(), ['p-web', 'p-api']).counts.total).toBe(4)
    expect(localBugPage(bugs, state(), []).items).toEqual([])
  })

  it('pages by 20, and a page past the end shows the last one', () => {
    const many = Array.from({ length: 45 }, (_, i) => summary(`t-${100 + i}`, { createdAt: `2026-11-01T00:00:${String(i).padStart(2, '0')}.000Z` }))
    expect(localBugPage(many, state({ page: 2 }), ['p-web'])).toMatchObject({ page: 2, totalPages: 3, totalItems: 45 })
    expect(localBugPage(many, state({ page: 2 }), ['p-web']).items).toHaveLength(5)
    expect(localBugPage(many, state({ page: 9 }), ['p-web']).page).toBe(2)
  })
})
