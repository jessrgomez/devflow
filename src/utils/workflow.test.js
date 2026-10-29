import { describe, expect, it } from 'vitest'
import { PERMISSIONS } from '@/constants/roles.js'
import { findMentionQuery, parseMessageBody, suggestMentions } from './chatMessages.js'
import { computeQaSummary } from './dashboardMetrics.js'
import { canWorkInProject, readOnlyReason } from './permissions.js'
import { isReadyForRetest, summarizeTestResults } from './qaMetrics.js'
import { filterTasks, groupTasksByStatus } from './taskFilters.js'

describe('board', () => {
  const tasks = [
    { id: 1, key: 'WEB-1', title: 'Invoice table', status: 'todo', priority: 'low', assigneeId: 'u-1', type: 'story' },
    { id: 2, key: 'WEB-2', title: 'Safari bug', status: 'todo', priority: 'critical', assigneeId: null, type: 'bug' },
    { id: 3, key: 'WEB-3', title: 'Docs', status: 'done', priority: 'medium', assigneeId: 'u-2', type: 'task' },
  ]

  it('filters by text, assignee and type', () => {
    expect(filterTasks(tasks, { q: 'web-2' }).map((task) => task.id)).toEqual([2])
    expect(filterTasks(tasks, { assignee: 'me' }, { currentUserId: 'u-1' }).map((task) => task.id)).toEqual([1])
    expect(filterTasks(tasks, { assignee: 'unassigned' }).map((task) => task.id)).toEqual([2])
    expect(filterTasks(tasks, { type: 'task' }).map((task) => task.id)).toEqual([3])
  })

  it('groups into workflow columns, highest priority first', () => {
    const columns = groupTasksByStatus(tasks)
    expect(columns.map((column) => column.key)).toEqual(['todo', 'in_progress', 'in_review', 'qa', 'done'])
    expect(columns[0].tasks.map((task) => task.key)).toEqual(['WEB-2', 'WEB-1'])
  })
})

describe('permissions (the UI side of AccessPolicy)', () => {
  const project = { memberIds: ['u-1'] }

  it('lets members work only in their projects, managers everywhere, viewers nowhere', () => {
    expect(canWorkInProject([PERMISSIONS.WORK_IN_OWN_PROJECTS], 'u-1', project)).toBe(true)
    expect(canWorkInProject([PERMISSIONS.WORK_IN_OWN_PROJECTS], 'u-2', project)).toBe(false)
    expect(canWorkInProject([PERMISSIONS.WORK_IN_ANY_PROJECT], 'u-2', project)).toBe(true)
    expect(canWorkInProject([], 'u-1', project)).toBe(false)
    expect(readOnlyReason([])).toBe('Your role (viewer) can see everything but not make changes.')
  })
})

describe('QA', () => {
  it('summarizes by each case’s newest result', () => {
    const summary = summarizeTestResults(
      [{ id: 'a' }, { id: 'b' }, { id: 'c' }],
      [
        { testCaseId: 'a', status: 'failed', executedAt: '2026-10-27T10:00:00.000Z' },
        { testCaseId: 'a', status: 'passed', executedAt: '2026-10-28T10:00:00.000Z' },
        { testCaseId: 'b', status: 'blocked', executedAt: '2026-10-28T09:00:00.000Z' },
      ],
    )
    expect(summary).toEqual({ passed: 1, failed: 0, blocked: 1, notRun: 1, lastRunAt: '2026-10-28T10:00:00.000Z' })
    expect(computeQaSummary(summary).passRate).toBe(50)
  })

  it('is ready for retest once the bug from a failure is in QA', () => {
    expect(isReadyForRetest({ status: 'failed' }, { status: 'qa' })).toBe(true)
    expect(isReadyForRetest({ status: 'failed' }, { status: 'in_progress' })).toBe(false)
    expect(isReadyForRetest({ status: 'passed' }, { status: 'done' })).toBe(false)
  })
})

describe('chat mentions', () => {
  const users = [
    { id: 'u-1', name: 'Alex Rivera' },
    { id: 'u-7', name: 'Alex' },
  ]

  it('finds the @query being typed', () => {
    expect(findMentionQuery('Thanks @Ale', 11)).toEqual({ start: 7, query: 'Ale' })
    expect(findMentionQuery('mail@example', 12)).toBeNull()
  })

  it('suggests matching people', () => {
    expect(suggestMentions(users, 'riv').map((user) => user.id)).toEqual(['u-1'])
  })

  it('renders mentions and task keys as pieces, never HTML, longest name first', () => {
    const pieces = parseMessageBody('@Alex Rivera see WEB-1 <b>', {
      mentionedUsers: users,
      tasksByKey: { 'WEB-1': { key: 'WEB-1' } },
    })
    expect(pieces.map((piece) => piece.type)).toEqual(['mention', 'text', 'task', 'text'])
    expect(pieces[0].user.id).toBe('u-1')
    expect(pieces.at(-1).text).toBe(' <b>')
  })
})
