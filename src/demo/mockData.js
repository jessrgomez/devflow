/*
 * The demo's data: the API's own answers for the backend's demo data (fixtures/snapshot.json,
 * captured by scripts/capture-demo-data.mjs), turned into one set of records that every page reads
 * and changes (mockServer.js). Times are moved forward to today, so "due in 2 days" stays true.
 */
import snapshot from './fixtures/snapshot.json'

const DAY = 24 * 60 * 60 * 1000
const DATE_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/
const DATE = /^\d{4}-\d{2}-\d{2}$/

/** Who you can be in the demo: the backend's demo people, one per workspace role. */
export const PERSONAS = [
  { email: 'daniel.okafor@devflow.example', label: 'Admin' },
  { email: 'sofia.alvarez@devflow.example', label: 'Manager' },
  { email: 'alex.rivera@devflow.example', label: 'Member' },
  { email: 'hana.kim@devflow.example', label: 'Viewer' },
]

/** Every date and time in `value` moved by `ms` (dates by whole days). */
function shifted(value, ms) {
  const days = Math.round(ms / DAY)
  const walk = (v) => {
    if (typeof v === 'string') {
      if (DATE_TIME.test(v)) return new Date(Date.parse(v) + ms).toISOString()
      if (DATE.test(v)) return new Date(Date.parse(`${v}T00:00:00Z`) + days * DAY).toISOString().slice(0, 10)
      return v
    }
    if (Array.isArray(v)) return v.map(walk)
    if (v && typeof v === 'object') return Object.fromEntries(Object.entries(v).map(([k, x]) => [k, walk(x)]))
    return v
  }
  return walk(value)
}

const conversationKey = (type, id) => `${type === 'channel' ? 'channel' : 'ticket'}:${id}`

/**
 * The demo's meetings (from the captured meeting lists), moved forward by whole weeks rather than
 * to the minute: a 9:30 standup stays at 9:30 on the same weekday. Their occurrences are worked
 * out when asked for (mockServer.js), like the API does.
 */
function demoMeetings(rawResponses, offset) {
  const weeks = Math.floor(offset / (7 * DAY))
  const move = (iso) => (iso ? new Date(Date.parse(iso) + weeks * 7 * DAY).toISOString() : iso)
  const byId = new Map()
  for (const [path, response] of Object.entries(rawResponses)) {
    if (!/^\/projects\/[^/]+\/meetings$/.test(path) || response.status !== 200) continue
    for (const meeting of response.body) {
      if (byId.has(meeting.id)) continue
      const { occurrences, ...fields } = meeting
      void occurrences
      byId.set(meeting.id, {
        url: null,
        cancelledAt: null,
        cancelledBy: null,
        agendaItems: [],
        ...fields,
        startsAt: move(fields.startsAt),
        createdAt: move(fields.createdAt),
        updatedAt: move(fields.updatedAt),
      })
    }
  }
  return [...byId.values()]
}

/**
 * A fresh copy of the demo data, as of `now` (ms).
 * @returns the records (see the fields below); mockServer.js owns and changes them.
 */
export function createDemoData(now = Date.now()) {
  const offset = now - Date.parse(snapshot.capturedAt)
  const personas = snapshot.personas.map((p) => ({ ...p, responses: shifted(p.responses, offset) }))
  const admin = personas[0].responses
  const body = (path) => admin[path]?.body

  const data = {
    users: body('/users'),
    accounts: Object.fromEntries(['active', 'deactivated', 'removed'].map((status) => [
      status,
      body(`/admin/users?${new URLSearchParams({ status, q: '', role: '', eligibleOnly: 'false', page: 0, size: 100 })}`).items,
    ])),
    projects: body('/projects'),
    tasks: [],
    bugs: {}, // taskId -> the bug's own fields (status, severity, steps...)
    bugHistory: {}, // taskId -> events, oldest first
    sprints: {},
    activity: [],
    releases: [],
    deployments: [],
    meetings: demoMeetings(snapshot.personas[0].responses, offset),
    calls: [], // calls started in the demo: { id, projectId, startedBy, startedByName, url, startedAt }
    gitLinks: [],
    handoffs: [], // Dev → QA handoffs, one per story or task
    testCases: [],
    testResults: [],
    channels: [],
    messages: {}, // conversation key -> messages, oldest first
    readMarkers: {}, // userId -> conversation key -> lastReadAt
    notifications: {}, // userId -> notifications, newest first
    preferences: {},
    sessions: {}, // userId -> { user, permissions } (workspace permissions)
    projectPermissions: {}, // userId -> projectId -> permission keys
    adminAccess: {}, // userId -> { permissions, settings, users } (status of each admin page)
    workspace: body('/workspace'),
    systemSettings: body('/admin/settings'),
    permissionMatrix: body('/admin/permissions'),
    auditLog: {},
    numbers: { tasks: {}, testCases: 0 },
    personas: [],
  }

  const channelsById = new Map()
  for (const persona of personas) {
    const r = persona.responses
    const userId = persona.userId
    data.sessions[userId] = r['/auth/session'].body
    data.projectPermissions[userId] = r['/projects/permissions'].body
    data.notifications[userId] = r['/notifications'].body
    data.preferences[userId] = r['/me/preferences'].body
    data.adminAccess[userId] = {
      permissions: r['/admin/permissions'],
      settings: r['/admin/settings'],
      users: r[`/admin/users?${new URLSearchParams({ status: 'active', q: '', role: '', eligibleOnly: 'false', page: 0, size: 100 })}`],
    }
    data.readMarkers[userId] = {}
    for (const [path, response] of Object.entries(r)) {
      const match = path.match(/^\/(channels|tasks)\/([^/]+)\/messages$/)
      if (!match || response.status !== 200) continue
      const key = conversationKey(match[1] === 'channels' ? 'channel' : 'ticket', match[2])
      data.readMarkers[userId][key] = response.body.lastReadAt
      if (!data.messages[key]) data.messages[key] = response.body.messages
    }
    for (const project of r['/projects'].body ?? []) {
      for (const channel of r[`/projects/${project.id}/channels`]?.body ?? []) {
        if (!channelsById.has(channel.id)) {
          const { messageCount, lastMessageAt, unreadCount, unreadMentionCount, ...fields } = channel
          void messageCount, lastMessageAt, unreadCount, unreadMentionCount
          channelsById.set(channel.id, fields)
        }
      }
    }
    data.personas.push({ ...PERSONAS.find((p) => p.email === persona.email), userId, user: r['/auth/session'].body.user })
  }
  data.channels = [...channelsById.values()]

  for (const project of data.projects) {
    const p = `/projects/${project.id}`
    const tasks = body(`${p}/tasks`)
    data.tasks.push(...tasks)
    data.numbers.tasks[project.id] = Math.max(0, ...tasks.map((t) => Number(t.key.split('-')[1])))
    data.sprints[project.id] = admin[`${p}/sprints/current`].status === 200 ? body(`${p}/sprints/current`) : null
    data.activity.push(...body(`${p}/activity?limit=20`))
    data.releases.push(...body(`${p}/releases`))
    data.deployments.push(...body(`${p}/deployments`))
    data.gitLinks.push(...body(`${p}/git-links`))
    data.testCases.push(...body(`${p}/test-cases`))
    data.testResults.push(...body(`${p}/test-results`))
    for (const task of tasks.filter((t) => t.type === 'bug')) {
      const { relatedTask, availableActions, canEdit, ...bug } = body(`/bugs/${task.key}`)
      void availableActions, canEdit
      data.bugs[task.id] = {
        status: bug.status,
        severity: bug.severity,
        stepsToReproduce: bug.stepsToReproduce,
        expectedResult: bug.expectedResult,
        actualResult: bug.actualResult,
        environment: bug.environment,
        browserDevice: bug.browserDevice,
        qaTesterId: bug.qaTesterId,
        relatedTaskId: relatedTask?.id ?? null,
        reopenCount: bug.reopenCount,
        statusChangedAt: bug.statusChangedAt,
        closedAt: bug.closedAt,
        attachments: bug.attachments,
      }
      data.bugHistory[task.id] = body(`/bugs/${task.key}/history`)
    }
  }
  data.numbers.testCases = Math.max(0, ...data.testCases.map((tc) => Number(tc.key.split('-')[1])))
  for (const user of data.users) {
    const log = body(`/admin/audit-log?${new URLSearchParams({ userId: user.id, page: 0, size: 50 })}`)
    if (log) data.auditLog[user.id] = log.items
  }
  return data
}

export const CAPTURED_AT = snapshot.capturedAt
/** The captured answers, for the tests that check the demo answers like the API. */
export const capturedResponses = () => snapshot.personas
