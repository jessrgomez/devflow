import { describe, expect, it } from 'vitest'
import { groupResults, highlightParts, resultBadge, resultRoute } from './search.js'

describe('groupResults', () => {
  it('groups in display order, skips empty categories and marks the ones with more', () => {
    const groups = groupResults(
      [
        { type: 'release', key: '2.14.0' },
        { type: 'task', key: 'WEB-1' },
        { type: 'task', key: 'WEB-2' },
      ],
      ['task'],
    )
    expect(groups.map((group) => [group.label, group.results.length, group.more])).toEqual([
      ['Tasks', 2, true],
      ['Releases', 1, false],
    ])
  })
})

describe('highlightParts', () => {
  it('marks the search text, case-insensitively, every time it appears', () => {
    expect(highlightParts('Invoice table: invoices', 'INVOICE')).toEqual([
      { text: 'Invoice', match: true },
      { text: ' table: ', match: false },
      { text: 'invoice', match: true },
      { text: 's', match: false },
    ])
  })

  it('falls back to the words when the whole text isn’t there', () => {
    expect(highlightParts('Build invoice history table', 'invoice table').filter((part) => part.match)).toEqual([
      { text: 'invoice', match: true },
      { text: 'table', match: true },
    ])
  })

  it('treats special characters literally and never produces HTML', () => {
    expect(highlightParts('Fix (a+b) <b>now</b>', '(a+b)')).toEqual([
      { text: 'Fix ', match: false },
      { text: '(a+b)', match: true },
      { text: ' <b>now</b>', match: false },
    ])
    expect(highlightParts('Nothing here', 'zz')).toEqual([{ text: 'Nothing here', match: false }])
  })
})

describe('resultRoute', () => {
  const projects = [
    { id: 'p-web', key: 'WEB', memberIds: ['u-1', 'u-2'] },
    { id: 'p-pay', key: 'PAY', memberIds: ['u-2'] },
  ]

  it('opens tasks in their board, bugs in Issues & Bugs, test cases in QA, releases in Releases', () => {
    expect(resultRoute({ type: 'task', key: 'WEB-142', projectKey: 'WEB' })).toEqual({
      name: 'project-board',
      params: { projectKey: 'WEB' },
      query: { task: 'WEB-142' },
    })
    expect(resultRoute({ type: 'bug', key: 'PAY-61', projectKey: 'PAY' })).toEqual({
      name: 'bug',
      params: { bugKey: 'PAY-61' },
    })
    expect(resultRoute({ type: 'testCase', key: 'TC-342', projectKey: 'WEB' })).toEqual({
      name: 'qa',
      params: { projectKey: 'WEB' },
      query: { case: 'TC-342' },
    })
    expect(resultRoute({ type: 'release', key: '2.14.0', projectKey: 'WEB' }).query).toEqual({ release: '2.14.0' })
    expect(resultRoute({ type: 'project', key: 'PAY' })).toEqual({ name: 'project-board', params: { projectKey: 'PAY' } })
  })

  it('opens people on Team & roles for admins, else on a shared project board', () => {
    const priya = { type: 'person', id: 'u-2', title: 'Priya Natarajan' }
    expect(resultRoute(priya, { isAdmin: true })).toEqual({ name: 'team', query: { q: 'Priya Natarajan' } })
    expect(resultRoute(priya, { projects, currentProjectId: 'p-pay' }).params).toEqual({ projectKey: 'PAY' })
    expect(resultRoute(priya, { projects }).query).toEqual({ assignee: 'u-2' })
    expect(resultRoute({ type: 'person', id: 'u-9', title: 'Nobody' }, { projects })).toBeNull()
  })
})

describe('resultBadge', () => {
  it('labels statuses and roles', () => {
    expect(resultBadge({ type: 'task', status: 'in_progress' })).toBe('In progress')
    expect(resultBadge({ type: 'release', status: 'released' })).toBe('Released')
    expect(resultBadge({ type: 'person', status: 'manager' })).toBe('Manager')
    expect(resultBadge({ type: 'project' })).toBe('')
  })
})
