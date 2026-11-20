import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { effectScope, nextTick } from 'vue'

// The Android app (or a browser), with the server and the phone's local data faked.
const platform = vi.hoisted(() => ({ native: true }))
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => platform.native, apiBaseUrl: () => '' }))

const api = vi.hoisted(() => ({ fetchAssignedTasks: vi.fn(), createTask: vi.fn(), updateTask: vi.fn(), fetchProjectTasks: vi.fn() }))
vi.mock('@/services/taskService.js', () => api)

const phone = vi.hoisted(() => ({
  cacheAssignedTasks: vi.fn(),
  readAssignedTasks: vi.fn(),
  pendingTaskOperations: vi.fn(),
  countPendingChanges: vi.fn(),
  saveTaskDraft: vi.fn(),
  saveTaskChange: vi.fn(),
}))
vi.mock('@/platform/offlineTasks.js', () => phone)

const { countPendingChanges, useLocalTasks } = await import('./useLocalTasks.js')
const { useTaskList } = await import('./useTaskList.js')
const { useAuthStore } = await import('@/stores/authStore.js')
const { useWorkspaceStore } = await import('@/stores/workspaceStore.js')

const alex = { id: 'u-1', name: 'Alex' }
const WORK = ['projects.view', 'tasks.view', 'tasks.create', 'tasks.update', 'bugs.view']
const task = (id, extra = {}) => ({
  id, key: `WEB-${id.slice(2)}`, projectId: 'p-web', type: 'task', status: 'todo', priority: 'medium', title: `Task ${id}`,
  description: '', assigneeId: 'u-1', dueDate: null, storyPoints: null, version: 3,
  updatedAt: '2026-11-10T08:00:00.000Z', ...extra,
})
const updateOp = (taskId, changes) => ({
  id: `op-${taskId}`, entity: 'task', entityId: taskId, operation: 'update', payload: { changes, original: {} },
  baseVersion: 3, status: 'pending', createdAt: '2026-11-11T09:00:00.000Z', updatedAt: '2026-11-11T09:00:00.000Z',
})
const draftOp = (input) => ({
  id: 'op-d', entity: 'task', entityId: 'local-abcdef12-0', operation: 'create',
  payload: { projectId: 'p-web', reporterId: 'u-1', input }, baseVersion: null, status: 'pending',
  createdAt: '2026-11-11T09:00:00.000Z', updatedAt: '2026-11-11T09:00:00.000Z',
})
const input = { title: 'Offline draft', description: '', type: 'task', status: 'todo', priority: 'low', assigneeId: 'u-1',
  dueDate: null, storyPoints: null }

let scope
function signIn({ offline, permissions = WORK, projects = ['p-web'] }) {
  const auth = useAuthStore()
  auth.user = alex
  auth.status = 'signed-in'
  auth.mode = offline ? 'offline' : 'online'
  useWorkspaceStore().applySnapshot({
    session: { user: alex },
    users: [alex],
    projects: projects.map((id) => ({ id, key: id.slice(2).toUpperCase(), name: id, memberIds: ['u-1'] })),
    permissionsByProject: Object.fromEntries(projects.map((id) => [id, permissions])),
  })
}
/** My Tasks as the page sets it up. */
async function myTasks() {
  let local, board
  scope.run(() => {
    local = useLocalTasks()
    board = useTaskList(
      () => `u-1:${local.offline.value ? 'offline' : 'online'}`,
      () => local.loadAssigned('u-1'),
      { belongs: (t) => t.assigneeId === 'u-1', local },
    )
  })
  await vi.waitFor(() => expect(board.status.value).not.toBe('loading'))
  return { local, board }
}

beforeEach(() => {
  setActivePinia(createPinia())
  platform.native = true
  scope = effectScope()
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  for (const fn of [...Object.values(api), ...Object.values(phone)]) fn.mockReset()
  phone.cacheAssignedTasks.mockResolvedValue('2026-11-11T08:00:00.000Z')
  phone.pendingTaskOperations.mockResolvedValue([])
})
afterEach(() => {
  scope.stop()
  vi.unstubAllGlobals()
})

describe('My Tasks in a browser', () => {
  it('asks the server, as before, and never touches the phone', async () => {
    platform.native = false
    signIn({ offline: false })
    api.fetchAssignedTasks.mockResolvedValue([task('t-1')])
    api.updateTask.mockResolvedValue(task('t-1', { status: 'in_progress' }))
    const { local, board } = await myTasks()
    expect(board.tasks.value).toEqual([task('t-1')])
    await board.moveTask('t-1', 'in_progress')
    expect(api.updateTask).toHaveBeenCalledWith('t-1', { status: 'in_progress' })
    expect(local.editDenial(task('t-1'))).toBe('')
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
    expect(await countPendingChanges('u-1')).toBe(0)
  })
})

describe('counting unsent changes before signing out', () => {
  it('counts them in the app, and says it can’t tell when the phone can’t read them', async () => {
    phone.countPendingChanges.mockResolvedValue(3)
    expect(await countPendingChanges('u-1')).toBe(3)
    phone.countPendingChanges.mockRejectedValue(new Error('database locked'))
    expect(await countPendingChanges('u-1')).toBeNull()
  })
})

describe('My Tasks in the app, online', () => {
  it('keeps the server’s list on the phone and shows unsent changes on top', async () => {
    signIn({ offline: false })
    api.fetchAssignedTasks.mockResolvedValue([task('t-1'), task('t-2')])
    phone.pendingTaskOperations.mockResolvedValue([updateOp('t-1', { status: 'in_progress' }), draftOp(input)])
    const { local, board } = await myTasks()
    expect(phone.cacheAssignedTasks).toHaveBeenCalledWith('u-1', [task('t-1'), task('t-2')], expect.any(Function))
    expect(board.tasks.value.map((t) => [t.id, t.status, Boolean(t.pendingSync)])).toEqual([
      ['t-1', 'in_progress', true],
      ['t-2', 'todo', false],
      ['local-abcdef12-0', 'todo', true],
    ])
    expect(local.cachedAt.value).toBe('2026-11-11T08:00:00.000Z')
    expect(local.pendingCount.value).toBe(2)
  })

  it('doesn’t change a task with unsent changes online, nor send the queue', async () => {
    signIn({ offline: false })
    api.fetchAssignedTasks.mockResolvedValue([task('t-1'), task('t-2')])
    phone.pendingTaskOperations.mockResolvedValue([updateOp('t-1', { title: 'Mine' })])
    const { local, board } = await myTasks()
    const pending = board.tasks.value[0]
    expect(local.editDenial(pending)).toMatch(/haven’t been sent/)
    await expect(board.moveTask('t-1', 'in_progress')).rejects.toThrow(/haven’t been sent/)
    await expect(board.editTask('t-1', { title: 'Online' })).rejects.toThrow(/haven’t been sent/)
    expect(api.updateTask).not.toHaveBeenCalled()
    // Other tasks work online as before.
    api.updateTask.mockResolvedValue(task('t-2', { status: 'in_progress' }))
    await board.moveTask('t-2', 'in_progress')
    expect(api.updateTask).toHaveBeenCalledWith('t-2', { status: 'in_progress' })
  })

  it('refuses every online change when the phone’s queue can’t be read (fails closed)', async () => {
    signIn({ offline: false })
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    api.fetchAssignedTasks.mockResolvedValue([task('t-1')])
    phone.pendingTaskOperations.mockRejectedValue(new Error('database locked'))
    const { local, board } = await myTasks()
    expect(local.editDenial(board.tasks.value[0])).toMatch(/couldn’t be read/)
    await expect(board.moveTask('t-1', 'in_progress')).rejects.toThrow(/couldn’t be read/)
    expect(api.updateTask).not.toHaveBeenCalled()
    // Readable again: unlocked.
    phone.pendingTaskOperations.mockResolvedValue([])
    api.updateTask.mockResolvedValue(task('t-1', { status: 'in_progress' }))
    await board.moveTask('t-1', 'in_progress')
    expect(api.updateTask).toHaveBeenCalledTimes(1)
  })

  it('reads the queue again before an online change, from any page', async () => {
    signIn({ offline: false })
    api.fetchAssignedTasks.mockResolvedValue([task('t-1')])
    const { local, board } = await myTasks()
    // Changed offline meanwhile (e.g. another page loaded before): the fresh read locks it.
    phone.pendingTaskOperations.mockResolvedValue([updateOp('t-1', { title: 'Mine' })])
    await expect(board.editTask('t-1', { title: 'Online' })).rejects.toThrow(/haven’t been sent/)
    await expect(local.assertEditable('t-1')).rejects.toThrow(/haven’t been sent/)
    await expect(local.assertEditable('t-2')).resolves.toBeUndefined()
    expect(api.updateTask).not.toHaveBeenCalled()
  })

  it('shows a project board’s unsent changes and only that project’s drafts', async () => {
    signIn({ offline: false, projects: ['p-web', 'p-pay'] })
    phone.pendingTaskOperations.mockResolvedValue([
      updateOp('t-1', { status: 'in_progress' }),
      draftOp(input),
      { ...draftOp(input), id: 'op-e', entityId: 'local-pay', payload: { ...draftOp(input).payload, projectId: 'p-pay' } },
    ])
    let local
    scope.run(() => (local = useLocalTasks()))
    const shown = await local.withPendingOnline([task('t-1')], { projectId: 'p-web' })
    expect(shown.map((t) => [t.id, t.status])).toEqual([['t-1', 'in_progress'], ['local-abcdef12-0', 'todo']])
  })

  it('still shows the server’s list when the phone can’t keep it', async () => {
    signIn({ offline: false })
    vi.spyOn(console, 'warn').mockImplementation(() => {})
    api.fetchAssignedTasks.mockResolvedValue([task('t-1')])
    phone.cacheAssignedTasks.mockRejectedValue(new Error('disk full'))
    const { board } = await myTasks()
    expect(board.status.value).toBe('success')
    expect(board.tasks.value).toEqual([task('t-1')])
  })
})

describe('My Tasks in the app, offline', () => {
  it('reads the phone, never the server, and hides projects outside the snapshot', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({
      tasks: [task('t-1'), task('t-9', { projectId: 'p-gone' })],
      operations: [updateOp('t-1', { priority: 'high' })],
      cachedAt: '2026-11-10T18:00:00.000Z',
    })
    const { local, board } = await myTasks()
    expect(api.fetchAssignedTasks).not.toHaveBeenCalled()
    expect(board.tasks.value.map((t) => [t.id, t.priority, Boolean(t.pendingSync)])).toEqual([['t-1', 'high', true]])
    expect(local.cachedAt.value).toBe('2026-11-10T18:00:00.000Z')
    expect(local.editDenial(board.tasks.value[0])).toBe('')
  })

  it('shows a bug in the column of the steps taken on it offline (Issues & Bugs), still read-only here', async () => {
    signIn({ offline: true })
    const bugStep = {
      ...updateOp('t-5', {}), entity: 'bug', baseVersion: null,
      payload: { changes: { title: 'Renamed bug', severity: 'minor' }, original: {}, transitions: [{ action: 'start', from: 'triaged', to: 'in_progress' }] },
    }
    phone.readAssignedTasks.mockResolvedValue({
      tasks: [task('t-5', { type: 'bug', status: 'todo' })], operations: [bugStep], cachedAt: '2026-11-10T18:00:00.000Z',
    })
    const { local, board } = await myTasks()
    const [shown] = board.tasks.value
    expect(shown).toMatchObject({ status: 'in_progress', title: 'Renamed bug', pendingSync: true })
    expect(shown.severity).toBeUndefined()
    expect(local.pendingCount.value).toBe(0) // tasks' changes only; the bug's are counted in Issues & Bugs
    expect(local.editDenial(shown)).toMatch(/Bugs follow their own workflow/)
  })

  it('says so when the phone’s tasks can’t be opened', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockRejectedValue(new Error('database locked'))
    const { board } = await myTasks()
    expect(board.status.value).toBe('error')
    expect(board.error.value.message).toMatch(/Saved data could not be loaded/)
  })

  it('saves a new task as a draft on the phone, without a key or a server call', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [], operations: [], cachedAt: null })
    phone.saveTaskDraft.mockResolvedValue(draftOp(input))
    const { local, board } = await myTasks()
    const created = await board.addTask('p-web', input)
    expect(api.createTask).not.toHaveBeenCalled()
    expect(phone.saveTaskDraft).toHaveBeenCalledWith('u-1', { projectId: 'p-web', input }, expect.any(Function))
    expect(created).toMatchObject({ id: 'local-abcdef12-0', key: 'DRAFT-ABCDEF12', localDraft: true, pendingSync: true })
    expect(board.tasks.value).toEqual([created])
    expect(local.pendingCount.value).toBe(1)
  })

  it('keeps an unassigned draft on the board after saving it', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [], operations: [], cachedAt: null })
    phone.saveTaskDraft.mockResolvedValue(draftOp({ ...input, assigneeId: null }))
    const { board } = await myTasks()
    await board.addTask('p-web', { ...input, assigneeId: null })
    expect(board.tasks.value.map((t) => t.id)).toEqual(['local-abcdef12-0'])
  })

  it('says when a change made offline was undone (nothing left to send)', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [task('t-1')], operations: [updateOp('t-1', { status: 'in_progress' })], cachedAt: null })
    phone.saveTaskChange.mockResolvedValue({ operation: null, server: task('t-1') })
    const { local, board } = await myTasks()
    const saved = await board.moveTask('t-1', 'todo')
    expect(saved).toMatchObject({ status: 'todo', revertedLocally: true })
    expect(saved.pendingSync).toBeUndefined()
    expect(local.pendingCount.value).toBe(0)
  })

  it('refuses a draft the person may not create offline', async () => {
    signIn({ offline: true, permissions: ['projects.view', 'tasks.view'] })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [], operations: [], cachedAt: null })
    const { board } = await myTasks()
    await expect(board.addTask('p-web', input)).rejects.toThrow(/can’t create tasks/)
    await expect(board.addTask('p-other', input)).rejects.toThrow(/can’t create tasks/)
    expect(phone.saveTaskDraft).not.toHaveBeenCalled()
  })

  it('refuses bugs, a later status or someone else as the assignee for a draft', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [], operations: [], cachedAt: null })
    const { board } = await myTasks()
    await expect(board.addTask('p-web', { ...input, type: 'bug' })).rejects.toThrow(/Issues & Bugs/)
    await expect(board.addTask('p-web', { ...input, status: 'in_review' })).rejects.toThrow(/To do or In progress/)
    await expect(board.addTask('p-web', { ...input, assigneeId: 'u-2' })).rejects.toThrow(/needs a connection/)
    expect(phone.saveTaskDraft).not.toHaveBeenCalled()
  })

  it('saves an allowed status change on the phone and shows it at once', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [task('t-1')], operations: [], cachedAt: null })
    phone.saveTaskChange.mockResolvedValue({ operation: updateOp('t-1', { status: 'in_progress' }), server: task('t-1') })
    const { board } = await myTasks()
    const saved = await board.moveTask('t-1', 'in_progress')
    expect(api.updateTask).not.toHaveBeenCalled()
    expect(phone.saveTaskChange).toHaveBeenCalledWith('u-1', 't-1', { status: 'in_progress' }, expect.any(Function))
    expect(saved).toMatchObject({ status: 'in_progress', pendingSync: true, version: 3 })
    expect(board.tasks.value[0]).toEqual(saved)
  })

  it('refuses passing review offline, changing the assignee, and editing bugs', async () => {
    signIn({ offline: true, permissions: [...WORK, 'tasks.review'] })
    phone.readAssignedTasks.mockResolvedValue({
      tasks: [task('t-1', { status: 'in_review', assigneeId: 'u-1' }), task('t-2', { type: 'bug' })],
      operations: [],
      cachedAt: null,
    })
    const { local, board } = await myTasks()
    await expect(board.moveTask('t-1', 'qa')).rejects.toThrow(/needs the server/)
    await expect(board.editTask('t-1', { assigneeId: 'u-2' })).rejects.toThrow(/needs a connection/)
    expect(local.editDenial(board.tasks.value[1])).toMatch(/Issues & Bugs/)
    await expect(board.editTask('t-2', { title: 'x' })).rejects.toThrow(/Issues & Bugs/)
    expect(phone.saveTaskChange).not.toHaveBeenCalled()
  })

  it('keeps the task as it was when the phone can’t save, and says nothing was saved', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [task('t-1')], operations: [], cachedAt: null })
    phone.saveTaskChange.mockRejectedValue(Object.assign(new Error('disk I/O error'), { code: 'query_failed' }))
    const { board } = await myTasks()
    await expect(board.moveTask('t-1', 'in_progress')).rejects.toThrow(/Couldn’t save this on your phone, so nothing changed/)
    expect(board.tasks.value[0].status).toBe('todo')
  })

  it('loads from the server again when the app is back online, keeping unsent changes', async () => {
    signIn({ offline: true })
    phone.readAssignedTasks.mockResolvedValue({ tasks: [task('t-1')], operations: [updateOp('t-1', { title: 'Mine' })], cachedAt: null })
    const { board } = await myTasks()
    api.fetchAssignedTasks.mockResolvedValue([task('t-1', { title: 'Server title', version: 4 })])
    phone.pendingTaskOperations.mockResolvedValue([updateOp('t-1', { title: 'Mine' })])
    useAuthStore().mode = 'online'
    await nextTick()
    await vi.waitFor(() => expect(api.fetchAssignedTasks).toHaveBeenCalled())
    await vi.waitFor(() => expect(board.tasks.value[0].version).toBe(4))
    expect(board.tasks.value[0]).toMatchObject({ title: 'Mine', pendingSync: true })
    expect(api.updateTask).not.toHaveBeenCalled()
  })
})
