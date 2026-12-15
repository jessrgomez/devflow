/*
 * The DevFlow Demo's server, inside the app: http.js hands it every request in the demo build instead
 * of sending it, so nothing leaves the phone. It answers like the API (same paths, same JSON, the same
 * user-facing errors) from the demo data (mockData.js), and keeps changes in memory until the app is
 * closed or the data is reset.
 *
 * Permissions follow what the API sent each demo person (captured), so the screens show what an admin,
 * a manager, a member or a viewer would see. That is for trying the screens, not security: everything
 * here runs on the phone.
 */
import { ApiError } from '@/services/http.js'
import { toHandoffPayload, validateHandoffForm } from '@/utils/handoffValidation.js'
import { checkMeetingLink, isSafeMeetingLink } from '@/utils/meetingLink.js'
import { isWeekdayIn, occurrencesBetween, REPEATS } from '@/utils/meetingOccurrences.js'
import { isValidTimeZone } from '@/utils/meetingValidation.js'
import { createDemoData, PERSONAS } from './mockData.js'
import { DEMO_EMAIL, DEMO_PASSWORD } from './demoMode.js'

/** Sees every project, not only their own (ProjectAccess.seesEveryProject). */
const EVERY_PROJECT = 'projects.work_in_any'
const BUG_PAGE_MAX = 50
const BOARD_STATUS = {
  open: 'todo', triaged: 'todo', in_progress: 'in_progress', ready_for_qa: 'qa', qa_testing: 'qa', verified: 'done', closed: 'done',
}
/** A bug moved on the board: the workflow status it lands in (the board column's first). */
const STATUS_FROM_BOARD = { todo: 'open', in_progress: 'in_progress', in_review: 'in_progress', qa: 'ready_for_qa', done: 'verified' }
const OPEN_GROUP = ['open', 'triaged']
const IN_PROGRESS_GROUP = ['in_progress', 'ready_for_qa', 'qa_testing']
const RESOLVED_GROUP = ['verified', 'closed']
const STATUS_LABELS = {
  open: 'Open', triaged: 'Triaged', in_progress: 'In progress', ready_for_qa: 'Ready for QA', qa_testing: 'QA testing',
  verified: 'Verified', closed: 'Closed',
}
const TASK_STATUS_LABELS = { todo: 'To do', in_progress: 'In progress', in_review: 'In review', qa: 'In QA', done: 'Done' }
const SEVERITY_ORDER = { critical: 0, major: 1, minor: 2, trivial: 3 }
const BUG_ACTIONS = [
  { key: 'triage', from: ['open'], to: 'triaged', summary: 'triaged the bug' },
  { key: 'start', from: ['triaged'], to: 'in_progress', summary: 'started work' },
  { key: 'submit_for_qa', from: ['in_progress'], to: 'ready_for_qa', summary: 'marked the fix ready for QA', note: 'Describe the fix, so QA knows what to test.' },
  { key: 'start_qa', from: ['ready_for_qa'], to: 'qa_testing', summary: 'started QA testing' },
  { key: 'pass_qa', from: ['qa_testing'], to: 'verified', summary: 'verified the fix', note: 'Describe how you verified the fix.' },
  { key: 'fail_qa', from: ['ready_for_qa', 'qa_testing'], to: 'in_progress', summary: 'failed QA', note: 'Describe what still fails.' },
  { key: 'close', from: ['verified'], to: 'closed', summary: 'closed the bug' },
  { key: 'reopen', from: ['verified', 'closed'], to: 'open', summary: 'reopened the bug' },
]
const TASK_FIELDS = ['title', 'description', 'type', 'status', 'priority', 'assigneeId', 'dueDate', 'storyPoints', 'sprintId', 'releaseId']
const BUG_FIELDS = ['severity', 'stepsToReproduce', 'expectedResult', 'actualResult', 'environment', 'browserDevice']

let data = createDemoData()
let userId = null
let preview = 'none'
let seq = 0
let clock = () => Date.now()

// ----------------------------------------------------------------------------------- the controls

/** Back to the demo data as it started (the Reset Demo Data button). Whoever is signed in stays. */
export function resetDemoData() {
  data = createDemoData(clock())
}

/** The demo people you can switch to (Settings › Demo), with the one signed in. */
export function demoPersonas() {
  return data.personas.map((p) => ({ ...p, current: p.userId === userId }))
}

/** Signs in as another demo person (a different role), keeping the data as it is. */
export function switchPersona(personaUserId) {
  if (!data.sessions[personaUserId]) throw new Error(`Unknown demo person ${personaUserId}`)
  userId = personaUserId
}

/** Previews a state on every page: 'none', 'loading', 'error' or 'save-error' (like the dev-only ?simulate=). */
export function setDemoPreview(value) {
  preview = value
}
export const demoPreview = () => preview

/** For tests: the time the demo runs at, a fresh start, and no waiting. */
export function setUpForTests({ now }) {
  clock = () => now
  data = createDemoData(now)
  userId = null
  preview = 'none'
  delay = 0
}

// -------------------------------------------------------------------------------------- helpers

let delay = 180
const sleep = (ms) => (ms ? new Promise((resolve) => setTimeout(resolve, ms)) : Promise.resolve())
const nowIso = () => new Date(clock()).toISOString()
const newId = (prefix) => `${prefix}-demo-${++seq}`
const copy = (value) => (value === undefined ? null : structuredClone(value))

function problem(status, detail, { errors = {}, code = null } = {}) {
  return new ApiError(detail, { status, errors, code })
}
const invalid = (errors) => problem(400, Object.values(errors)[0], { errors, code: 'validation_failed' })
const notFound = (what = 'This item') => problem(404, `${what} doesn’t exist, or you can’t see it.`, { code: 'not_found' })
const forbidden = (detail = 'You don’t have permission to do this.') => problem(403, detail, { code: 'forbidden' })

function signedInUser() {
  if (!userId) throw problem(401, 'Your session ended. Sign in again to continue.', { code: 'unauthenticated' })
  return userId
}
const workspacePermissions = (uid) => data.sessions[uid]?.permissions ?? []
const userById = (id) => data.users.find((u) => u.id === id)
const project = (id) => data.projects.find((p) => p.id === id)
const sessionUser = (uid) => {
  const { canWork, ...user } = userById(uid)
  void canWork
  return user
}

function seesProject(uid, p) {
  return Boolean(p) && (workspacePermissions(uid).includes(EVERY_PROJECT) || p.memberIds.includes(uid))
}
/** What `uid` may do in project `p` (as the API sent it; for a project made in the demo, their widest set). */
function permissionsIn(uid, p) {
  if (!seesProject(uid, p)) return []
  const captured = data.projectPermissions[uid] ?? {}
  if (captured[p.id]) return captured[p.id]
  return Object.values(captured).reduce((widest, keys) => (keys.length > widest.length ? keys : widest), ['projects.view'])
}
const can = (uid, p, key) => permissionsIn(uid, p).includes(key)
const visibleProjects = (uid) => data.projects.filter((p) => seesProject(uid, p))
function canWorkIn(uid, p) {
  const perms = workspacePermissions(uid)
  return perms.includes('projects.work_in_any') || (perms.includes('projects.work_in_own') && p.memberIds.includes(uid))
}

function requireProject(uid, projectId, view = 'projects.view') {
  const p = project(projectId)
  if (!seesProject(uid, p)) throw notFound('This project')
  if (!can(uid, p, view)) throw forbidden('You don’t have access to this part of the project.')
  return p
}
function requireTask(uid, taskId) {
  const task = data.tasks.find((t) => t.id === taskId)
  if (!task || !seesProject(uid, project(task.projectId))) throw notFound('This task')
  return task
}
function requireBug(uid, key) {
  const task = data.tasks.find((t) => t.key === key && t.type === 'bug')
  if (!task) throw notFound('This bug')
  requireProject(uid, task.projectId, 'bugs.view')
  return task
}

function record(projectId, type, action, target, extra = {}) {
  data.activity.unshift({ id: newId('a'), projectId, type, actorId: userId, action, target, ...extra, createdAt: nowIso() })
}
function touch(task) {
  task.updatedAt = nowIso()
  task.version = (task.version ?? 0) + 1
}
function checkTitle(title, field = 'title') {
  const value = String(title ?? '').trim()
  if (!value) return { [field]: 'Enter a title.' }
  if (value.length < 3) return { [field]: 'Use at least 3 characters.' }
  if (value.length > 200) return { [field]: `Keep the title under 200 characters (now ${value.length}).` }
  return null
}

// ------------------------------------------------------------------------------- shaped answers

function bugResponse(uid, task) {
  const bug = data.bugs[task.id]
  const p = project(task.projectId)
  const related = bug.relatedTaskId ? data.tasks.find((t) => t.id === bug.relatedTaskId) : null
  return {
    id: task.id, key: task.key, projectId: task.projectId, title: task.title, description: task.description,
    status: bug.status, boardStatus: task.status, severity: bug.severity, priority: task.priority,
    stepsToReproduce: bug.stepsToReproduce, expectedResult: bug.expectedResult, actualResult: bug.actualResult,
    environment: bug.environment, browserDevice: bug.browserDevice, assigneeId: task.assigneeId,
    reporterId: task.reporterId, qaTesterId: bug.qaTesterId,
    relatedTask: related ? { id: related.id, key: related.key, title: related.title, type: related.type, status: related.status } : null,
    reopenCount: bug.reopenCount, statusChangedAt: bug.statusChangedAt, closedAt: bug.closedAt,
    createdAt: task.createdAt, updatedAt: task.updatedAt, attachments: bug.attachments,
    availableActions: canWorkIn(uid, p) ? BUG_ACTIONS.filter((a) => !bugDenial(uid, task, a)).map((a) => a.key) : [],
    canEdit: can(uid, p, 'bugs.update') && bug.status !== 'closed',
    version: task.version,
  }
}

/** Why `uid` can't take bug action `action` now (BugWorkflow.denial), or null. */
function bugDenial(uid, task, action) {
  const bug = data.bugs[task.id]
  const p = project(task.projectId)
  if (!action.from.includes(bug.status)) {
    return { status: 409, message: `This bug is ${STATUS_LABELS[bug.status].toLowerCase()} now.` }
  }
  const isAssignee = task.assigneeId === uid
  const fixers = new Set((data.bugHistory[task.id] ?? [])
    .filter((e) => e.toStatus === 'in_progress' || e.toStatus === 'ready_for_qa').map((e) => e.actorId))
  const workedOnFix = isAssignee || fixers.has(uid)
  const has = (key) => can(uid, p, key)
  const hasOrOwns = (key, owns) => has(key) || (owns && has('bugs.update'))
  const no = (message) => ({ status: 403, message })
  switch (action.key) {
    case 'triage': return has('bugs.triage') ? null : no('Only the project’s Project Manager, Team Lead or Tech Lead, managers and admins can triage bugs.')
    case 'start':
      if (!task.assigneeId) return { status: 400, message: 'Assign someone to this bug before starting work.' }
      return hasOrOwns('bugs.triage', isAssignee) ? null : no('Only the assignee or a lead can start work on this bug.')
    case 'submit_for_qa': return hasOrOwns('bugs.triage', isAssignee) ? null : no('Only the assignee or a lead can send this fix to QA.')
    case 'start_qa':
    case 'pass_qa':
      if (workedOnFix) return no('You worked on this fix, so someone else has to test it.')
      return has('bugs.verify') ? null : no('Only the project’s QA Engineers, Team Lead or Tech Lead can test and verify fixes.')
    case 'close': return hasOrOwns('bugs.close', task.reporterId === uid) ? null : no('Only the reporter or a lead can close this bug.')
    case 'reopen': return has('bugs.reopen') ? null : no('You can’t reopen bugs in this project.')
    case 'fail_qa': return hasOrOwns('bugs.verify', isAssignee) ? null : no('Only QA, the project’s Team Lead or Tech Lead, or the assignee can send this fix back.')
    default: return no('This isn’t a bug action.')
  }
}

function conversationSummary(uid, key) {
  const messages = data.messages[key] ?? []
  const lastReadAt = data.readMarkers[uid]?.[key] ?? null
  const unread = messages.filter((m) => m.authorId !== uid && (!lastReadAt || m.createdAt > lastReadAt))
  return {
    messageCount: messages.length,
    lastMessageAt: messages.at(-1)?.createdAt ?? null,
    unreadCount: unread.length,
    unreadMentionCount: unread.filter((m) => m.mentionIds?.includes(uid)).length,
  }
}
const seesChannel = (uid, channel) =>
  !channel.isPrivate || channel.memberIds.includes(uid) || workspacePermissions(uid).includes(EVERY_PROJECT)
const newestFirst = (field) => (a, b) => String(b[field]).localeCompare(String(a[field]))

function projectStats(p) {
  const tasks = data.tasks.filter((t) => t.projectId === p.id)
  const done = tasks.filter((t) => t.status === 'done').length
  return {
    projectId: p.id,
    totalCount: tasks.length,
    openCount: tasks.length - done,
    doneCount: done,
    openBugCount: tasks.filter((t) => t.type === 'bug' && !RESOLVED_GROUP.includes(data.bugs[t.id]?.status)).length,
  }
}

function latestResults(projectId) {
  const latest = new Map()
  for (const result of data.testResults.filter((r) => r.projectId === projectId)) {
    const seen = latest.get(result.testCaseId)
    if (!seen || result.executedAt > seen.executedAt) latest.set(result.testCaseId, result)
  }
  return latest
}

function qaSummary(projectId) {
  const cases = data.testCases.filter((tc) => tc.projectId === projectId)
  if (cases.length === 0) return null
  const latest = latestResults(projectId)
  const counts = { passed: 0, failed: 0, blocked: 0, notRun: 0 }
  for (const tc of cases) {
    const status = latest.get(tc.id)?.status
    if (status) counts[status] += 1
    else counts.notRun += 1
  }
  const runs = data.testResults.filter((r) => r.projectId === projectId).map((r) => r.executedAt).sort()
  return { ...counts, lastRunAt: runs.at(-1) ?? null }
}

function page(items, pageNumber, size, extra = {}) {
  const start = pageNumber * size
  return {
    items: items.slice(start, start + size), page: pageNumber, size,
    totalItems: items.length, totalPages: Math.ceil(items.length / size), ...extra,
  }
}

function newTask(uid, p, fields) {
  data.numbers.tasks[p.id] = (data.numbers.tasks[p.id] ?? 0) + 1
  const at = nowIso()
  const task = {
    id: newId('t'), key: `${p.key}-${data.numbers.tasks[p.id]}`, projectId: p.id,
    sprintId: data.sprints[p.id]?.id ?? null, releaseId: null,
    title: String(fields.title).trim(), description: fields.description?.trim() ?? '',
    type: fields.type ?? 'task', status: fields.status ?? 'todo', priority: fields.priority ?? 'medium',
    assigneeId: fields.assigneeId || null, dueDate: fields.dueDate || null, storyPoints: fields.storyPoints ?? null,
    reporterId: uid, createdAt: at, updatedAt: at, version: 0,
  }
  data.tasks.push(task)
  return task
}

function newBug(uid, p, input) {
  const task = newTask(uid, p, { ...input, type: 'bug', status: 'todo' })
  data.bugs[task.id] = {
    status: 'open', severity: input.severity ?? 'major',
    stepsToReproduce: input.stepsToReproduce ?? '', expectedResult: input.expectedResult ?? '',
    actualResult: input.actualResult ?? '', environment: input.environment ?? null, browserDevice: input.browserDevice ?? '',
    qaTesterId: null, relatedTaskId: input.relatedTaskId || null, reopenCount: 0, statusChangedAt: task.createdAt,
    closedAt: null, attachments: [],
  }
  data.bugHistory[task.id] = [{ id: newId('be'), actorId: uid, type: 'created', fromStatus: null, toStatus: 'open', summary: 'reported the bug', note: '', createdAt: task.createdAt }]
  record(p.id, 'bug_reported', 'reported', task.key, { detail: task.title })
  return task
}

function moveBug(uid, task, to, summary, note = '') {
  const bug = data.bugs[task.id]
  const from = bug.status
  bug.status = to
  bug.statusChangedAt = nowIso()
  task.status = BOARD_STATUS[to]
  if (to === 'qa_testing') bug.qaTesterId = uid
  if (to === 'closed') bug.closedAt = nowIso()
  if (to === 'open' && (from === 'verified' || from === 'closed')) {
    bug.reopenCount += 1
    bug.closedAt = null
  }
  touch(task)
  data.bugHistory[task.id].push({ id: newId('be'), actorId: uid, type: 'transition', fromStatus: from, toStatus: to, summary, note, createdAt: nowIso() })
  record(task.projectId, 'status_change', 'moved', task.key, { detail: `to ${STATUS_LABELS[to]}` })
}

async function readResultBody(body) {
  if (!(body instanceof FormData)) return { fields: body ?? {}, files: [] }
  const result = body.get('result')
  const fields = result ? JSON.parse(await result.text()) : {}
  return { fields, files: body.getAll('files') }
}

/** A file kept only as its name and size; its link shows the "can't open files" message, like the app. */
function fileRecord(file, extra = {}) {
  const id = newId('f')
  return { id, name: file.name, url: `/api/demo-files/${id}`, contentType: file.type || 'application/octet-stream', size: file.size, ...extra }
}

function mentionsIn(text, p) {
  const members = data.users.filter((u) => p.memberIds.includes(u.id))
  return members.filter((u) => text.includes(`@${u.name}`)).map((u) => u.id)
}

function search(uid, query, limit) {
  const text = query.trim().toLowerCase()
  const hit = (...values) => values.some((v) => String(v ?? '').toLowerCase().includes(text))
  const projects = visibleProjects(uid)
  const byId = new Map(projects.map((p) => [p.id, p]))
  const results = []
  const truncated = []
  const add = (type, items) => {
    if (items.length > limit) truncated.push(type)
    results.push(...items.slice(0, limit))
  }
  const taskResult = (type) => (t) => {
    const assignee = userById(t.assigneeId)
    return {
      type, id: t.id, key: t.key, title: t.title,
      subtitle: [byId.get(t.projectId)?.name, assignee ? assignee.name : 'Unassigned'].filter(Boolean).join(' · '),
      status: t.status, projectKey: byId.get(t.projectId)?.key ?? null,
    }
  }
  const tasks = data.tasks.filter((t) => byId.has(t.projectId) && hit(t.key, t.title, t.description))
  add('task', tasks.filter((t) => t.type !== 'bug').map(taskResult('task')))
  add('bug', tasks.filter((t) => t.type === 'bug' && can(uid, byId.get(t.projectId), 'bugs.view')).map(taskResult('bug')))
  add('project', projects.filter((p) => hit(p.key, p.name, p.description)).map((p) => ({
    type: 'project', id: p.id, key: p.key, title: p.name, subtitle: p.description, status: null, projectKey: p.key,
  })))
  const seesEveryone = workspacePermissions(uid).includes(EVERY_PROJECT)
  const coworkers = new Set(projects.flatMap((p) => p.memberIds))
  add('person', data.users.filter((u) => u.active && !u.removed && (seesEveryone || coworkers.has(u.id)) && hit(u.name, u.email, u.title))
    .map((u) => ({ type: 'person', id: u.id, key: null, title: u.name, subtitle: [u.title, u.email].filter(Boolean).join(' · '), status: u.role, projectKey: null })))
  add('testCase', data.testCases.filter((tc) => byId.has(tc.projectId) && can(uid, byId.get(tc.projectId), 'qa.view') && hit(tc.key, tc.title, tc.suite))
    .map((tc) => ({ type: 'testCase', id: tc.id, key: tc.key, title: tc.title, subtitle: [byId.get(tc.projectId).name, tc.suite].filter(Boolean).join(' · '), status: null, projectKey: byId.get(tc.projectId).key })))
  add('release', data.releases.filter((r) => byId.has(r.projectId) && can(uid, byId.get(r.projectId), 'releases.view') && hit(r.version, r.name))
    .map((r) => ({ type: 'release', id: r.id, key: r.version, title: r.name ? `v${r.version} · ${r.name}` : `v${r.version}`, subtitle: byId.get(r.projectId).name, status: r.status, projectKey: byId.get(r.projectId).key })))
  return { query: query.trim(), results, total: results.length, truncated }
}

// --------------------------------------------------------------------------------------- routes

const routes = []
const route = (method, pattern, handler) => {
  const names = []
  const regex = new RegExp(`^${pattern.replace(/:(\w+)/g, (_, name) => { names.push(name); return '([^/]+)' })}$`)
  routes.push({ method, pattern, regex, names, handler })
}

// Signing in and out
route('GET', '/auth/session', () => (userId
  ? { authenticated: true, user: sessionUser(userId), permissions: workspacePermissions(userId) }
  : { authenticated: false, user: null, permissions: [] }))
route('POST', '/auth/login', ({ body }) => {
  const email = String(body?.email ?? '').trim().toLowerCase()
  const persona = email === DEMO_EMAIL ? data.personas[0] : data.personas.find((p) => p.email === email)
  if (!persona || body?.password !== DEMO_PASSWORD) {
    throw problem(401, 'The email or password is incorrect.', { code: 'bad_credentials' })
  }
  userId = persona.userId
  return { authenticated: true, user: sessionUser(userId), permissions: workspacePermissions(userId) }
})
route('POST', '/auth/logout', () => {
  userId = null
  return null
})
route('PUT', '/auth/password', () => null)

// The workspace
// Emails of others only for those who may see accounts (users.view), like the API.
const withEmails = (uid, users) => (workspacePermissions(uid).includes('users.view')
  ? users
  : users.map((u) => (u.id === uid ? u : { ...u, email: null })))
route('GET', '/users', ({ uid }) => withEmails(uid, data.users))
route('GET', '/workspace', () => data.workspace)
route('GET', '/projects', ({ uid }) => visibleProjects(uid))
route('GET', '/projects/permissions', ({ uid }) => Object.fromEntries(visibleProjects(uid).map((p) => [p.id, permissionsIn(uid, p)])))
route('GET', '/projects/stats', ({ uid }) => visibleProjects(uid).map(projectStats))
route('GET', '/me/preferences', ({ uid }) => data.preferences[uid])
route('PATCH', '/me/preferences', ({ uid, body }) => Object.assign(data.preferences[uid], body))
route('PATCH', '/me', ({ uid, body }) => {
  const user = userById(uid)
  if (body.name !== undefined) {
    const name = String(body.name).trim()
    if (name.length < 2) throw invalid({ name: 'Enter your name.' })
    user.name = name
    user.initials = name.split(/\s+/).map((w) => w[0]).join('').slice(0, 2).toUpperCase()
  }
  if (body.title !== undefined) user.title = String(body.title).trim()
  for (const list of Object.values(data.accounts)) {
    const account = list.find((a) => a.id === uid)
    if (account) Object.assign(account, { name: user.name, initials: user.initials, title: user.title })
  }
  return sessionUser(uid)
})
route('GET', '/notifications', ({ uid }) => data.notifications[uid] ?? [])
route('PATCH', '/notifications', ({ uid, body }) => {
  const ids = new Set(body?.ids ?? [])
  for (const n of data.notifications[uid] ?? []) if (ids.has(n.id)) n.read = body.read !== false
  return { ids: [...ids] }
})
route('GET', '/search', ({ uid, query }) => search(uid, query.get('q') ?? '', Number(query.get('limit') ?? 5)))

// Projects
route('POST', '/projects', ({ uid, body }) => {
  if (!workspacePermissions(uid).includes('projects.create')) throw forbidden('You can’t create projects.')
  const name = String(body?.name ?? '').trim()
  const key = String(body?.key ?? '').trim().toUpperCase()
  const errors = {}
  if (name.length < 3) errors.name = 'Use at least 3 characters for the name.'
  if (!/^[A-Z][A-Z0-9]{1,9}$/.test(key)) errors.key = 'Use 2 to 10 letters or digits, starting with a letter.'
  else if (data.projects.some((p) => p.key === key)) errors.key = 'Another project already uses this key.'
  if (Object.keys(errors).length) throw invalid(errors)
  const memberIds = [...new Set([uid, ...(body.memberIds ?? [])])]
  const created = {
    id: newId('p'), key, name, description: String(body.description ?? '').trim(), color: body.color || '#0070b8',
    memberIds, memberRoles: {}, memberRestrictions: {},
  }
  data.projects.push(created)
  data.sprints[created.id] = null
  data.numbers.tasks[created.id] = 0
  return created
})
route('PATCH', '/projects/:id', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id)
  if (!can(uid, p, 'projects.update') && !can(uid, p, 'settings.manage_project')) throw forbidden('You can’t change this project.')
  if (body.meetingUrl !== undefined) {
    // The call link (ProjectService): settings.manage_project only, a link MeetingLinks accepts, "" or null removes it.
    const url = String(body.meetingUrl ?? '').trim()
    if (url !== (p.meetingUrl ?? '') && !can(uid, p, 'settings.manage_project')) {
      throw forbidden('Only managers, admins and the project’s Project Manager can change its call link.')
    }
    const problemText = url ? checkMeetingLink(url) : ''
    if (problemText) throw invalid({ meetingUrl: problemText })
    p.meetingUrl = url || null
  }
  for (const field of ['name', 'description', 'color']) if (body[field] !== undefined) p[field] = body[field]
  return p
})
route('PUT', '/projects/:id/members', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id)
  if (!can(uid, p, 'projects.manage_members')) throw forbidden('You can’t change who works on this project.')
  const members = body?.members ?? []
  p.memberIds = members.map((m) => m.userId)
  p.memberRoles = Object.fromEntries(members.filter((m) => m.projectRole).map((m) => [m.userId, m.projectRole]))
  p.memberRestrictions = Object.fromEntries(members.filter((m) => m.restrictions?.length).map((m) => [m.userId, m.restrictions]))
  return p
})
route('GET', '/projects/:id/members', ({ uid, params }) => {
  const p = requireProject(uid, params.id)
  return withEmails(uid, p.memberIds.map(userById).filter(Boolean))
})
route('GET', '/projects/:id/sprints/current', ({ uid, params }) => {
  requireProject(uid, params.id)
  return data.sprints[params.id] ?? null
})
route('GET', '/projects/:id/activity', ({ uid, params, query }) => {
  requireProject(uid, params.id)
  const limit = Number(query.get('limit') ?? 20)
  return data.activity.filter((a) => a.projectId === params.id).sort((a, b) => b.createdAt.localeCompare(a.createdAt)).slice(0, limit)
})

// Tasks
route('GET', '/projects/:id/tasks', ({ uid, params }) => {
  requireProject(uid, params.id)
  return data.tasks.filter((t) => t.projectId === params.id)
})
route('GET', '/tasks', ({ uid, query }) => {
  const assigneeId = query.get('assigneeId')
  return data.tasks.filter((t) => t.assigneeId === assigneeId && seesProject(uid, project(t.projectId)))
    .sort(newestFirst('updatedAt'))
})
route('GET', '/tasks/:id', ({ uid, params }) => requireTask(uid, params.id))
route('POST', '/projects/:id/tasks', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id)
  if (!can(uid, p, 'tasks.create')) throw forbidden('You can’t create tasks in this project.')
  const errors = checkTitle(body?.title)
  if (errors) throw invalid(errors)
  if (body.type === 'bug') return newBug(uid, p, body)
  const task = newTask(uid, p, body)
  record(p.id, 'task_created', 'created', task.key, { detail: task.title })
  return task
})
route('PATCH', '/tasks/:id', ({ uid, params, body }) => {
  const task = requireTask(uid, params.id)
  const p = project(task.projectId)
  if (!can(uid, p, 'tasks.update') && !(task.assigneeId === uid && canWorkIn(uid, p))) {
    throw forbidden('You can’t change tasks in this project.')
  }
  if (body.title !== undefined) {
    const errors = checkTitle(body.title)
    if (errors) throw invalid(errors)
  }
  const before = task.status
  for (const field of TASK_FIELDS) if (body[field] !== undefined) task[field] = typeof body[field] === 'string' ? body[field].trim() || (field === 'description' ? '' : null) : body[field]
  if (task.status !== before && data.bugs[task.id]) {
    const status = STATUS_FROM_BOARD[task.status]
    task.status = before
    moveBug(uid, task, status, 'moved the bug on the board')
    return task
  }
  touch(task)
  if (task.status !== before) record(p.id, 'status_change', 'moved', task.key, { detail: `to ${TASK_STATUS_LABELS[task.status]}` })
  return task
})
route('GET', '/tasks/:id/git-links', ({ uid, params }) => {
  requireTask(uid, params.id)
  return data.gitLinks.filter((g) => g.taskId === params.id)
    .sort((a, b) => newestFirst('updatedAt')(a, b) || b.id.localeCompare(a.id))
})
// Dev → QA handoffs (backend HandoffService): stories and tasks only; whoever may edit tasks writes them.
route('GET', '/tasks/:id/handoff', ({ uid, params }) => {
  const task = requireTask(uid, params.id)
  return task.type === 'bug' ? null : (data.handoffs.find((h) => h.taskId === task.id) ?? null)
})
route('PUT', '/tasks/:id/handoff', ({ uid, params, body }) => {
  const task = requireTask(uid, params.id)
  const p = project(task.projectId)
  if (!canWorkIn(uid, p) || !can(uid, p, 'tasks.update')) throw forbidden('You can’t edit tasks in this project.')
  if (task.type === 'bug') throw invalid({ task: 'Bugs carry their own steps to reproduce, so they don’t need a QA handoff.' })
  const values = {
    whatChanged: String(body?.whatChanged ?? ''), howToTest: String(body?.howToTest ?? ''),
    environment: body?.environment || '', notes: String(body?.notes ?? ''),
  }
  const errors = validateHandoffForm(values)
  if (Object.keys(errors).length) throw invalid(errors)
  const existing = data.handoffs.find((h) => h.taskId === task.id)
  const handoff = { taskId: task.id, projectId: p.id, ...toHandoffPayload(values), writtenById: uid, writtenAt: nowIso() }
  if (existing) Object.assign(existing, handoff)
  else data.handoffs.push(handoff)
  record(p.id, 'handoff', existing ? 'updated the QA handoff of' : 'handed over', task.key, existing ? {} : { detail: 'to QA' })
  return handoff
})
route('GET', '/projects/:id/handoffs', ({ uid, params }) => {
  requireProject(uid, params.id)
  const bugIds = new Set(data.tasks.filter((t) => t.projectId === params.id && t.type === 'bug').map((t) => t.id))
  return data.handoffs.filter((h) => h.projectId === params.id && !bugIds.has(h.taskId))
})
route('GET', '/tasks/:id/test-results', ({ uid, params }) => {
  requireTask(uid, params.id)
  return data.testResults.filter((r) => r.bugTaskId === params.id).map((result) => {
    const tc = data.testCases.find((c) => c.id === result.testCaseId)
    return { result, testCaseKey: tc?.key ?? null, testCaseTitle: tc?.title ?? null }
  })
})

// Issues & Bugs
route('GET', '/bugs', ({ uid, query }) => {
  const scope = query.get('projectId')
  if (!scope) throw invalid({ projectId: 'Choose a project, or all projects.' })
  const projectIds = scope === 'all'
    ? visibleProjects(uid).filter((p) => can(uid, p, 'bugs.view')).map((p) => p.id)
    : [requireProject(uid, scope, 'bugs.view').id]
  const inScope = data.tasks.filter((t) => t.type === 'bug' && projectIds.includes(t.projectId))
  const text = query.get('q')?.trim().toLowerCase()
  const [status, severity, priority, assigneeId] = ['status', 'severity', 'priority', 'assigneeId'].map((k) => query.get(k) || null)
  const items = inScope.filter((t) => {
    const bug = data.bugs[t.id]
    if (text && ![t.key, t.title, t.description].some((v) => String(v ?? '').toLowerCase().includes(text))) return false
    if (status && bug.status !== status) return false
    if (severity && bug.severity !== severity) return false
    if (priority && t.priority !== priority) return false
    if (assigneeId === 'unassigned' ? t.assigneeId : assigneeId && t.assigneeId !== assigneeId) return false
    return true
  })
  const number = (t) => Number(t.key.split('-')[1])
  const sorts = {
    newest: (a, b) => b.createdAt.localeCompare(a.createdAt) || number(b) - number(a),
    oldest: (a, b) => a.createdAt.localeCompare(b.createdAt) || number(a) - number(b),
    severity: (a, b) => SEVERITY_ORDER[data.bugs[a.id].severity] - SEVERITY_ORDER[data.bugs[b.id].severity] || b.updatedAt.localeCompare(a.updatedAt),
    updated: (a, b) => b.updatedAt.localeCompare(a.updatedAt),
  }
  items.sort(sorts[query.get('sort')] ?? sorts.newest)
  const statuses = inScope.map((t) => data.bugs[t.id].status)
  const counts = {
    total: statuses.length,
    open: statuses.filter((s) => OPEN_GROUP.includes(s)).length,
    inProgress: statuses.filter((s) => IN_PROGRESS_GROUP.includes(s)).length,
    resolved: statuses.filter((s) => RESOLVED_GROUP.includes(s)).length,
  }
  const summaries = items.map((t) => ({
    id: t.id, key: t.key, projectId: t.projectId, title: t.title, status: data.bugs[t.id].status,
    severity: data.bugs[t.id].severity, priority: t.priority, assigneeId: t.assigneeId, reporterId: t.reporterId,
    createdAt: t.createdAt, updatedAt: t.updatedAt, version: t.version,
  }))
  return page(summaries, Math.max(0, Number(query.get('page') ?? 0)), Math.min(BUG_PAGE_MAX, Math.max(1, Number(query.get('size') ?? 20))), { counts })
})
route('GET', '/bugs/:key', ({ uid, params }) => bugResponse(uid, requireBug(uid, params.key)))
route('GET', '/bugs/:key/history', ({ uid, params }) => data.bugHistory[requireBug(uid, params.key).id])
route('POST', '/projects/:id/bugs', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id, 'bugs.view')
  if (!can(uid, p, 'bugs.create')) throw forbidden('You can’t report bugs in this project.')
  const errors = checkTitle(body?.title)
  if (errors) throw invalid(errors)
  return bugResponse(uid, newBug(uid, p, body))
})
route('PATCH', '/bugs/:key', ({ uid, params, body }) => {
  const task = requireBug(uid, params.key)
  const bug = data.bugs[task.id]
  if (!can(uid, project(task.projectId), 'bugs.update') || bug.status === 'closed') throw forbidden('You can’t edit this bug.')
  if (body.title !== undefined) {
    const errors = checkTitle(body.title)
    if (errors) throw invalid(errors)
    task.title = body.title.trim()
  }
  for (const field of ['description', 'priority', 'assigneeId']) if (body[field] !== undefined) task[field] = body[field] || (field === 'description' ? '' : null)
  for (const field of BUG_FIELDS) if (body[field] !== undefined) bug[field] = body[field]
  if (body.relatedTaskId !== undefined) bug.relatedTaskId = body.relatedTaskId || null
  touch(task)
  data.bugHistory[task.id].push({ id: newId('be'), actorId: uid, type: 'edited', fromStatus: null, toStatus: null, summary: 'edited the bug', note: '', createdAt: nowIso() })
  return bugResponse(uid, task)
})
route('POST', '/bugs/:key/transitions', ({ uid, params, body }) => {
  const task = requireBug(uid, params.key)
  const action = BUG_ACTIONS.find((a) => a.key === body?.action)
  if (!action) throw invalid({ action: 'Choose what to do with this bug.' })
  const denial = bugDenial(uid, task, action)
  if (denial) throw problem(denial.status, denial.message, { code: denial.status === 409 ? 'invalid_state' : null })
  const note = String(body.note ?? '').trim()
  if (action.note && !note) throw invalid({ note: action.note })
  moveBug(uid, task, action.to, action.summary, note)
  return bugResponse(uid, task)
})
route('POST', '/bugs/:key/attachments', ({ uid, params, body }) => {
  const task = requireBug(uid, params.key)
  const files = body instanceof FormData ? body.getAll('files') : []
  const added = files.map((file) => fileRecord(file, { uploadedById: uid, createdAt: nowIso() }))
  data.bugs[task.id].attachments.push(...added)
  return added
})

// QA Center
route('GET', '/projects/:id/test-cases', ({ uid, params }) => {
  requireProject(uid, params.id, 'qa.view')
  return data.testCases.filter((tc) => tc.projectId === params.id)
})
route('GET', '/projects/:id/test-results', ({ uid, params }) => {
  requireProject(uid, params.id, 'qa.view')
  return data.testResults.filter((r) => r.projectId === params.id)
})
route('GET', '/projects/:id/qa/summary', ({ uid, params }) => {
  requireProject(uid, params.id, 'qa.view')
  return qaSummary(params.id)
})
route('POST', '/projects/:id/test-cases', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id, 'qa.view')
  if (!can(uid, p, 'qa.create')) throw forbidden('You can’t write test cases in this project.')
  const errors = checkTitle(body?.title)
  if (errors) throw invalid(errors)
  data.numbers.testCases += 1
  const at = nowIso()
  const tc = {
    id: newId('tc'), key: `TC-${data.numbers.testCases}`, projectId: p.id, suite: String(body.suite ?? '').trim(),
    title: body.title.trim(), priority: body.priority ?? 'medium', taskId: body.taskId || null,
    preconditions: String(body.preconditions ?? '').trim(),
    steps: (body.steps ?? []).filter((s) => s.action?.trim()).map((s) => ({ action: s.action.trim(), expected: String(s.expected ?? '').trim() })),
    createdById: uid, createdAt: at, updatedAt: at,
  }
  data.testCases.push(tc)
  record(p.id, 'test_created', 'wrote', tc.key, { detail: tc.title })
  return tc
})
route('PATCH', '/test-cases/:id', ({ uid, params, body }) => {
  const tc = data.testCases.find((c) => c.id === params.id)
  if (!tc) throw notFound('This test case')
  const p = requireProject(uid, tc.projectId, 'qa.view')
  if (!can(uid, p, 'qa.create')) throw forbidden('You can’t change test cases in this project.')
  if (body.title !== undefined) {
    const errors = checkTitle(body.title)
    if (errors) throw invalid(errors)
  }
  for (const field of ['title', 'suite', 'priority', 'taskId', 'preconditions', 'steps']) if (body[field] !== undefined) tc[field] = body[field]
  tc.updatedAt = nowIso()
  return tc
})
route('POST', '/test-cases/:id/results', async ({ uid, params, body }) => {
  const tc = data.testCases.find((c) => c.id === params.id)
  if (!tc) throw notFound('This test case')
  const p = requireProject(uid, tc.projectId, 'qa.view')
  if (!can(uid, p, 'qa.execute')) throw forbidden('You can’t run tests in this project.')
  const { fields, files } = await readResultBody(body)
  const status = fields.status
  if (!['passed', 'failed', 'blocked'].includes(status)) throw invalid({ status: 'Choose a result.' })
  const notes = String(fields.notes ?? '').trim()
  if (status !== 'passed' && !notes) throw invalid({ notes: 'Describe what happened.' })
  const previous = latestResults(p.id).get(tc.id)
  const isRetest = previous?.status === 'failed'
  let bugTask = null
  const handoff = status === 'failed' ? fields.handoff : null
  if (handoff?.type === 'create') {
    const errors = checkTitle(handoff.title, 'handoff.title')
    if (errors) throw invalid(errors)
    bugTask = newBug(uid, p, {
      title: handoff.title, priority: handoff.priority, assigneeId: handoff.assigneeId,
      description: `Found by ${tc.key}: ${tc.title}\n\n${notes}`,
      stepsToReproduce: tc.steps.map((s, i) => `${i + 1}. ${s.action}`).join('\n'),
      expectedResult: tc.steps.map((s) => s.expected).filter(Boolean).join('\n'), actualResult: notes,
    })
  } else if (handoff?.type === 'link') {
    bugTask = data.tasks.find((t) => t.id === handoff.taskId && t.projectId === p.id)
    if (!bugTask) throw invalid({ 'handoff.taskId': 'Choose a bug in this project.' })
    if (handoff.reopen && data.bugs[bugTask.id] && ['qa', 'done'].includes(bugTask.status)) {
      moveBug(uid, bugTask, 'in_progress', `Failed again in ${tc.key}: ${notes}`)
    }
  } else if (handoff) {
    throw invalid({ 'handoff.type': 'Choose how to hand the failure to developers.' })
  } else if (status === 'passed' && isRetest && previous.bugTaskId) {
    bugTask = data.tasks.find((t) => t.id === previous.bugTaskId) ?? null
    if (fields.closeBug && bugTask && data.bugs[bugTask.id] && !RESOLVED_GROUP.includes(data.bugs[bugTask.id].status)) {
      moveBug(uid, bugTask, 'verified', `Retest of ${tc.key} passed.`)
    }
  }
  const evidence = [
    ...files.map((file) => fileRecord(file, { type: 'file' })),
    ...(fields.links ?? []).map((link) => ({ id: newId('ev'), type: 'link', name: link.name || link.url, url: link.url, contentType: null, size: 0 })),
  ]
  const result = {
    id: newId('r'), testCaseId: tc.id, projectId: p.id, status, notes, evidence,
    bugTaskId: bugTask?.id ?? null, retestOfResultId: isRetest ? previous.id : null, executedById: uid, executedAt: nowIso(),
  }
  data.testResults.push(result)
  record(p.id, `test_${status}`, 'marked', tc.key, { detail: `as ${status}${isRetest ? ' on retest' : ''}${bugTask ? ` (${bugTask.key})` : ''}` })
  return { result, bugTask: bugTask && can(uid, p, 'bugs.view') ? bugTask : null }
})

// Releases
route('GET', '/projects/:id/releases', ({ uid, params }) => {
  requireProject(uid, params.id, 'releases.view')
  return data.releases.filter((r) => r.projectId === params.id).sort((a, b) => b.createdAt.localeCompare(a.createdAt))
})
route('GET', '/projects/:id/deployments', ({ uid, params }) => {
  requireProject(uid, params.id, 'releases.view')
  return data.deployments.filter((d) => d.projectId === params.id).sort((a, b) => b.deployedAt.localeCompare(a.deployedAt))
})
route('GET', '/projects/:id/git-links', ({ uid, params }) => {
  requireProject(uid, params.id)
  return data.gitLinks.filter((g) => g.projectId === params.id).sort(newestFirst('updatedAt'))
})
route('POST', '/projects/:id/releases', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id, 'releases.view')
  if (!can(uid, p, 'releases.manage')) throw forbidden('You can’t plan releases in this project.')
  const version = String(body?.version ?? '').trim().replace(/^v/i, '')
  if (!/^\d+\.\d+\.\d+$/.test(version)) throw invalid({ version: 'Use a version like 2.15.0.' })
  if (data.releases.some((r) => r.projectId === p.id && r.version === version)) throw invalid({ version: 'This project already has this version.' })
  const at = nowIso()
  const release = {
    id: newId('rel'), projectId: p.id, version, name: String(body.name ?? '').trim(), description: String(body.description ?? '').trim(),
    targetDate: body.targetDate || null, status: 'planned', releasedAt: null, releasedById: null, createdById: uid, createdAt: at, updatedAt: at,
  }
  data.releases.push(release)
  record(p.id, 'release_planned', 'planned', `v${version}`, { detail: release.name })
  return release
})
route('PATCH', '/releases/:id', ({ uid, params, body }) => {
  const release = data.releases.find((r) => r.id === params.id)
  if (!release) throw notFound('This release')
  const p = requireProject(uid, release.projectId, 'releases.view')
  if (!can(uid, p, 'releases.manage')) throw forbidden('You can’t change releases in this project.')
  for (const field of ['name', 'description', 'targetDate']) if (body[field] !== undefined) release[field] = body[field]
  if (body.status === 'released' && release.status !== 'released') {
    Object.assign(release, { status: 'released', releasedAt: nowIso(), releasedById: uid })
    record(p.id, 'release_shipped', 'released', `v${release.version}`, {})
  } else if (body.status === 'planned') {
    Object.assign(release, { status: 'planned', releasedAt: null, releasedById: null })
  }
  release.updatedAt = nowIso()
  return release
})
route('POST', '/releases/:id/deployments', ({ uid, params, body }) => {
  const release = data.releases.find((r) => r.id === params.id)
  if (!release) throw notFound('This release')
  const p = requireProject(uid, release.projectId, 'releases.view')
  if (!can(uid, p, 'releases.deploy')) throw forbidden('You can’t record deployments in this project.')
  const deployment = {
    id: newId('dep'), releaseId: release.id, projectId: p.id, environment: body?.environment ?? 'staging',
    status: body?.status ?? 'succeeded', source: 'manual', commitSha: body?.commitSha || null, url: body?.url || null,
    notes: String(body?.notes ?? '').trim(), deployedById: uid, deployedAt: nowIso(),
  }
  data.deployments.push(deployment)
  return deployment
})

// Team Chat
route('GET', '/projects/:id/channels', ({ uid, params }) => {
  requireProject(uid, params.id, 'chat.view')
  return data.channels.filter((c) => c.projectId === params.id && seesChannel(uid, c))
    .map((c) => ({ ...c, ...conversationSummary(uid, `channel:${c.id}`) }))
})
route('GET', '/projects/:id/discussions', ({ uid, params }) => {
  requireProject(uid, params.id, 'chat.view')
  return data.tasks.filter((t) => t.projectId === params.id && data.messages[`ticket:${t.id}`]?.length)
    .map((t) => ({ taskId: t.id, ...conversationSummary(uid, `ticket:${t.id}`) }))
    .sort((a, b) => b.lastMessageAt.localeCompare(a.lastMessageAt))
})
function conversation(uid, type, id) {
  if (type === 'channels') {
    const channel = data.channels.find((c) => c.id === id)
    if (!channel || !seesChannel(uid, channel)) throw notFound('This channel')
    return { key: `channel:${id}`, p: requireProject(uid, channel.projectId, 'chat.view'), type: 'channel', id }
  }
  const task = requireTask(uid, id)
  return { key: `ticket:${id}`, p: requireProject(uid, task.projectId, 'chat.view'), type: 'ticket', id, task }
}
for (const type of ['channels', 'tasks']) {
  route('GET', `/${type}/:id/messages`, ({ uid, params }) => {
    const c = conversation(uid, type, params.id)
    return { messages: data.messages[c.key] ?? [], lastReadAt: data.readMarkers[uid]?.[c.key] ?? null }
  })
  route('POST', `/${type}/:id/messages`, ({ uid, params, body }) => {
    const c = conversation(uid, type, params.id)
    if (!can(uid, c.p, 'chat.send')) throw forbidden('You can’t post in this project’s chat.')
    const text = String(body?.body ?? '').trim()
    if (!text) throw invalid({ body: 'Write a message.' })
    const message = {
      id: newId('m'), projectId: c.p.id, conversationType: c.type, conversationId: c.id, kind: 'user', authorId: uid,
      body: text, mentionIds: mentionsIn(text, c.p), createdAt: nowIso(), linkUrl: null,
    }
    ;(data.messages[c.key] ??= []).push(message)
    data.readMarkers[uid][c.key] = message.createdAt
    return message
  })
  route('PUT', `/${type}/:id/read`, ({ uid, params }) => {
    const c = conversation(uid, type, params.id)
    data.readMarkers[uid][c.key] = nowIso()
    return null
  })
}
route('POST', '/projects/:id/channels', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id, 'chat.view')
  if (!can(uid, p, 'chat.manage_channels')) throw forbidden('You can’t create channels in this project.')
  const name = String(body?.name ?? '').trim().toLowerCase().replace(/\s+/g, '-')
  if (!/^[a-z0-9][a-z0-9-]{1,39}$/.test(name)) throw invalid({ name: 'Use 2 to 40 lowercase letters, digits or dashes.' })
  if (data.channels.some((c) => c.projectId === p.id && c.name === name)) throw invalid({ name: 'This project already has a channel with this name.' })
  const channel = {
    id: newId('c'), projectId: p.id, name, description: String(body.description ?? '').trim(), isPrivate: Boolean(body.isPrivate),
    isProjectGroup: false, memberIds: body.isPrivate ? [...new Set([uid, ...(body.memberIds ?? [])])] : [], createdById: uid, createdAt: nowIso(),
  }
  data.channels.push(channel)
  return { ...channel, ...conversationSummary(uid, `channel:${channel.id}`) }
})
route('PUT', '/channels/:id/members', ({ uid, params, body }) => {
  const channel = data.channels.find((c) => c.id === params.id)
  if (!channel) throw notFound('This channel')
  const p = requireProject(uid, channel.projectId, 'chat.view')
  if (!can(uid, p, 'chat.manage_channels')) throw forbidden('You can’t change who is in this channel.')
  channel.memberIds = [...new Set(body?.memberIds ?? [])]
  return { ...channel, ...conversationSummary(uid, `channel:${channel.id}`) }
})

// Meetings and calls (MeetingService, CallService). The video itself is in Meet, Teams, Zoom or Jitsi.
const DAY_MS = 24 * 60 * 60 * 1000
const CALL_COOLDOWN_MS = 3 * 60 * 1000

/** [from, to) from ?from=&to= (ISO), as the API reads it: from defaults to now, to to from + fallbackDays. */
function meetingRange(query, maxDays, fallbackDays) {
  const fromText = query.get('from')
  const from = fromText ? Date.parse(fromText) : clock()
  if (Number.isNaN(from)) throw invalid({ from: 'Use a date and time like 2026-12-07T00:00:00Z.' })
  const toText = query.get('to')
  const to = toText ? Date.parse(toText) : from + fallbackDays * DAY_MS
  if (Number.isNaN(to)) throw invalid({ to: 'Use a date and time like 2026-12-08T00:00:00Z.' })
  if (to <= from) throw invalid({ to: 'The end of the range comes after its start.' })
  if (to - from > maxDays * DAY_MS) throw invalid({ to: `Ask for at most ${maxDays} days at a time.` })
  return { from, to }
}
/** The meeting as the API answers it (MeetingResponse, in its field order; empty fields are null). */
function meetingResponse(m, occurrences) {
  const joinUrl = m.url ?? project(m.projectId)?.meetingUrl ?? null
  return {
    id: m.id, projectId: m.projectId, title: m.title, agenda: m.agenda,
    agendaItems: (m.agendaItems ?? []).map((item) => ({ ...item })), startsAt: m.startsAt, timeZone: m.timeZone,
    durationMinutes: m.durationMinutes, repeat: m.repeat, allMembers: m.allMembers, attendeeIds: m.attendeeIds,
    url: m.url ?? null, joinUrl: isSafeMeetingLink(joinUrl) ? joinUrl : null, createdBy: m.createdBy, createdAt: m.createdAt,
    updatedAt: m.updatedAt, cancelledAt: m.cancelledAt ?? null, cancelledBy: m.cancelledBy ?? null, version: m.version, occurrences,
  }
}
const occurrencesOf = (m, from, to) => (m.cancelledAt ? [] : occurrencesBetween(m.startsAt, m.timeZone, m.repeat, m.durationMinutes, from, to))
const nextTwoWeeks = (m) => occurrencesOf(m, clock(), clock() + 14 * DAY_MS)
const invitedIds = (m, p) => (m.allMembers ? [...p.memberIds] : m.attendeeIds.filter((id) => p.memberIds.includes(id)))
function withOccurrences(meetings, from, to) {
  return meetings
    .map((m) => meetingResponse(m, occurrencesOf(m, from, to)))
    .filter((m) => m.occurrences.length)
    .sort((a, b) => a.occurrences[0].localeCompare(b.occurrences[0]) || a.title.localeCompare(b.title))
}
function requireMeeting(uid, id) {
  const m = data.meetings.find((x) => x.id === id)
  if (!m) throw problem(404, 'This meeting no longer exists.', { code: 'not_found' })
  return { m, p: requireProject(uid, m.projectId, 'meetings.view') }
}
function requireManageMeetings(uid, p) {
  if (!can(uid, p, 'meetings.manage')) throw forbidden('Only people who work in this project can schedule its meetings.')
}
/**
 * The agenda items as sent (MeetingValidator.agendaInputs): POST reads them as a list of objects (anything
 * else isn't a valid body; null is no agenda), PATCH as a list (else "wrong type"). More than 20 is refused
 * before the items are read; minutes that aren't a whole number are reported with the other errors.
 */
function agendaInputs(items, creating) {
  const wrongType = () => invalid({ agendaItems: 'This value has the wrong type.' })
  const isObject = (item) => typeof item === 'object' && !Array.isArray(item)
  if (creating && items === null) return []
  if (creating && (!Array.isArray(items) || items.some((item) => item !== null && !isObject(item)))) {
    throw problem(400, "The request body isn't valid JSON, or a field has the wrong type.", { code: 'invalid_request' })
  }
  if (!Array.isArray(items)) throw wrongType()
  if (items.length > 20) throw invalid({ agendaItems: 'An agenda can have up to 20 items.' })
  return items.map((item) => {
    if (!item || !isObject(item)) throw wrongType()
    const { title = null, description = null, durationMinutes = null } = item
    if ((title !== null && typeof title !== 'string') || (description !== null && typeof description !== 'string')) {
      throw wrongType()
    }
    // A whole number too big for the API's int is still out of range, and says so.
    const whole = typeof durationMinutes === 'number' && Number.isInteger(durationMinutes)
    return {
      title: (title ?? '').trim(),
      description: (description ?? '').trim(),
      durationMinutes: whole ? Math.max(-2147483647, Math.min(durationMinutes, 2147483647)) : null,
      durationValid: durationMinutes === null || whole,
    }
  })
}
/** The meeting form's rules (MeetingValidator), on the payload the form sends. */
function meetingValues(body, current, p) {
  const value = (field, fallback) => (body[field] === undefined ? fallback : body[field])
  const v = {
    title: String(value('title', current?.title) ?? '').trim(),
    agenda: String(value('agenda', current?.agenda) ?? '').trim(),
    startsAt: value('startsAt', current?.startsAt) ?? null,
    timeZone: value('timeZone', current?.timeZone) ?? null,
    durationMinutes: Number(value('durationMinutes', current?.durationMinutes) ?? 0),
    repeat: String(value('repeat', current?.repeat) ?? '').trim(),
    allMembers: value('allMembers', current?.allMembers ?? true) !== false,
    attendeeIds: [...new Set(value('attendeeIds', current?.attendeeIds) ?? [])],
    url: String(value('url', current?.url) ?? '').trim() || null,
    agendaItems: body.agendaItems === undefined
      ? (current?.agendaItems ?? []).map((item) => ({ ...item, durationValid: true }))
      : agendaInputs(body.agendaItems, !current),
  }
  const start = v.startsAt ? Date.parse(v.startsAt) : NaN
  const zoneOk = isValidTimeZone(v.timeZone)
  const timeChanged = !current || v.startsAt !== current.startsAt || v.timeZone !== current.timeZone || v.repeat !== current.repeat
  const errors = {}
  if (!v.title) errors.title = 'Enter a title.'
  else if (v.title.length < 3) errors.title = 'Use at least 3 characters.'
  else if (v.title.length > 80) errors.title = 'Keep the title under 80 characters.'
  if (v.agenda.length > 2000) errors.agenda = 'Keep the description under 2000 characters.'
  v.agendaItems.forEach((item, i) => {
    if (!item.title) errors[`agendaItems.${i}.title`] = 'Enter a title for this item.'
    else if (item.title.length > 120) errors[`agendaItems.${i}.title`] = 'Keep the title under 120 characters.'
    if (item.description.length > 1000) errors[`agendaItems.${i}.description`] = 'Keep the details under 1000 characters.'
    if (!item.durationValid) errors[`agendaItems.${i}.durationMinutes`] = 'Enter whole minutes, like 10.'
    else if (item.durationMinutes !== null && (item.durationMinutes < 1 || item.durationMinutes > 480)) {
      errors[`agendaItems.${i}.durationMinutes`] = 'Use between 1 and 480 minutes.'
    }
  })
  if (!zoneOk) errors.timeZone = 'Choose a time zone.'
  if (!v.startsAt) errors.startsAt = 'Choose a date and time.'
  else if (Number.isNaN(start)) errors.startsAt = 'Enter a valid date and time.'
  else if (timeChanged && start < clock()) errors.startsAt = 'Choose a time that hasn’t passed.'
  if (!Number.isInteger(v.durationMinutes) || v.durationMinutes < 5 || v.durationMinutes > 480) {
    errors.durationMinutes = 'Choose a length between 5 minutes and 8 hours.'
  }
  if (!REPEATS.includes(v.repeat)) errors.repeat = 'Choose how often it repeats.'
  else if (v.repeat === 'weekdays' && !Number.isNaN(start) && zoneOk && !isWeekdayIn(start, v.timeZone)) {
    errors.startsAt ??= 'A weekday meeting starts on a weekday.'
  }
  if (!v.allMembers) {
    if (!v.attendeeIds.length) errors.attendeeIds = 'Choose who’s invited.'
    else if (!v.attendeeIds.every((id) => p.memberIds.includes(id))) errors.attendeeIds = 'Choose people from this project.'
  }
  if (v.url) {
    const linkProblem = checkMeetingLink(v.url)
    if (linkProblem) errors.url = linkProblem
  }
  if (Object.keys(errors).length) throw invalid(errors)
  if (!Number.isNaN(start)) v.startsAt = new Date(start).toISOString()
  if (v.allMembers) v.attendeeIds = []
  v.agendaItems = v.agendaItems.map(({ title, description, durationMinutes }) => ({ title, description, durationMinutes }))
  return v
}
/** DevFlow Bot's message in the project group (ChatService.postToProjectGroup). */
function postToProjectGroup(uid, p, text, linkUrl = null) {
  const group = data.channels.find((c) => c.projectId === p.id && c.isProjectGroup)
  if (!group) return
  const message = {
    id: newId('m'), projectId: p.id, conversationType: 'channel', conversationId: group.id, kind: 'system', authorId: uid,
    body: text, mentionIds: [], createdAt: nowIso(), linkUrl,
  }
  ;(data.messages[`channel:${group.id}`] ??= []).push(message)
}
function notifyAboutMeeting(uid, m, userIds, message) {
  for (const id of userIds) {
    if (id === uid || !data.notifications[id]) continue
    data.notifications[id].unshift({
      id: newId('n'), userId: id, type: 'meeting_invite', projectId: m.projectId, actorId: uid, message, target: m.title,
      excerpt: '', subject: { type: 'meeting', meetingId: m.id }, createdAt: nowIso(), read: false, actor: sessionUser(uid),
    })
  }
}
route('GET', '/projects/:id/meetings', ({ uid, params, query }) => {
  const p = requireProject(uid, params.id, 'meetings.view')
  const { from, to } = meetingRange(query, 62, 14)
  return withOccurrences(data.meetings.filter((m) => m.projectId === p.id && !m.cancelledAt && Date.parse(m.startsAt) < to), from, to)
})
route('GET', '/meetings/upcoming', ({ uid, query }) => {
  const { from, to } = meetingRange(query, 14, 1)
  const mine = data.meetings.filter((m) => {
    const p = project(m.projectId)
    return p && can(uid, p, 'meetings.view') && !m.cancelledAt && Date.parse(m.startsAt) < to && invitedIds(m, p).includes(uid)
  })
  return withOccurrences(mine, from, to)
})
route('GET', '/meetings/:id', ({ uid, params }) => {
  const { m } = requireMeeting(uid, params.id)
  return meetingResponse(m, nextTwoWeeks(m))
})
route('POST', '/projects/:id/meetings', ({ uid, params, body }) => {
  const p = requireProject(uid, params.id, 'meetings.view')
  requireManageMeetings(uid, p)
  const now = nowIso()
  const m = { id: newId('mtg'), projectId: p.id, ...meetingValues(body ?? {}, null, p), createdBy: uid, createdAt: now, updatedAt: now, cancelledAt: null, cancelledBy: null, version: 0 }
  data.meetings.push(m)
  record(p.id, 'meeting', 'scheduled meeting', m.title)
  postToProjectGroup(uid, p, `${userById(uid)?.name ?? 'Someone'} scheduled “${m.title}”`, isSafeMeetingLink(m.url ?? p.meetingUrl) ? (m.url ?? p.meetingUrl) : null)
  notifyAboutMeeting(uid, m, invitedIds(m, p), 'invited you to')
  return meetingResponse(m, nextTwoWeeks(m))
})
route('PATCH', '/meetings/:id', ({ uid, params, body }) => {
  const { m, p } = requireMeeting(uid, params.id)
  requireManageMeetings(uid, p)
  if (m.cancelledAt) throw problem(409, `“${m.title}” was cancelled, so it can’t be changed.`, { code: 'conflict' })
  const before = invitedIds(m, p)
  Object.assign(m, meetingValues(body ?? {}, m, p), { updatedAt: nowIso(), version: m.version + 1 })
  record(p.id, 'meeting', 'updated meeting', m.title)
  notifyAboutMeeting(uid, m, invitedIds(m, p).filter((id) => !before.includes(id)), 'invited you to')
  return meetingResponse(m, nextTwoWeeks(m))
})
route('POST', '/meetings/:id/cancel', ({ uid, params }) => {
  const { m, p } = requireMeeting(uid, params.id)
  requireManageMeetings(uid, p)
  if (!m.cancelledAt) {
    Object.assign(m, { cancelledAt: nowIso(), cancelledBy: uid, updatedAt: nowIso(), version: m.version + 1 })
    record(p.id, 'meeting', 'cancelled meeting', m.title)
    const every = m.repeat === 'none' ? '.' : ', every occurrence of it.'
    postToProjectGroup(uid, p, `${userById(uid)?.name ?? 'Someone'} cancelled “${m.title}”${every}`)
    notifyAboutMeeting(uid, m, invitedIds(m, p), 'cancelled')
  }
  return meetingResponse(m, [])
})
route('POST', '/projects/:id/calls', ({ uid, params }) => {
  const p = requireProject(uid, params.id, 'meetings.view')
  if (!can(uid, p, 'meetings.start_call')) throw forbidden('Your role can’t start calls in this project.')
  if (!isSafeMeetingLink(p.meetingUrl)) {
    throw problem(409, `${p.name} has no call link yet. Its Project Manager, a manager or an admin can add one in Settings.`, { code: 'conflict' })
  }
  const last = data.calls.filter((c) => c.projectId === p.id).at(-1)
  if (last && Date.parse(last.startedAt) + CALL_COOLDOWN_MS > clock()) {
    const who = last.startedBy === uid ? 'You' : last.startedByName
    const wait = Math.max(1, Math.ceil((Date.parse(last.startedAt) + CALL_COOLDOWN_MS - clock()) / 60000))
    throw problem(429, `${who} started a call a moment ago. Join that one, or start a new one in ${wait} ${wait === 1 ? 'minute' : 'minutes'}.`, { code: 'rate_limited' })
  }
  const name = userById(uid)?.name ?? 'Someone'
  const call = { id: newId('cl'), projectId: p.id, startedBy: uid, startedByName: name, url: p.meetingUrl, startedAt: nowIso() }
  data.calls.push(call)
  postToProjectGroup(uid, p, `${name} started a call.`, p.meetingUrl)
  record(p.id, 'call', 'started a call', '')
  return call
})
route('GET', '/projects/:id/calls/latest', ({ uid, params }) => {
  const p = requireProject(uid, params.id, 'meetings.view')
  return data.calls.filter((c) => c.projectId === p.id).at(-1) ?? null
})

// Admin: Team & roles, Settings
function requireAdmin(uid, page) {
  const access = data.adminAccess[uid]?.[page]
  if (!access || access.status !== 200) throw forbidden(access?.body?.detail)
}
const canManagePermissions = (uid) => workspacePermissions(uid).includes('permissions.manage')
route('GET', '/admin/permissions', ({ uid }) => {
  requireAdmin(uid, 'permissions')
  return { ...data.permissionMatrix, canManage: canManagePermissions(uid) }
})
route('PUT', '/admin/permissions', ({ uid, body }) => {
  requireAdmin(uid, 'permissions')
  if (!canManagePermissions(uid)) throw forbidden('Only admins can change what roles give.')
  Object.assign(data.permissionMatrix, {
    workspace: body.workspace ?? data.permissionMatrix.workspace, inProjects: body.inProjects ?? data.permissionMatrix.inProjects,
    projectRoles: body.projectRoles ?? data.permissionMatrix.projectRoles, version: data.permissionMatrix.version + 1,
  })
  return data.permissionMatrix
})
route('GET', '/admin/settings', ({ uid }) => {
  requireAdmin(uid, 'settings')
  return data.systemSettings
})
route('PATCH', '/admin/settings', ({ uid, body }) => {
  requireAdmin(uid, 'settings')
  if (body.name !== undefined) {
    const name = String(body.name).trim()
    if (name.length < 2) throw invalid({ name: 'Enter the workspace name.' })
    data.systemSettings.name = data.workspace.name = name
  }
  if (body.sessionTimeoutMinutes !== undefined) data.systemSettings.sessionTimeoutMinutes = data.workspace.sessionTimeoutMinutes = body.sessionTimeoutMinutes
  data.systemSettings.updatedAt = nowIso()
  return data.systemSettings
})
const accountStatus = (id) => Object.keys(data.accounts).find((s) => data.accounts[s].some((a) => a.id === id))
function moveAccount(id, to, changes = {}) {
  const from = accountStatus(id)
  const account = data.accounts[from].find((a) => a.id === id)
  Object.assign(account, changes)
  if (from !== to) {
    data.accounts[from] = data.accounts[from].filter((a) => a.id !== id)
    data.accounts[to].push(account)
  }
  const user = userById(id)
  if (user) Object.assign(user, { name: account.name, initials: account.initials, title: account.title, role: account.role, active: to === 'active', removed: to === 'removed' })
  return account
}
route('GET', '/admin/users', ({ uid, query }) => {
  requireAdmin(uid, 'users')
  const status = query.get('status') ?? 'active'
  const text = query.get('q')?.trim().toLowerCase()
  const role = query.get('role')
  const items = (data.accounts[status] ?? []).filter((a) => (!text || [a.name, a.email, a.title].some((v) => String(v ?? '').toLowerCase().includes(text))) && (!role || a.role === role))
    .sort((a, b) => a.name.localeCompare(b.name))
  const counts = Object.fromEntries(Object.entries(data.accounts).map(([s, list]) => [s, list.length]))
  return page(items, Number(query.get('page') ?? 0), Number(query.get('size') ?? 20), { counts })
})
route('POST', '/admin/users', ({ uid, body }) => {
  requireAdmin(uid, 'users')
  const name = String(body?.name ?? '').trim()
  const email = String(body?.email ?? '').trim().toLowerCase()
  const errors = {}
  if (name.length < 2) errors.name = 'Enter their name.'
  if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) errors.email = 'Enter a valid email address.'
  else if (data.users.some((u) => u.email === email)) errors.email = 'Someone already uses this email.'
  if (Object.keys(errors).length) throw invalid(errors)
  const initials = name.split(/\s+/).map((w) => w[0]).join('').slice(0, 2).toUpperCase()
  const id = newId('u')
  const fields = { id, name, initials, email, title: String(body.title ?? '').trim(), avatarColor: '#5925dc', role: body.role ?? 'member', active: true }
  data.users.push({ ...fields, removed: false, canWork: fields.role !== 'viewer' })
  const account = { ...fields, deactivatedAt: null, removedAt: null, removableFrom: null, eligibleForRemoval: false }
  data.accounts.active.push(account)
  return account
})
route('PATCH', '/admin/users/:id', ({ uid, params, body }) => {
  requireAdmin(uid, 'users')
  if (!accountStatus(params.id)) throw notFound('This account')
  const changes = {}
  for (const field of ['name', 'title', 'role']) if (body[field] !== undefined) changes[field] = body[field]
  if (changes.name) changes.initials = changes.name.split(/\s+/).map((w) => w[0]).join('').slice(0, 2).toUpperCase()
  if (body.active === false) return moveAccount(params.id, 'deactivated', { ...changes, active: false, deactivatedAt: nowIso(), eligibleForRemoval: true })
  if (body.active === true) return moveAccount(params.id, 'active', { ...changes, active: true, deactivatedAt: null, eligibleForRemoval: false })
  return moveAccount(params.id, accountStatus(params.id), changes)
})
route('PUT', '/admin/users/:id/password', ({ uid }) => {
  requireAdmin(uid, 'users')
  return null
})
route('DELETE', '/admin/users/:id', ({ uid, params }) => {
  requireAdmin(uid, 'users')
  if (accountStatus(params.id) !== 'deactivated') throw problem(409, 'Deactivate the account before removing it.', { code: 'invalid_state' })
  moveAccount(params.id, 'removed', { removedAt: nowIso() })
  return null
})
route('POST', '/admin/users/:id/restore', ({ uid, params }) => {
  requireAdmin(uid, 'users')
  if (!accountStatus(params.id)) throw notFound('This account')
  return moveAccount(params.id, 'active', { active: true, deactivatedAt: null, removedAt: null, eligibleForRemoval: false })
})
route('GET', '/admin/audit-log', ({ uid, query }) => {
  requireAdmin(uid, 'settings')
  const items = data.auditLog[query.get('userId')] ?? []
  return page(items, Number(query.get('page') ?? 0), Number(query.get('size') ?? 50))
})

// --------------------------------------------------------------------------------------- entry

const PUBLIC = new Set(['GET /auth/session', 'POST /auth/login', 'POST /auth/logout'])

/**
 * Answers one request like the API would (http.js apiRequest, demo build): the data, null for "no
 * content", or an ApiError. Never sends anything.
 */
export async function handleDemoRequest(method, path, options = {}) {
  const { body, simulatable = false } = options
  if (method === 'GET' && simulatable && preview === 'loading') return new Promise(() => {})
  if (method === 'GET' && simulatable && preview === 'error') {
    throw problem(0, 'Simulated loading failure (Demo › Preview).')
  }
  if (method !== 'GET' && preview === 'save-error' && !path.startsWith('/auth/')) {
    throw problem(0, 'The changes could not be saved (Demo › Preview).')
  }
  await sleep(delay)
  const url = new URL(path, 'https://demo.invalid')
  const pathname = decodeURI(url.pathname)
  for (const r of routes) {
    if (r.method !== method) continue
    const match = pathname.match(r.regex)
    if (!match) continue
    const params = Object.fromEntries(r.names.map((name, i) => [name, decodeURIComponent(match[i + 1])]))
    const uid = PUBLIC.has(`${method} ${r.pattern}`) ? userId : signedInUser()
    return copy(await r.handler({ uid, params, query: url.searchParams, body }))
  }
  throw problem(404, 'This isn’t available in the demo.', { code: 'not_found' })
}

export { PERSONAS }
