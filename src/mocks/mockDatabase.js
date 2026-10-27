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
import { getStatusMeta } from '@/constants/taskMeta.js'
import { mockActivity } from './activity.js'
import { mockNotifications } from './notifications.js'
import { mockProjects } from './projects.js'
import { mockQaSummaries } from './qaSummaries.js'
import { mockSprints } from './sprints.js'
import { mockTasks } from './tasks.js'
import { MOCK_CURRENT_USER_ID, mockUsers } from './users.js'

export const mockDb = {
  users: structuredClone(mockUsers),
  projects: structuredClone(mockProjects),
  tasks: structuredClone(mockTasks),
  sprints: structuredClone(mockSprints),
  qaSummaries: structuredClone(mockQaSummaries),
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
    actorId: MOCK_CURRENT_USER_ID,
    createdAt: nowIso(),
    ...entry,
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
    reporterId: MOCK_CURRENT_USER_ID,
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
