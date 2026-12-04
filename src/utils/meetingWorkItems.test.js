import { describe, expect, it } from 'vitest'
import {
  LINK_BATCH_MAX,
  countLabel,
  filterCandidates,
  groupWorkItems,
  splitTaskMeetings,
  taskCandidates,
  toggleSelected,
} from './meetingWorkItems.js'

const items = [
  { taskId: 't-142', key: 'WEB-142', title: 'Build responsive invoice history table', type: 'story', status: 'in_progress', assigneeId: 'u-1' },
  { taskId: 't-147', key: 'WEB-147', title: 'Billing address autocomplete returns duplicates', type: 'bug', status: 'in_progress', assigneeId: 'u-3' },
  { taskId: 't-136', key: 'WEB-136', title: 'Regression test pass for the checkout flow', type: 'task', status: 'qa', assigneeId: null },
]

describe('meeting work items', () => {
  it('splits linked work into tasks and bugs, keeping the order', () => {
    expect(groupWorkItems(items)).toEqual({ tasks: [items[0], items[2]], bugs: [items[1]] })
    expect(groupWorkItems()).toEqual({ tasks: [], bugs: [] })
  })

  it('filters the picker by words in the key or title, status and assignee', () => {
    expect(filterCandidates(items, { query: 'web-14' }).map((i) => i.key)).toEqual(['WEB-142', 'WEB-147'])
    expect(filterCandidates(items, { query: '  INVOICE   table ' }).map((i) => i.key)).toEqual(['WEB-142'])
    expect(filterCandidates(items, { status: 'qa' }).map((i) => i.key)).toEqual(['WEB-136'])
    expect(filterCandidates(items, { assigneeId: 'u-3' }).map((i) => i.key)).toEqual(['WEB-147'])
    expect(filterCandidates(items, { assigneeId: 'unassigned' }).map((i) => i.key)).toEqual(['WEB-136'])
    expect(filterCandidates(items, { query: 'nothing like this' })).toEqual([])
    expect(filterCandidates(items)).toEqual(items)
  })

  it('offers tasks and stories (not bugs or unsynced drafts) in the task picker', () => {
    const local = { id: 'local-1', key: 'WEB-?', title: 'Draft', type: 'task', localDraft: true }
    expect(taskCandidates([...items, local]).map((i) => i.key)).toEqual(['WEB-142', 'WEB-136'])
  })

  it('selects several, unselects, and stops at the batch limit', () => {
    expect(toggleSelected([], 'a')).toEqual(['a'])
    expect(toggleSelected(['a', 'b'], 'a')).toEqual(['b'])
    const full = Array.from({ length: LINK_BATCH_MAX }, (_, i) => `t-${i}`)
    expect(toggleSelected(full, 'one-more')).toBe(full)
    expect(toggleSelected(full, 't-0')).toHaveLength(LINK_BATCH_MAX - 1)
  })

  it('counts what is linked', () => {
    expect(countLabel(1, 'tasks')).toBe('1 task')
    expect(countLabel(3, 'tasks')).toBe('3 tasks')
    expect(countLabel(1, 'bugs')).toBe('1 issue or bug')
    expect(countLabel(2, 'bugs')).toBe('2 issues and bugs')
  })

  it('puts a task’s upcoming meetings first', () => {
    const next = { id: 'a', occurrences: ['2026-12-07T01:30:00Z'], cancelledAt: null }
    const over = { id: 'b', occurrences: [], cancelledAt: null }
    const cancelled = { id: 'c', occurrences: [], cancelledAt: '2026-12-01T00:00:00Z' }
    expect(splitTaskMeetings([over, next, cancelled])).toEqual({ upcoming: [next], past: [over, cancelled] })
  })
})
