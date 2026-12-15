import { describe, expect, it } from 'vitest'
import { findBlockers } from './blockers.js'

const now = new Date('2026-12-01T12:00:00.000Z')
const daysAgo = (count) => new Date(now.getTime() - count * 24 * 60 * 60 * 1000).toISOString()
const task = (number, status, updatedDaysAgo, extra = {}) => ({
  id: `t-${number}`, key: `WEB-${number}`, status, releaseId: null, updatedAt: daysAgo(updatedDaysAgo), ...extra,
})
const pr = (taskId, number, state, openedDaysAgo) => ({
  taskId, kind: 'pull_request', externalId: String(number), state, title: 'Add login', createdAt: daysAgo(openedDaysAgo), updatedAt: daysAgo(openedDaysAgo),
})
const release = { id: 'r-1', version: '2.14.0', name: '' }
const kinds = (items) => items.map((item) => [item.kind, item.task?.key ?? null])

describe('findBlockers', () => {
  it('finds work stuck in review and QA, but not recent or finished work', () => {
    const items = findBlockers(
      {
        tasks: [
          task(1, 'in_review', 3),
          task(2, 'in_review', 1),
          task(3, 'qa', 4),
          task(4, 'qa', 2),
          task(5, 'done', 30),
          task(6, 'todo', 30),
        ],
      },
      now,
    )
    expect(kinds(items)).toEqual([['stuck-qa', 'WEB-3'], ['stuck-review', 'WEB-1']])
    expect(items[0].detail).toBe('No change in 4 days.')
  })

  it('finds pull requests open too long on unfinished work', () => {
    const items = findBlockers(
      {
        tasks: [task(1, 'in_progress', 0), task(2, 'in_progress', 0), task(3, 'done', 0)],
        gitLinks: [pr('t-1', 42, 'open', 5), pr('t-2', 43, 'open', 1), pr('t-3', 44, 'open', 9)],
      },
      now,
    )
    expect(kinds(items)).toEqual([['open-pull-request', 'WEB-1']])
    expect(items[0].title).toBe('Pull request #42 open for 5 days')
  })

  it('puts a failed deployment first, and says what is still running there', () => {
    const items = findBlockers(
      {
        tasks: [task(1, 'in_review', 5)],
        releases: [release, { id: 'r-0', version: '2.13.0', name: '' }],
        deployments: [
          { releaseId: 'r-0', environment: 'staging', status: 'succeeded', deployedAt: daysAgo(3) },
          { releaseId: 'r-1', environment: 'staging', status: 'failed', deployedAt: daysAgo(1) },
        ],
      },
      now,
    )
    expect(kinds(items)).toEqual([['failed-deployment', null], ['stuck-review', 'WEB-1']])
    expect(items[0]).toMatchObject({ title: 'Staging: v2.14.0 failed to deploy', detail: 'Still on v2.13.0.', tone: 'red' })
  })

  it('says the earlier build still runs when a redeploy of the same release fails', () => {
    const [item] = findBlockers(
      {
        tasks: [],
        releases: [release],
        deployments: [
          { releaseId: 'r-1', environment: 'staging', status: 'succeeded', deployedAt: daysAgo(2) },
          { releaseId: 'r-1', environment: 'staging', status: 'failed', deployedAt: daysAgo(1) },
        ],
      },
      now,
    )
    expect(item.detail).toBe('The earlier v2.14.0 build is still running there.')
  })

  it('says when QA cannot test a task, once per task', () => {
    const items = findBlockers(
      {
        tasks: [task(1, 'qa', 5, { releaseId: 'r-1' })],
        releases: [release],
        deployments: [],
      },
      now,
    )
    expect(kinds(items)).toEqual([['qa-blocked', 'WEB-1']])
    expect(items[0].detail).toBe('v2.14.0 isn’t on staging or UAT yet.')
  })

  it('works from the tasks alone for someone who cannot see Releases', () => {
    expect(findBlockers({ tasks: [task(1, 'qa', 5, { releaseId: 'r-1' })] }, now).map((item) => item.kind)).toEqual(['stuck-qa'])
  })
})
