import { describe, expect, it } from 'vitest'
import {
  OPERATIONS,
  draftKey,
  draftOperation,
  draftTask,
  isDraftId,
  mergeChange,
  newDraftId,
  offlineMoveDenial,
  taskLabel,
  withPending,
} from './taskChanges.js'

const server = (extra = {}) => ({
  id: 't-1', key: 'WEB-1', projectId: 'p-web', type: 'task', status: 'todo', priority: 'medium', title: 'Fix login',
  description: '', assigneeId: 'u-1', dueDate: null, storyPoints: null, version: 4, updatedAt: '2026-11-10T08:00:00.000Z',
  ...extra,
})
const op = (fields) => ({
  id: 'op-1', entity: 'task', entityId: 't-1', status: 'pending', createdAt: '2026-11-11T09:00:00.000Z',
  updatedAt: '2026-11-11T09:05:00.000Z', ...fields,
})

describe('offline task changes: drafts', () => {
  it('gives a draft a local id and a display key that is never a project key', () => {
    const id = newDraftId('3f2a9c1d-0000-4000-8000-000000000000')
    expect(id).toBe('local-3f2a9c1d-0000-4000-8000-000000000000')
    expect(isDraftId(id)).toBe(true)
    expect(isDraftId('t-1')).toBe(false)
    expect(draftKey(id)).toBe('DRAFT-3F2A9C1D')
    expect(isDraftId(newDraftId())).toBe(true)
    expect(newDraftId()).not.toBe(newDraftId())
  })

  it('keeps only the create fields, and shows the draft as a task without key, sprint or version', () => {
    const input = { title: 'Write docs', description: '', type: 'task', status: 'todo', priority: 'low', assigneeId: 'u-1',
      dueDate: null, storyPoints: 2, key: 'WEB-99', reporterId: 'u-9' }
    const created = draftOperation({ projectId: 'p-web', input, reporterId: 'u-1' })
    expect(created).toEqual({
      operation: OPERATIONS.CREATE,
      payload: { projectId: 'p-web', reporterId: 'u-1', input: { title: 'Write docs', description: '', type: 'task',
        status: 'todo', priority: 'low', assigneeId: 'u-1', dueDate: null, storyPoints: 2 } },
      baseVersion: null,
    })
    const task = draftTask(op({ entityId: 'local-abcdef12-x', ...created }))
    expect(task).toMatchObject({ id: 'local-abcdef12-x', key: 'DRAFT-ABCDEF12', projectId: 'p-web', title: 'Write docs',
      reporterId: 'u-1', sprintId: null, version: null, localDraft: true, pendingSync: true })
    expect(taskLabel(task)).toBe('The draft “Write docs”')
    expect(taskLabel(server())).toBe('WEB-1')
  })

  it('merges edits to a draft into its create payload', () => {
    const existing = op({ entityId: 'local-1', ...draftOperation({ projectId: 'p-web', reporterId: 'u-1',
      input: { title: 'Write docs', type: 'task', status: 'todo', priority: 'low' } }) })
    const merged = mergeChange(existing, null, { title: 'Write the docs', status: 'in_progress', assigneeId: 'u-2', type: 'bug' })
    expect(merged.operation).toBe(OPERATIONS.CREATE)
    expect(merged.payload.input).toEqual({ title: 'Write the docs', type: 'task', status: 'in_progress', priority: 'low' })
  })
})

describe('offline task changes: one pending update per task', () => {
  it('records only the offline fields, with the values and version they started from', () => {
    const first = mergeChange(null, server(), { title: 'Fix the login', priority: 'medium', assigneeId: 'u-2', type: 'story' })
    expect(first).toEqual({
      operation: OPERATIONS.UPDATE,
      payload: { changes: { title: 'Fix the login' }, original: { title: 'Fix login' } },
      baseVersion: 4,
    })
  })

  it('merges later edits, keeping the first base version and original values', () => {
    const first = op(mergeChange(null, server(), { title: 'Fix the login' }))
    // The server's copy was refreshed meanwhile (version 6): the change still started from version 4.
    const second = mergeChange(first, server({ version: 6, title: 'Renamed online' }), { status: 'in_progress', title: 'Fix login now' })
    expect(second).toEqual({
      operation: OPERATIONS.UPDATE,
      payload: { changes: { title: 'Fix login now', status: 'in_progress' }, original: { title: 'Fix login', status: 'todo' } },
      baseVersion: 4,
    })
  })

  it('forgets a field changed back, and the whole operation when nothing differs', () => {
    const first = op(mergeChange(null, server(), { title: 'Fix the login', description: 'Steps' }))
    const back = op(mergeChange(first, server(), { title: 'Fix login' }))
    expect(back.payload).toEqual({ changes: { description: 'Steps' }, original: { description: null } })
    expect(mergeChange(back, server(), { description: '' })).toBeNull()
    expect(mergeChange(null, server(), { title: 'Fix login', priority: 'medium' })).toBeNull()
  })

  it('keeps a value typed back when the server changed that field meanwhile', () => {
    // Offline A -> B; online someone renamed it C (version 4, cached); offline again the user types A.
    const first = op(mergeChange(null, server({ title: 'A', version: 3 }), { title: 'B' }))
    const typedBack = mergeChange(first, server({ title: 'C', version: 4 }), { title: 'A' })
    expect(typedBack).toEqual({
      operation: OPERATIONS.UPDATE,
      payload: { changes: { title: 'A' }, original: { title: 'A' } },
      baseVersion: 3,
    })
  })

  it('needs the server copy to update a kept task', () => {
    expect(() => mergeChange(null, null, { title: 'x' })).toThrow(TypeError)
  })
})

describe('offline task changes: what the board shows', () => {
  it('shows the server copy with its pending change on top, then the drafts', () => {
    const update = op({ operation: OPERATIONS.UPDATE, payload: { changes: { status: 'in_progress' }, original: { status: 'todo' } } })
    const draft = op({ id: 'op-2', entityId: 'local-99887766-a', ...draftOperation({ projectId: 'p-web', reporterId: 'u-1',
      input: { title: 'New one', type: 'task', status: 'todo', priority: 'low' } }) })
    const other = op({ id: 'op-3', entity: 'bug', entityId: 'b-1', operation: OPERATIONS.UPDATE, payload: { changes: {} } })
    const shown = withPending([server(), server({ id: 't-2', key: 'WEB-2' })], [update, draft, other])
    expect(shown.map((task) => [task.id, task.status, Boolean(task.pendingSync)])).toEqual([
      ['t-1', 'in_progress', true],
      ['t-2', 'todo', false],
      ['local-99887766-a', 'todo', true],
    ])
    // The server's own time stays (live updates compare it); the phone's is separate.
    expect(shown[0]).toMatchObject({ updatedAt: '2026-11-10T08:00:00.000Z', pendingSince: '2026-11-11T09:05:00.000Z' })
  })
})

describe('offline task changes: status moves', () => {
  it('allows starting, sending to review and moving back', () => {
    expect(offlineMoveDenial(server(), 'in_progress')).toBe('')
    expect(offlineMoveDenial(server({ status: 'in_progress' }), 'in_review')).toBe('')
    expect(offlineMoveDenial(server({ status: 'in_review' }), 'in_progress')).toBe('')
    expect(offlineMoveDenial(server({ status: 'done' }), 'qa')).toBe('')
    expect(offlineMoveDenial(server({ status: 'qa' }), 'in_review')).toBe('')
  })

  it('refuses passing review or QA, and anything about bugs', () => {
    expect(offlineMoveDenial(server({ status: 'in_review' }), 'qa')).toMatch(/needs the server/)
    expect(offlineMoveDenial(server({ status: 'qa' }), 'done')).toMatch(/needs the server/)
    expect(offlineMoveDenial(server({ type: 'bug' }), 'in_progress')).toMatch(/Issues & Bugs/)
  })

  it('keeps a draft in To do or In progress', () => {
    const draft = { ...server({ status: 'in_progress' }), localDraft: true }
    expect(offlineMoveDenial(draft, 'todo')).toBe('')
    expect(offlineMoveDenial(draft, 'in_review')).toMatch(/To do or In progress/)
  })
})
