/*
 * MOCK DATABASE (frontend-only phases).
 *
 * An in-memory copy of the seed data in this folder. The services read and
 * write it in place of MySQL until the Spring Boot API exists (Phase 6/8).
 * Changes last until the page is reloaded; then the seed data comes back.
 *
 * The insert/patch functions also do the jobs the backend will own later:
 * generating IDs and task keys, setting timestamps, recording activity and
 * rejecting duplicates. Components must never import this file.
 */
import { FIX_READY_STATUSES, TEST_RESULT_STATUSES, getResultMeta } from '@/constants/qaMeta.js'
import { getStatusMeta } from '@/constants/taskMeta.js'
import { validateChannelForm } from '@/utils/channelValidation.js'
import { MESSAGE_MAX, conversationKey, findMentionedUsers } from '@/utils/chatMessages.js'
import { isAboutConversation } from '@/utils/notifications.js'
import { canWorkInProject } from '@/utils/permissions.js'
import { resultsForCase } from '@/utils/qaMetrics.js'
import { TASK_DESCRIPTION_MAX } from '@/utils/taskValidation.js'
import { EVIDENCE_MAX_ITEMS } from '@/utils/testResultValidation.js'
import { mockActivity } from './activity.js'
import { mockChannels } from './channels.js'
import { mockMessages, mockReadMarkers } from './messages.js'
import { mockStoredFile } from './mockHelpers.js'
import { mockNotifications } from './notifications.js'
import { mockProjects } from './projects.js'
import { mockSprints } from './sprints.js'
import { mockTasks } from './tasks.js'
import { mockTestCases } from './testCases.js'
import { mockTestResults } from './testResults.js'
import { getMockCurrentPermissions, getMockCurrentUserId, mockUsers } from './users.js'

export const mockDb = {
  users: structuredClone(mockUsers),
  projects: structuredClone(mockProjects),
  tasks: structuredClone(mockTasks),
  sprints: structuredClone(mockSprints),
  testCases: structuredClone(mockTestCases),
  testResults: structuredClone(mockTestResults),
  channels: structuredClone(mockChannels),
  messages: structuredClone(mockMessages),
  readMarkers: structuredClone(mockReadMarkers),
  activity: structuredClone(mockActivity),
  notifications: structuredClone(mockNotifications),
}

const EDITABLE_TASK_FIELDS = [
  'title',
  'description',
  'type',
  'status',
  'priority',
  'assigneeId',
  'dueDate',
  'storyPoints',
]
const EDITABLE_PROJECT_FIELDS = ['name', 'description', 'color', 'memberIds']
const EDITABLE_TEST_CASE_FIELDS = ['title', 'suite', 'priority', 'taskId', 'preconditions', 'steps']

let idCounter = 0
const newId = (prefix) => `${prefix}-${Date.now().toString(36)}-${++idCounter}`
const nowIso = () => new Date().toISOString()

function findProject(projectId) {
  const project = mockDb.projects.find((item) => item.id === projectId)
  if (!project) throw new Error('This project no longer exists.')
  return project
}

function findTask(taskId) {
  const task = mockDb.tasks.find((item) => item.id === taskId)
  if (!task) throw new Error('This task no longer exists.')
  return task
}

function userName(userId) {
  return mockDb.users.find((user) => user.id === userId)?.name ?? 'nobody'
}

/** Task numbers continue from the highest existing number in the project (WEB-152 -> WEB-153). */
function nextTaskKey(project) {
  const numbers = mockDb.tasks
    .filter((task) => task.projectId === project.id)
    .map((task) => Number(task.key.split('-')[1]) || 0)
  return `${project.key}-${Math.max(0, ...numbers) + 1}`
}

function recordActivity(entry) {
  mockDb.activity.push({
    id: newId('a'),
    actorId: getMockCurrentUserId(),
    createdAt: nowIso(),
    ...entry,
  })
}

/**
 * Notifies someone about something the signed-in user did. Nobody is notified
 * about their own actions. Returns the notification, or null if none was created.
 * (Only the signed-in user's notifications are visible until there is real sign-in.)
 */
function notify(recipientId, fields) {
  if (!recipientId || recipientId === getMockCurrentUserId()) return null
  const notification = {
    id: newId('n'),
    userId: recipientId,
    actorId: getMockCurrentUserId(),
    excerpt: '',
    subject: null,
    createdAt: nowIso(),
    read: false,
    ...fields,
  }
  mockDb.notifications.push(notification)
  return notification
}

function notifyAssignee(task) {
  notify(task.assigneeId, {
    type: 'assigned',
    projectId: task.projectId,
    message: 'assigned you',
    target: task.key,
    subject: { type: 'task', taskKey: task.key },
  })
}

// ---------- Tasks ----------

export function insertTask(projectId, input) {
  const project = findProject(projectId)
  const timestamp = nowIso()

  const task = {
    id: newId('t'),
    key: nextTaskKey(project),
    projectId,
    sprintId: null, // new tasks start in the backlog; sprint planning isn't built yet
    title: input.title,
    description: input.description ?? '',
    type: input.type,
    status: input.status,
    priority: input.priority,
    assigneeId: input.assigneeId ?? null,
    dueDate: input.dueDate ?? null,
    storyPoints: input.storyPoints ?? null,
    reporterId: getMockCurrentUserId(),
    createdAt: timestamp,
    updatedAt: timestamp,
  }

  mockDb.tasks.push(task)
  recordActivity({
    projectId,
    type: 'created',
    action: 'created',
    target: task.key,
    detail: `“${task.title}”`,
  })
  notifyAssignee(task)
  return task
}

export function patchTask(taskId, changes) {
  const task = findTask(taskId)
  const before = { ...task }

  for (const field of EDITABLE_TASK_FIELDS) {
    if (field in changes) task[field] = changes[field]
  }
  task.updatedAt = nowIso()

  if (before.status !== task.status) {
    const isDone = task.status === 'done'
    recordActivity({
      projectId: task.projectId,
      type: isDone ? 'completed' : 'status_change',
      action: isDone ? 'completed' : 'moved',
      target: task.key,
      detail: isDone ? '' : `to ${getStatusMeta(task.status).label}`,
    })
  } else if (before.assigneeId !== task.assigneeId) {
    recordActivity({
      projectId: task.projectId,
      type: 'assigned',
      action: 'assigned',
      target: task.key,
      detail: `to ${userName(task.assigneeId)}`,
    })
  } else {
    recordActivity({ projectId: task.projectId, type: 'updated', action: 'updated', target: task.key })
  }
  if (before.assigneeId !== task.assigneeId) notifyAssignee(task)
  return task
}

// ---------- Projects ----------

export function insertProject(input) {
  const keyTaken = mockDb.projects.some((project) => project.key === input.key)
  if (keyTaken) throw new Error(`A project with the key ${input.key} already exists.`)

  const project = {
    id: `p-${input.key.toLowerCase()}`,
    key: input.key,
    name: input.name,
    description: input.description ?? '',
    color: input.color,
    memberIds: [...input.memberIds],
  }
  mockDb.projects.push(project)
  return project
}

/** The key can't change after creation because every task key is built from it. */
export function patchProject(projectId, changes) {
  const project = findProject(projectId)
  for (const field of EDITABLE_PROJECT_FIELDS) {
    if (field in changes) project[field] = changes[field]
  }
  return project
}

// ---------- Test cases ----------

function findTestCase(testCaseId) {
  const testCase = mockDb.testCases.find((item) => item.id === testCaseId)
  if (!testCase) throw new Error('This test case no longer exists.')
  return testCase
}

function findTaskInProject(taskId, projectId) {
  const task = findTask(taskId)
  if (task.projectId !== projectId) throw new Error(`${task.key} belongs to another project.`)
  return task
}

/** Test case numbers are per project and continue from the highest one (TC-342 -> TC-343). */
function nextTestCaseKey(project) {
  const numbers = mockDb.testCases
    .filter((testCase) => testCase.projectId === project.id)
    .map((testCase) => Number(testCase.key.split('-')[1]) || 0)
  return `TC-${Math.max(0, ...numbers) + 1}`
}

export function insertTestCase(projectId, input) {
  const project = findProject(projectId)
  if (input.taskId) findTaskInProject(input.taskId, projectId)
  const timestamp = nowIso()

  const testCase = {
    id: newId('tc'),
    key: nextTestCaseKey(project),
    projectId,
    suite: input.suite,
    title: input.title,
    priority: input.priority,
    taskId: input.taskId ?? null,
    preconditions: input.preconditions ?? '',
    steps: input.steps.map(({ action, expected }) => ({ action, expected })),
    createdById: getMockCurrentUserId(),
    createdAt: timestamp,
    updatedAt: timestamp,
  }

  mockDb.testCases.push(testCase)
  recordActivity({
    projectId,
    type: 'created',
    action: 'created',
    target: testCase.key,
    detail: `“${testCase.title}”`,
  })
  return testCase
}

export function patchTestCase(testCaseId, changes) {
  const testCase = findTestCase(testCaseId)
  if (changes.taskId) findTaskInProject(changes.taskId, testCase.projectId)

  for (const field of EDITABLE_TEST_CASE_FIELDS) {
    if (field in changes) testCase[field] = changes[field]
  }
  testCase.updatedAt = nowIso()

  recordActivity({ projectId: testCase.projectId, type: 'updated', action: 'updated', target: testCase.key })
  return testCase
}

// ---------- Test results ----------

/** The bug a failed test hands to developers: what was run, what happened and where the evidence is. */
function buildBugDescription(testCase, notes, evidence) {
  const steps = testCase.steps
    .map((step, index) => `${index + 1}. ${step.action}\n   Expected: ${step.expected}`)
    .join('\n')
  const links = evidence.filter((item) => item.type === 'link').map((item) => `- ${item.url}`)
  const fileCount = evidence.filter((item) => item.type === 'file').length

  const description = [
    `Found by test case ${testCase.key} “${testCase.title}”.`,
    testCase.preconditions && `Preconditions: ${testCase.preconditions}`,
    `Steps:\n${steps}`,
    `Actual result:\n${notes}`,
    links.length > 0 && `Evidence links:\n${links.join('\n')}`,
    fileCount > 0 &&
      `${fileCount} evidence ${fileCount === 1 ? 'file is' : 'files are'} attached to the ${testCase.key} result in the QA Center.`,
  ]
    .filter(Boolean)
    .join('\n\n')

  return description.length > TASK_DESCRIPTION_MAX
    ? `${description.slice(0, TASK_DESCRIPTION_MAX - 1)}…`
    : description
}

/**
 * Records a result and, in the same step, does the bug handoff:
 *   failed + handoff 'create'  creates a bug task from the test case
 *   failed + handoff 'link'    links an existing bug (and can reopen it if it was In QA or Done)
 *   passed after a failure     a retest: keeps the bug reference and can close the bug
 * Returns { result, bugTask } where bugTask is the linked bug after any change, or null.
 */
export function insertTestResult(testCaseId, input) {
  const testCase = findTestCase(testCaseId)
  const notes = (input.notes ?? '').trim()

  if (!TEST_RESULT_STATUSES.some((item) => item.key === input.status)) {
    throw new Error('Choose a result: passed, failed or blocked.')
  }
  if (input.status !== 'passed' && !notes) {
    throw new Error('Describe what happened before saving a failed or blocked result.')
  }
  const fileCount = input.files?.length ?? 0
  const linkCount = input.links?.length ?? 0
  if (fileCount + linkCount > EVIDENCE_MAX_ITEMS) {
    throw new Error(`A result can have up to ${EVIDENCE_MAX_ITEMS} evidence items.`)
  }

  const evidence = [
    ...(input.files ?? []).map((file) => ({
      id: newId('ev'),
      ...mockStoredFile({ name: file.name, contentType: file.type, content: file }),
    })),
    ...(input.links ?? []).map((link) => ({ id: newId('ev'), type: 'link', name: link.name, url: link.url })),
  ]

  const previous = resultsForCase(mockDb.testResults, testCase.id)[0] ?? null
  const isRetest = previous?.status === 'failed'
  const handoff = input.status === 'failed' ? input.handoff : null
  let bugTask = null

  if (handoff?.type === 'create') {
    bugTask = insertTask(testCase.projectId, {
      title: handoff.title,
      description: buildBugDescription(testCase, notes, evidence),
      type: 'bug',
      status: 'todo',
      priority: handoff.priority,
      assigneeId: handoff.assigneeId ?? null,
    })
  } else if (handoff?.type === 'link') {
    bugTask = findTaskInProject(handoff.taskId, testCase.projectId)
    if (handoff.reopen && FIX_READY_STATUSES.includes(bugTask.status)) {
      bugTask = patchTask(bugTask.id, { status: 'todo' })
    }
  } else if (input.status === 'passed' && isRetest && previous.bugTaskId) {
    bugTask = mockDb.tasks.find((task) => task.id === previous.bugTaskId) ?? null
    if (bugTask && input.closeBug && bugTask.status !== 'done') {
      bugTask = patchTask(bugTask.id, { status: 'done' })
    }
  }

  const result = {
    id: newId('r'),
    testCaseId: testCase.id,
    projectId: testCase.projectId,
    status: input.status,
    notes,
    evidence,
    bugTaskId: bugTask?.id ?? null,
    retestOfResultId: isRetest ? previous.id : null,
    executedById: getMockCurrentUserId(),
    executedAt: nowIso(),
  }
  mockDb.testResults.push(result)

  const label = getResultMeta(result.status).label.toLowerCase()
  recordActivity({
    projectId: testCase.projectId,
    type: `test_${result.status}`,
    action: 'marked',
    target: testCase.key,
    detail: `as ${label}${isRetest ? ' on retest' : ''}${bugTask ? ` (${bugTask.key})` : ''}`,
  })

  return { result, bugTask }
}

// ---------- Team Chat ----------

const EXCERPT_LENGTH = 140
const excerptOf = (text) => (text.length > EXCERPT_LENGTH ? `${text.slice(0, EXCERPT_LENGTH - 1)}…` : text)

/**
 * A conversation ({ type: 'channel' | 'ticket', id }) with what messages and
 * notifications need to know about it. Ticket discussions belong to a task.
 */
function findConversation(conversation) {
  if (conversation.type === 'channel') {
    const channel = mockDb.channels.find((item) => item.id === conversation.id)
    if (!channel) throw new Error('This channel no longer exists.')
    return {
      projectId: channel.projectId,
      label: `#${channel.name}`,
      task: null,
      subject: { conversationType: 'channel', conversationId: channel.id, channelName: channel.name },
    }
  }
  if (conversation.type === 'ticket') {
    const task = findTask(conversation.id)
    return {
      projectId: task.projectId,
      label: task.key,
      task,
      subject: { conversationType: 'ticket', conversationId: task.id, taskKey: task.key },
    }
  }
  throw new Error('This conversation doesn’t exist.')
}

export function readMarkerFor(conversation, userId = getMockCurrentUserId()) {
  return mockDb.readMarkers[userId]?.[conversationKey(conversation)] ?? null
}

function setReadMarker(conversation, lastReadAt, userId = getMockCurrentUserId()) {
  mockDb.readMarkers[userId] ??= {}
  mockDb.readMarkers[userId][conversationKey(conversation)] = lastReadAt
}

export function insertChannel(projectId, input) {
  const project = findProject(projectId)
  const existingNames = mockDb.channels.filter((channel) => channel.projectId === projectId).map((channel) => channel.name)
  const errors = validateChannelForm(input, { existingNames })
  const firstError = Object.values(errors)[0]
  if (firstError) throw new Error(firstError)

  const channel = {
    id: newId('c'),
    projectId: project.id,
    name: input.name.trim(),
    description: (input.description ?? '').trim(),
    createdById: getMockCurrentUserId(),
    createdAt: nowIso(),
  }
  mockDb.channels.push(channel)
  setReadMarker({ type: 'channel', id: channel.id }, channel.createdAt)
  recordActivity({ projectId, type: 'created', action: 'created the channel', target: `#${channel.name}` })
  return channel
}

/**
 * Posts a message as the signed-in user. The server works out the mentions
 * (project members named as "@Full Name") and notifies:
 *   - everyone mentioned
 *   - in a ticket discussion, the task's assignee too (unless already notified)
 * Returns { message, notifiedUserIds }.
 */
export function insertMessage(conversation, input) {
  const { projectId, label, task, subject } = findConversation(conversation)
  const project = findProject(projectId)
  const body = (input.body ?? '').trim()

  if (!canWorkInProject(getMockCurrentPermissions(), getMockCurrentUserId(), project)) {
    throw new Error('Only members of this project can post here.')
  }
  if (!body) throw new Error('Write a message first.')
  if (body.length > MESSAGE_MAX) throw new Error(`Messages can be up to ${MESSAGE_MAX} characters.`)

  const members = mockDb.users.filter((user) => project.memberIds.includes(user.id))
  const message = {
    id: newId('m'),
    projectId,
    conversationType: conversation.type,
    conversationId: conversation.id,
    authorId: getMockCurrentUserId(),
    body,
    mentionIds: findMentionedUsers(body, members).map((user) => user.id),
    createdAt: nowIso(),
  }
  mockDb.messages.push(message)
  setReadMarker(conversation, message.createdAt)

  const messageSubject = { type: 'message', ...subject, messageId: message.id }
  const notifiedUserIds = new Set()
  for (const userId of message.mentionIds) {
    const notification = notify(userId, {
      type: 'mention',
      projectId,
      message: task ? 'mentioned you in the discussion on' : 'mentioned you in',
      target: label,
      excerpt: excerptOf(body),
      subject: messageSubject,
    })
    if (notification) notifiedUserIds.add(userId)
  }

  if (task) {
    if (task.assigneeId && !notifiedUserIds.has(task.assigneeId)) {
      const notification = notify(task.assigneeId, {
        type: 'discussion',
        projectId,
        message: 'replied in the discussion on',
        target: task.key,
        excerpt: excerptOf(body),
        subject: messageSubject,
      })
      if (notification) notifiedUserIds.add(task.assigneeId)
    }
    recordActivity({ projectId, type: 'comment', action: 'commented on', target: task.key, excerpt: excerptOf(body) })
  }

  return { message, notifiedUserIds: [...notifiedUserIds] }
}

/** Reading a conversation also reads your notifications about its messages. */
export function markConversationRead(conversation) {
  findConversation(conversation)
  const lastReadAt = nowIso()
  setReadMarker(conversation, lastReadAt)
  for (const notification of mockDb.notifications) {
    if (notification.userId === getMockCurrentUserId() && isAboutConversation(notification, conversation)) {
      notification.read = true
    }
  }
  return { lastReadAt }
}

// ---------- Notifications ----------

/** Marks the signed-in user's notifications with these ids as read. Returns the ids changed. */
export function markNotificationsRead(ids) {
  const changed = []
  for (const notification of mockDb.notifications) {
    if (notification.userId === getMockCurrentUserId() && ids.includes(notification.id) && !notification.read) {
      notification.read = true
      changed.push(notification.id)
    }
  }
  return { ids: changed }
}
