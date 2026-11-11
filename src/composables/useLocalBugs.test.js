import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// The Android app (or a browser), with the server and the phone's local data faked.
const platform = vi.hoisted(() => ({ native: true }))
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => platform.native, apiBaseUrl: () => '' }))

const api = vi.hoisted(() => ({ fetchBugs: vi.fn(), fetchBug: vi.fn(), fetchProjectTasks: vi.fn() }))
vi.mock('@/services/bugService.js', () => ({ fetchBugs: api.fetchBugs, fetchBug: api.fetchBug }))
vi.mock('@/services/taskService.js', () => ({ fetchProjectTasks: api.fetchProjectTasks }))

const phone = vi.hoisted(() => ({
  cacheBugList: vi.fn(),
  cacheBug: vi.fn(),
  readBugs: vi.fn(),
  readBug: vi.fn(),
  pendingBugOperations: vi.fn(),
  saveBugDraft: vi.fn(),
  saveBugChange: vi.fn(),
  saveBugStep: vi.fn(),
  readRelatedTasks: vi.fn(),
}))
vi.mock('@/platform/offlineBugs.js', () => phone)

const { BUG_MESSAGES } = await import('@/offline/bugChanges.js')
// Fresh modules per test (beforeEach): the queue as last read and the keeping timer are module state.
let useLocalBugs, useAuthStore, useWorkspaceStore, effectScope

const alex = { id: 'u-1', name: 'Alex' }
const ROLES = {
  dev: ['projects.view', 'bugs.view', 'bugs.create', 'bugs.update'],
  lead: ['projects.view', 'bugs.view', 'bugs.create', 'bugs.update', 'bugs.triage'],
  viewer: ['projects.view', 'bugs.view'],
}
const T0 = '2026-11-10T08:00:00.000Z'
const bug = (id, extra = {}) => ({
  id, key: `WEB-${id.slice(2)}`, projectId: 'p-web', title: `Bug ${id}`, status: 'open', severity: 'major',
  priority: 'medium', assigneeId: null, reporterId: 'u-2', createdAt: T0, updatedAt: T0, ...extra,
})
const full = (id, extra = {}) => ({
  ...bug(id), description: 'It breaks', stepsToReproduce: '1. Open', expectedResult: 'Works', actualResult: 'Breaks',
  environment: null, browserDevice: '', relatedTask: null, attachments: [], availableActions: ['triage'], canEdit: true,
  detailUpdatedAt: T0, ...extra,
})
const op = (entityId, operation, payload) => ({
  id: `op-${entityId}`, entity: 'bug', entityId, operation, payload, baseVersion: null, status: 'pending', attempts: 0,
  createdAt: '2026-11-11T09:00:00.000Z', updatedAt: '2026-11-11T09:00:00.000Z',
})
const updateOp = (entityId, changes, transitions = []) =>
  op(entityId, 'update', { baseUpdatedAt: T0, baseStatus: 'open', changes, original: {}, transitions })
const form = (extra = {}) => ({
  title: 'Crash on save', description: '', stepsToReproduce: '1. Save', expectedResult: 'Saved', actualResult: 'Crash',
  severity: 'critical', priority: 'high', environment: '', browserDevice: '', assigneeId: '', relatedTaskId: '', ...extra,
})
const page = (items, extra = {}) => ({
  items, page: 0, size: 20, totalItems: items.length, totalPages: 1, counts: { total: items.length }, ...extra,
})
const listState = { q: '', status: '', severity: '', priority: '', assignee: '', sort: 'newest', page: 0 }

let scope
function signIn({ offline, role = 'dev', projects = { 'p-web': role } }) {
  const auth = useAuthStore()
  auth.user = alex
  auth.status = 'signed-in'
  auth.mode = offline ? 'offline' : 'online'
  auth.permissions = role === 'viewer' ? [] : ['projects.work_in_own']
  useWorkspaceStore().applySnapshot({
    session: { user: alex },
    users: [alex],
    projects: Object.keys(projects).map((id) => ({ id, key: id.slice(2).toUpperCase(), name: id, memberIds: ['u-1'] })),
    permissionsByProject: Object.fromEntries(Object.entries(projects).map(([id, r]) => [id, ROLES[r]])),
  })
}
function useLocal() {
  return scope.run(() => useLocalBugs())
}

beforeEach(async () => {
  vi.resetModules()
  ;({ useLocalBugs } = await import('./useLocalBugs.js'))
  ;({ useAuthStore } = await import('@/stores/authStore.js'))
  ;({ useWorkspaceStore } = await import('@/stores/workspaceStore.js'))
  ;({ effectScope } = await import('vue'))
  const { createPinia, setActivePinia } = await import('pinia')
  setActivePinia(createPinia())
  platform.native = true
  scope = effectScope()
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  for (const fn of [...Object.values(api), ...Object.values(phone)]) fn.mockReset()
  phone.cacheBugList.mockResolvedValue('2026-11-11T08:00:00.000Z')
  phone.cacheBug.mockResolvedValue('2026-11-11T08:00:00.000Z')
  phone.pendingBugOperations.mockResolvedValue([])
  phone.readBugs.mockResolvedValue({ bugs: [], operations: [], syncedAt: {} })
  phone.readRelatedTasks.mockResolvedValue([])
})
afterEach(() => {
  scope.stop()
  vi.unstubAllGlobals()
})

describe('Issues & Bugs in a browser', () => {
  it('asks the server, as before, and never touches the phone', async () => {
    platform.native = false
    signIn({ offline: false })
    api.fetchBugs.mockResolvedValue(page([bug('t-1')]))
    api.fetchBug.mockResolvedValue(full('t-1'))
    const local = useLocal()
    expect(await local.listPage({ ...listState, q: 'crash' }, 'p-web')).toEqual(page([bug('t-1')]))
    expect(api.fetchBugs).toHaveBeenCalledWith(expect.objectContaining({ projectId: 'p-web', q: 'crash', page: 0, size: 20 }))
    expect(await local.loadBug('WEB-1')).toEqual(full('t-1'))
    expect(local.editDenial(full('t-1'))).toBe('')
    await local.assertEditable(full('t-1'))
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
  })
})

describe('Issues & Bugs offline', () => {
  it('lists the bugs on the phone of the projects whose Issues & Bugs the person sees, with changes on top', async () => {
    signIn({ offline: true, projects: { 'p-web': 'dev', 'p-api': 'dev', 'p-hidden': 'dev' } })
    useWorkspaceStore().permissionsByProject['p-hidden'] = ['projects.view'] // Issues & Bugs turned off there
    phone.readBugs.mockResolvedValue({
      bugs: [bug('t-1'), bug('t-2', { projectId: 'p-api', key: 'API-2' }), bug('t-3', { projectId: 'p-hidden', key: 'HID-3' })],
      operations: [updateOp('t-1', { title: 'Renamed' })],
      syncedAt: { 'p-web': '2026-11-11T08:00:00.000Z' },
    })
    const local = useLocal()
    const all = await local.listPage(listState, 'all')
    expect(phone.readBugs).toHaveBeenCalledWith('u-1', ['p-web', 'p-api'], expect.any(Function))
    expect(all.items.map((b) => [b.key, b.title, Boolean(b.pendingSync)])).toEqual([
      ['API-2', 'Bug t-2', false], // newest first; the same time, so by id
      ['WEB-1', 'Renamed', true],
    ])
    expect(local.syncedAt.value).toEqual({ 'p-web': '2026-11-11T08:00:00.000Z' })
    expect(local.pendingCount.value).toBe(1)
    expect((await local.listPage({ ...listState, q: 'renamed' }, 'p-web')).items.map((b) => b.id)).toEqual(['t-1'])
    expect(api.fetchBugs).not.toHaveBeenCalled()
  })

  it('opens a bug from the phone, and says so when it isn’t there or its project is hidden', async () => {
    signIn({ offline: true })
    phone.readBug.mockResolvedValueOnce({ bug: full('t-1'), operation: updateOp('t-1', {}, [{ action: 'triage', to: 'triaged' }]) })
    expect(await useLocal().loadBug('WEB-1')).toMatchObject({ status: 'triaged', pendingSync: true })
    phone.readBug.mockResolvedValueOnce({ bug: null, operation: null })
    await expect(useLocal().loadBug('WEB-9')).rejects.toMatchObject({ status: 404, offline: true, message: /isn’t saved on this phone/ })
    phone.readBug.mockResolvedValueOnce({ bug: full('t-7', { projectId: 'p-gone' }), operation: null })
    await expect(useLocal().loadBug('WEB-7')).rejects.toMatchObject({ status: 404 })
    expect(api.fetchBug).not.toHaveBeenCalled()
  })

  it('saves a bug report on the phone, only where bugs can be reported, unassigned, with a task on the phone', async () => {
    signIn({ offline: true, projects: { 'p-web': 'dev', 'p-ro': 'viewer' } })
    phone.readRelatedTasks.mockResolvedValue([{ id: 'local-t1', key: 'DRAFT-T1', title: 'New flow', localDraft: true }])
    phone.saveBugDraft.mockImplementation(async (userId, { projectId, input }) =>
      op('local-1a2b3c4d-0', 'create', { projectId, reporterId: userId, input }),
    )
    const local = useLocal()
    await expect(local.reportBug('p-ro', form())).rejects.toThrow('You can’t report bugs in this project.')
    await expect(local.reportBug('p-web', form({ assigneeId: 'u-1' }))).rejects.toThrow(BUG_MESSAGES.assigneeOffline)
    await expect(local.reportBug('p-web', form({ relatedTaskId: 't-elsewhere' }))).rejects.toThrow(/saved on this phone/)
    expect(phone.saveBugDraft).not.toHaveBeenCalled()

    const draft = await local.reportBug('p-web', form({ relatedTaskId: 'local-t1' }))
    expect(phone.saveBugDraft).toHaveBeenCalledWith(
      'u-1',
      { projectId: 'p-web', input: expect.objectContaining({ title: 'Crash on save', relatedTaskId: 'local-t1', assigneeId: null }) },
      expect.any(Function),
    )
    expect(draft).toMatchObject({ key: 'DRAFT-1A2B3C4D', localDraft: true, pendingSync: true })
    expect(local.pendingCount.value).toBe(1)
  })

  it('saves edits of the fields allowed offline, and refuses the assignee and a related task', async () => {
    signIn({ offline: true })
    const server = full('t-1', { relatedTask: { id: 't-5' } })
    phone.saveBugChange.mockImplementation(async (userId, id, changes) => ({ operation: updateOp(id, changes), server }))
    const local = useLocal()
    const values = { ...form(), ...server, environment: '', assigneeId: '', relatedTaskId: 't-5' }
    await expect(local.editBug(server, { ...values, assigneeId: 'u-1' })).rejects.toThrow(BUG_MESSAGES.assigneeOffline)
    await expect(local.editBug(server, { ...values, relatedTaskId: '' })).rejects.toThrow(/related task needs a connection/)
    expect(await local.editBug(server, values)).toBeNull()
    expect(phone.saveBugChange).not.toHaveBeenCalled()

    const saved = await local.editBug(server, { ...values, severity: 'critical', title: 'Crash on save' })
    expect(phone.saveBugChange).toHaveBeenCalledWith('u-1', 't-1', { severity: 'critical', title: 'Crash on save' }, expect.any(Function))
    expect(saved).toMatchObject({ severity: 'critical', pendingSync: true })
  })

  it('a viewer, or a bug only listed, can’t be edited offline', async () => {
    signIn({ offline: true, role: 'viewer' })
    await expect(useLocal().editBug(full('t-1'), form())).rejects.toThrow()
    signIn({ offline: true })
    const listed = bug('t-2')
    expect(useLocal().editDenial(listed)).toBe(BUG_MESSAGES.summaryOnly)
    expect(phone.saveBugChange).not.toHaveBeenCalled()
  })

  it('takes the steps allowed offline, and never a QA step or closing', async () => {
    signIn({ offline: true, role: 'lead' })
    phone.saveBugStep.mockImplementation(async (userId, id, { action }) => ({
      operation: updateOp(id, {}, [{ action, from: 'open', to: 'triaged' }]),
      server: full(id),
    }))
    const local = useLocal()
    expect(local.steps(full('t-1'))).toEqual(['triage'])
    await expect(local.takeStep(full('t-1', { status: 'verified' }), 'close', '')).rejects.toThrow(BUG_MESSAGES.actionNeedsServer)
    await expect(local.takeStep(full('t-1', { status: 'ready_for_qa' }), 'start_qa', '')).rejects.toThrow(BUG_MESSAGES.actionNeedsServer)
    expect(phone.saveBugStep).not.toHaveBeenCalled()
    expect(await local.takeStep(full('t-1'), 'triage', 'Confirmed')).toMatchObject({ status: 'triaged', pendingSync: true })
    expect(phone.saveBugStep).toHaveBeenCalledWith('u-1', 't-1', { action: 'triage', note: 'Confirmed' }, expect.any(Function))
  })

  it('checks what the forms check, whatever calls it: a required note, the required fields', async () => {
    signIn({ offline: true, role: 'lead' })
    const local = useLocal()
    const fixing = full('t-1', { status: 'in_progress', assigneeId: 'u-1' })
    await expect(local.takeStep(fixing, 'submit_for_qa', '  ')).rejects.toMatchObject({ errors: { note: /Describe the fix/ } })
    await expect(local.reportBug('p-web', form({ title: '', severity: '' }))).rejects.toMatchObject({
      errors: { title: expect.any(String), severity: expect.any(String) },
    })
    expect(phone.saveBugStep).not.toHaveBeenCalled()
    expect(phone.saveBugDraft).not.toHaveBeenCalled()
  })

  it('forgets the previous person’s queue when someone else signs in without a restart', async () => {
    signIn({ offline: true })
    phone.readBugs.mockResolvedValue({ bugs: [], operations: [updateOp('t-1', { title: 'Alex’s' })], syncedAt: {} })
    await useLocal().listPage(listState, 'p-web')
    expect(useLocal().pendingCount.value).toBe(1)
    useAuthStore().user = { id: 'u-6', name: 'Hana' }
    expect(useLocal().pendingCount.value).toBe(0)
  })

  it('a failed save on the phone says nothing changed', async () => {
    signIn({ offline: true })
    phone.saveBugDraft.mockRejectedValue(Object.assign(new Error('disk full'), { code: 'query_failed' }))
    await expect(useLocal().reportBug('p-web', form())).rejects.toThrow(/Couldn’t save this on your phone, so nothing changed. disk full/)
  })
})

describe('Issues & Bugs online, in the app', () => {
  it('keeps each page and each bug opened, with the changes not sent yet on top', async () => {
    signIn({ offline: false })
    api.fetchBugs.mockResolvedValue(page([bug('t-1'), bug('t-2')]))
    phone.pendingBugOperations.mockResolvedValue([updateOp('t-2', { severity: 'critical' })])
    const local = useLocal()
    const shown = await local.listPage(listState, 'p-web')
    expect(shown.items.map((b) => [b.id, b.severity, Boolean(b.pendingSync)])).toEqual([['t-1', 'major', false], ['t-2', 'critical', true]])
    await vi.waitFor(() => expect(phone.cacheBugList).toHaveBeenCalledWith('u-1', [bug('t-1'), bug('t-2')], {}, expect.any(Function)))

    api.fetchBug.mockResolvedValue(full('t-1'))
    expect(await local.loadBug('WEB-1')).toEqual(full('t-1'))
    expect(phone.cacheBug).toHaveBeenCalledWith('u-1', full('t-1'), expect.any(Function))
  })

  it('keeps the whole list now and then, every page, then the full bugs of the person', async () => {
    signIn({ offline: false })
    const first = Array.from({ length: 50 }, (_, i) => bug(`t-${100 + i}`))
    const mine = bug('t-200', { assigneeId: 'u-1', updatedAt: '2026-11-11T07:00:00.000Z' })
    api.fetchBugs.mockImplementation(async ({ page: n, size }) =>
      size === 50
        ? page(n === 0 ? first : [mine], { page: n, size: 50, totalItems: 51, totalPages: 2 })
        : page([bug('t-1')]),
    )
    phone.readBugs.mockResolvedValue({ bugs: [], operations: [], syncedAt: {} })
    api.fetchBug.mockResolvedValue(full('t-200'))
    const local = useLocal()
    await local.listPage(listState, 'p-web')
    await vi.waitFor(() => expect(phone.cacheBug).toHaveBeenCalledWith('u-1', full('t-200'), expect.any(Function)))
    expect(api.fetchBugs).toHaveBeenCalledWith({ projectId: 'p-web', sort: 'oldest', page: 1, size: 50 })
    expect(phone.cacheBugList).toHaveBeenCalledWith(
      'u-1', [...first, mine], { completeFor: ['p-web'], since: expect.any(String) }, expect.any(Function),
    )
    expect(api.fetchBug).toHaveBeenCalledTimes(1) // only the person's own bug

    // Not again within a few minutes.
    api.fetchBugs.mockClear()
    await local.listPage(listState, 'p-web')
    expect(api.fetchBugs).toHaveBeenCalledTimes(1)
  })

  it('a list that changes while it is read is kept, but nothing is forgotten', async () => {
    signIn({ offline: false, projects: { 'p-api': 'dev' } })
    let calls = 0
    api.fetchBugs.mockImplementation(async ({ size }) => {
      if (size !== 50) return page([])
      calls += 1
      return page([bug(`t-${calls}`, { projectId: 'p-api' })], { page: calls - 1, totalItems: 10 + calls, totalPages: 3 })
    })
    await useLocal().listPage(listState, 'p-api')
    await vi.waitFor(() =>
      expect(phone.cacheBugList).toHaveBeenCalledWith(
        'u-1', [expect.objectContaining({ id: 't-1' })], expect.objectContaining({ completeFor: null }), expect.any(Function),
      ),
    )
  })

  it('locks a bug with unsent changes, and reports saved on the phone; fails closed if the queue can’t be read', async () => {
    signIn({ offline: false })
    phone.pendingBugOperations.mockResolvedValue([updateOp('t-2', { title: 'Mine' })])
    const local = useLocal()
    await expect(local.assertEditable(full('t-2'))).rejects.toThrow(BUG_MESSAGES.lockedOnline)
    await local.assertEditable(full('t-1'))
    expect(local.editDenial({ ...full('t-9'), localDraft: true })).toBe(BUG_MESSAGES.lockedOnline)

    phone.pendingBugOperations.mockRejectedValue(new Error('locked'))
    await expect(local.assertEditable(full('t-1'))).rejects.toThrow(BUG_MESSAGES.unreadableOnline)
  })

  it('a detail that fails doesn’t make the whole list be read again; bugs of hidden projects aren’t kept', async () => {
    signIn({ offline: false, projects: { 'p-web': 'dev', 'p-off': 'dev' } })
    useWorkspaceStore().permissionsByProject['p-off'] = ['projects.view'] // Issues & Bugs turned off there
    const mine = bug('t-2', { assigneeId: 'u-1' })
    const hidden = bug('t-3', { projectId: 'p-off', key: 'OFF-3' })
    api.fetchBugs.mockImplementation(async ({ size }) =>
      size === 50 ? page([bug('t-1'), mine, hidden], { size: 50, totalItems: 3 }) : page([bug('t-1'), hidden]),
    )
    api.fetchBug.mockRejectedValue(new Error('timeout'))
    const local = useLocal()
    await local.listPage(listState, 'all')
    await vi.waitFor(() => expect(api.fetchBug).toHaveBeenCalledWith('WEB-2'))
    expect(phone.cacheBugList).toHaveBeenCalledWith('u-1', [bug('t-1')], {}, expect.any(Function))
    expect(phone.cacheBugList).toHaveBeenCalledWith(
      'u-1', [bug('t-1'), mine], { completeFor: ['p-web'], since: expect.any(String) }, expect.any(Function),
    )
    await new Promise((resolve) => setTimeout(resolve, 20))
    api.fetchBugs.mockClear()
    await local.listPage(listState, 'all')
    expect(api.fetchBugs).toHaveBeenCalledTimes(1) // the page only: the list was kept a moment ago
  })

  it('a key like a report’s that isn’t on the phone is asked from the server', async () => {
    signIn({ offline: false })
    phone.readBug.mockResolvedValue({ bug: null, operation: null })
    api.fetchBug.mockResolvedValue(full('t-12345678', { key: 'DRAFT-12345678' }))
    expect(await useLocal().loadBug('DRAFT-12345678')).toMatchObject({ key: 'DRAFT-12345678' })
    expect(api.fetchBug).toHaveBeenCalledWith('DRAFT-12345678')
  })

  it('opens a report saved on the phone from the phone, not the server', async () => {
    signIn({ offline: false })
    phone.readBug.mockResolvedValue({
      bug: null,
      operation: op('local-1a2b3c4d-0', 'create', { projectId: 'p-web', reporterId: 'u-1', input: { ...form(), assigneeId: null } }),
    })
    const local = useLocal()
    expect(await local.loadBug('DRAFT-1A2B3C4D')).toMatchObject({ key: 'DRAFT-1A2B3C4D', localDraft: true })
    expect(api.fetchBug).not.toHaveBeenCalled()
    expect(local.draftsIn('p-web').map((b) => b.key)).toEqual(['DRAFT-1A2B3C4D'])
    expect(local.draftsIn('p-api')).toEqual([])
  })
})
