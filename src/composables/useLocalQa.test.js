import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// The Android app (or a browser), with the server and the phone's local data faked.
const platform = vi.hoisted(() => ({ native: true }))
vi.mock('@/platform/platform.js', () => ({ isNativeApp: () => platform.native, apiBaseUrl: () => '' }))

const api = vi.hoisted(() => ({ fetchProjectQa: vi.fn(), recordTestResult: vi.fn(), createTestCase: vi.fn(), updateTestCase: vi.fn() }))
vi.mock('@/services/qaService.js', () => api)

const phone = vi.hoisted(() => ({
  cacheProjectQa: vi.fn(),
  readProjectQa: vi.fn(),
  pendingQaOperations: vi.fn(),
  saveTestResult: vi.fn(),
}))
vi.mock('@/platform/offlineQa.js', () => phone)

const { QA_MESSAGES, resultOperations } = await import('@/offline/qaChanges.js')
// Fresh modules per test (beforeEach): the queue as last read is module state.
let useLocalQa, useProjectQa, useAuthStore, useWorkspaceStore, effectScope

const alex = { id: 'u-2', name: 'Priya' }
const ROLES = {
  qa: ['projects.view', 'qa.view', 'qa.execute', 'bugs.view', 'bugs.create'],
  dev: ['projects.view', 'qa.view', 'bugs.view'],
  viewer: ['projects.view', 'qa.view'],
}
const T0 = '2026-11-10T08:00:00.000Z'
const testCase = (id, extra = {}) => ({
  id, key: `TC-${id.slice(3)}`, projectId: 'p-web', suite: 'Checkout', title: `Case ${id}`, priority: 'high', taskId: null,
  preconditions: '', steps: [{ action: 'Open', expected: 'Opens' }], updatedAt: T0, ...extra,
})
const result = (id, caseId, extra = {}) => ({
  id, testCaseId: caseId, projectId: 'p-web', status: 'failed', notes: 'x', evidence: [], bugTaskId: null,
  retestOfResultId: null, executedById: 'u-3', executedAt: T0, ...extra,
})
const bugTask = { id: 't-8', key: 'WEB-8', projectId: 'p-web', type: 'bug', status: 'qa', title: 'Bug' }
const qaData = () => ({ testCases: [testCase('tc-1'), testCase('tc-2')], results: [result('r-1', 'tc-1', { bugTaskId: 't-8' })], tasks: [bugTask] })
const pendingOp = (caseId, extra = {}) => {
  const { result: built } = resultOperations({
    testCase: testCase(caseId), previous: null, input: { status: 'passed', notes: '', links: [] }, userId: 'u-2',
    resultId: `local-${caseId}`, recordedAt: '2026-11-11T09:00:00.000Z',
  })
  return { id: `op-${caseId}`, entity: 'test_result', entityId: `local-${caseId}`, ...built, createdAt: '2026-11-11T09:00:00.000Z', ...extra }
}

let scope
function signIn({ offline, role = 'qa' }) {
  const auth = useAuthStore()
  auth.user = alex
  auth.status = 'signed-in'
  auth.mode = offline ? 'offline' : 'online'
  auth.permissions = role === 'viewer' ? [] : ['projects.work_in_own']
  useWorkspaceStore().applySnapshot({
    session: { user: alex },
    users: [alex],
    projects: [{ id: 'p-web', key: 'WEB', name: 'Web', memberIds: ['u-2'] }],
    permissionsByProject: { 'p-web': ROLES[role] },
  })
}
/** The QA Center's data as the page sets it up. */
async function qaCenter() {
  let local, qa
  scope.run(() => {
    local = useLocalQa()
    qa = useProjectQa(() => 'p-web', { local })
  })
  await vi.waitFor(() => expect(qa.status.value).not.toBe('loading'))
  return { local, qa }
}

beforeEach(async () => {
  vi.resetModules()
  ;({ useLocalQa } = await import('./useLocalQa.js'))
  ;({ useProjectQa } = await import('./useProjectQa.js'))
  ;({ useAuthStore } = await import('@/stores/authStore.js'))
  ;({ useWorkspaceStore } = await import('@/stores/workspaceStore.js'))
  ;({ effectScope } = await import('vue'))
  const { createPinia, setActivePinia } = await import('pinia')
  setActivePinia(createPinia())
  platform.native = true
  scope = effectScope()
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  for (const fn of [...Object.values(api), ...Object.values(phone)]) fn.mockReset()
  api.fetchProjectQa.mockResolvedValue(qaData())
  phone.cacheProjectQa.mockResolvedValue('2026-11-11T08:00:00.000Z')
  phone.pendingQaOperations.mockResolvedValue([])
  phone.readProjectQa.mockResolvedValue({ ...qaData(), operations: [], cachedAt: '2026-11-11T08:00:00.000Z' })
})
afterEach(() => {
  scope.stop()
  vi.unstubAllGlobals()
})

describe('the QA Center in a browser', () => {
  it('asks the server, as before, and never touches the phone', async () => {
    platform.native = false
    signIn({ offline: false })
    api.recordTestResult.mockResolvedValue({ result: result('r-2', 'tc-1', { status: 'passed' }), bugTask: null })
    const { local, qa } = await qaCenter()
    expect(qa.testCases.value).toHaveLength(2)
    await qa.recordResult('tc-1', { status: 'passed', notes: '', closeBug: true })
    expect(api.recordTestResult).toHaveBeenCalledWith('tc-1', { status: 'passed', notes: '', closeBug: true })
    expect([local.caseDenial('tc-1'), local.runDenial('p-web')]).toEqual(['', ''])
    expect(Object.values(phone).every((fn) => fn.mock.calls.length === 0)).toBe(true)
  })
})

describe('the QA Center in the app, online', () => {
  it('keeps the project’s data on the phone, with results recorded offline on top', async () => {
    signIn({ offline: false })
    phone.pendingQaOperations.mockResolvedValue([pendingOp('tc-2')])
    const { local, qa } = await qaCenter()
    await vi.waitFor(() =>
      expect(phone.cacheProjectQa).toHaveBeenCalledWith('u-2', 'p-web', qaData(), { since: expect.any(String) }, expect.any(Function)),
    )
    expect(qa.results.value.map((r) => [r.id, Boolean(r.pendingSync)])).toEqual([['r-1', false], ['local-tc-2', true]])
    expect(local.pendingCount('p-web')).toBe(1)
  })

  it('a case with results on the phone takes no new result; a bug with changes isn’t sent back or verified', async () => {
    signIn({ offline: false })
    phone.pendingQaOperations.mockResolvedValue([pendingOp('tc-2'), { id: 'op-b', entity: 'bug', entityId: 't-8', operation: 'update', payload: {} }])
    const { local, qa } = await qaCenter()
    expect(local.caseDenial('tc-2')).toBe(QA_MESSAGES.lockedOnline)
    await expect(qa.recordResult('tc-2', { status: 'passed', notes: '' })).rejects.toThrow(QA_MESSAGES.lockedOnline)
    await expect(qa.recordResult('tc-1', { status: 'passed', notes: '', closeBug: true })).rejects.toThrow(QA_MESSAGES.bugLockedOnline)
    await expect(
      qa.recordResult('tc-1', { status: 'failed', notes: 'x', handoff: { type: 'link', taskId: 't-8', reopen: true } }),
    ).rejects.toThrow(QA_MESSAGES.bugLockedOnline)
    expect(api.recordTestResult).not.toHaveBeenCalled()

    // Recording without moving the bug is fine.
    api.recordTestResult.mockResolvedValue({ result: result('r-3', 'tc-1', { status: 'passed', executedAt: '2026-11-11T10:00:00.000Z' }), bugTask: null })
    await qa.recordResult('tc-1', { status: 'passed', notes: '', closeBug: false })
    expect(api.recordTestResult).toHaveBeenCalledTimes(1)
  })

  it('records nothing when the phone’s queue can’t be read (fails closed)', async () => {
    signIn({ offline: false })
    const { qa } = await qaCenter()
    phone.pendingQaOperations.mockRejectedValue(new Error('locked'))
    await expect(qa.recordResult('tc-2', { status: 'passed', notes: '' })).rejects.toThrow(QA_MESSAGES.unreadableOnline)
    expect(api.recordTestResult).not.toHaveBeenCalled()
  })
})

describe('the QA Center in the app, offline', () => {
  it('reads the phone, never the server, with what was saved on it on top', async () => {
    signIn({ offline: true })
    phone.readProjectQa.mockResolvedValue({ ...qaData(), operations: [pendingOp('tc-2')], cachedAt: '2026-11-11T08:00:00.000Z' })
    const { local, qa } = await qaCenter()
    expect(api.fetchProjectQa).not.toHaveBeenCalled()
    expect(qa.results.value.map((r) => r.id)).toEqual(['r-1', 'local-tc-2'])
    expect(local.cachedAt('p-web')).toBe('2026-11-11T08:00:00.000Z')
    expect(local.cachedAt('p-api')).toBeNull()
    expect(local.caseDenial('tc-2')).toBe('') // offline, more runs of it are fine
  })

  it('saves a result on the phone, and shows it at once, with its bug report', async () => {
    signIn({ offline: true })
    phone.saveTestResult.mockImplementation(async (userId, caseId, input) => {
      const ops = resultOperations({ testCase: testCase(caseId), previous: null, input, userId, resultId: 'local-r9', bugId: 'local-b9aaaaaa', recordedAt: '2026-11-11T09:30:00.000Z' })
      return {
        bug: { id: 'op-b9', entity: 'bug', entityId: 'local-b9aaaaaa', ...ops.bug },
        result: { id: 'op-r9', entity: 'test_result', entityId: 'local-r9', ...ops.result },
      }
    })
    const { local, qa } = await qaCenter()
    const input = { status: 'failed', notes: ' Error 500 ', links: [], files: [], handoff: { type: 'create', title: 'Checkout fails', priority: 'high', assigneeId: null }, closeBug: false }
    const saved = await qa.recordResult('tc-2', input)
    expect(phone.saveTestResult).toHaveBeenCalledWith('u-2', 'tc-2', expect.objectContaining({ notes: 'Error 500', files: [] }), expect.any(Function))
    expect(saved.result).toMatchObject({ id: 'local-r9', status: 'failed', bugTaskId: 'local-b9aaaaaa', pendingSync: true })
    expect(saved.bugTask).toMatchObject({ key: 'DRAFT-B9AAAAAA', localDraft: true })
    expect(qa.results.value.map((r) => r.id)).toContain('local-r9')
    expect(qa.tasks.value.map((t) => t.id)).toContain('local-b9aaaaaa')
    expect(local.pendingCount('p-web')).toBe(1)
    expect(api.recordTestResult).not.toHaveBeenCalled()
  })

  it('refuses what offline can’t do, saving nothing', async () => {
    signIn({ offline: true })
    const { qa } = await qaCenter()
    await expect(qa.recordResult('tc-1', { status: 'passed', notes: '', files: [new Blob(['x'])] })).rejects.toMatchObject({ errors: { evidence: QA_MESSAGES.filesOffline } })
    await expect(qa.recordResult('tc-1', { status: 'passed', notes: '', closeBug: true })).rejects.toMatchObject({ errors: { closeBug: QA_MESSAGES.bugStepsOffline } })
    await expect(qa.recordResult('tc-1', { status: 'blocked', notes: '' })).rejects.toMatchObject({ errors: { notes: expect.any(String) } })
    await expect(
      qa.recordResult('tc-1', { status: 'failed', notes: 'x', handoff: { type: 'link', taskId: 't-404', reopen: false } }),
    ).rejects.toMatchObject({ errors: { bugTaskId: expect.any(String) } })
    expect(phone.saveTestResult).not.toHaveBeenCalled()
  })

  it('a role without qa.execute, or a viewer, records nothing offline', async () => {
    signIn({ offline: true, role: 'dev' })
    let center = await qaCenter()
    expect(center.local.runDenial('p-web')).toMatch(/doesn’t include running tests/)
    await expect(center.qa.recordResult('tc-1', { status: 'passed', notes: '' })).rejects.toThrow(/running tests/)
    scope.stop()
    scope = effectScope()
    signIn({ offline: true, role: 'viewer' })
    center = await qaCenter()
    expect(center.local.runDenial('p-web')).toBeTruthy()
    expect(phone.saveTestResult).not.toHaveBeenCalled()
  })

  it('a retest can name the bug report its failure was handed off as on the phone', async () => {
    signIn({ offline: true })
    const draft = { id: 'op-b', entity: 'bug', entityId: 'local-b1aaaaaa', operation: 'create', payload: { projectId: 'p-web', reporterId: 'u-2', input: { title: 'Fails', priority: 'high' } } }
    phone.readProjectQa.mockResolvedValue({ ...qaData(), operations: [draft], cachedAt: T0 })
    phone.saveTestResult.mockResolvedValue({ bug: null, result: { ...pendingOp('tc-1'), entityId: 'local-r5' } })
    const { qa } = await qaCenter()
    await qa.recordResult('tc-1', { status: 'failed', notes: 'Still fails', handoff: { type: 'link', taskId: 'local-b1aaaaaa', reopen: false } })
    expect(phone.saveTestResult).toHaveBeenCalledTimes(1)
  })

  it('without Issues & Bugs any more, the phone’s bugs aren’t shown offline', async () => {
    signIn({ offline: true })
    useWorkspaceStore().permissionsByProject['p-web'] = ['projects.view', 'qa.view', 'qa.execute']
    const { qa } = await qaCenter()
    expect(qa.tasks.value).toEqual([])
    expect(qa.results.value[0].bugTaskId).toBeNull()
  })

  it('a failed save on the phone says nothing changed', async () => {
    signIn({ offline: true })
    phone.saveTestResult.mockRejectedValue(Object.assign(new Error('disk full'), { code: 'query_failed' }))
    const { qa } = await qaCenter()
    await expect(qa.recordResult('tc-1', { status: 'passed', notes: '' })).rejects.toThrow(/nothing changed. disk full/)
    expect(qa.results.value.map((r) => r.id)).toEqual(['r-1'])
  })
})
