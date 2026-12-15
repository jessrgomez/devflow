import { describe, expect, it } from 'vitest'
import { WAITING, deliveryBoard, environmentStatus, filterBoard } from './deliveryBoard.js'

const release = (id, version) => ({ id, version, name: '', status: 'planned' })
const task = (number, status, releaseId = null, extra = {}) => ({
  id: `t-${number}`, key: `WEB-${number}`, status, releaseId, assigneeId: null, type: 'task', ...extra,
})
const deploy = (releaseId, environment, status, deployedAt) => ({ releaseId, environment, status, deployedAt })
const merged = (taskId, updatedAt) => ({ taskId, kind: 'pull_request', state: 'merged', externalId: '1', updatedAt })

const releases = [release('r-13', '2.13.0'), release('r-14', '2.14.0'), release('r-15', '2.15.0')]
const deployments = [
  deploy('r-13', 'staging', 'succeeded', '2026-11-01T10:00:00.000Z'),
  deploy('r-13', 'production', 'succeeded', '2026-11-05T10:00:00.000Z'),
  deploy('r-14', 'staging', 'succeeded', '2026-11-20T10:00:00.000Z'),
  deploy('r-15', 'uat', 'failed', '2026-11-22T10:00:00.000Z'),
]
const columnOf = (board, key) => board.columns.find((column) => column.key === key)
const keysIn = (board, key) => columnOf(board, key).cards.map((card) => card.task.key)

describe('environmentStatus', () => {
  it('names the release on each environment and a failed newest deployment', () => {
    const status = environmentStatus(releases, deployments)
    expect(status.staging.current.release.version).toBe('2.14.0')
    expect(status.production.current.release.version).toBe('2.13.0')
    expect(status.uat).toMatchObject({ current: null, used: true })
    expect(status.uat.failed.release.version).toBe('2.15.0')
    expect(status.development).toEqual({ current: null, failed: null, used: false })
  })
})

describe('deliveryBoard', () => {
  const tasks = [
    task(1, 'qa', 'r-14'), // on staging, in QA: ready to test
    task(2, 'done', 'r-13'), // on production now
    task(3, 'in_review', 'r-15'), // its release failed on UAT, so waiting
    task(4, 'in_review'), // code in review, no release: waiting
    task(5, 'todo'), // not started: nowhere
    task(6, 'qa', 'r-14'), // on staging but merged after the deployment
    task(7, 'done'), // done without a release: nowhere
  ]
  const gitLinks = [merged('t-6', '2026-11-21T10:00:00.000Z'), merged('t-1', '2026-11-19T10:00:00.000Z')]
  const board = deliveryBoard({ releases, deployments, tasks, gitLinks })

  it('puts each task in the furthest environment its release reached', () => {
    expect(board.columns.map((column) => column.key)).toEqual([WAITING, 'staging', 'uat', 'production'])
    expect(keysIn(board, 'staging')).toEqual(['WEB-1', 'WEB-6'])
    expect(keysIn(board, 'production')).toEqual(['WEB-2'])
    expect(keysIn(board, WAITING)).toEqual(['WEB-3', 'WEB-4'])
    expect(keysIn(board, 'uat')).toEqual([])
  })

  it('marks what QA can test now and what needs a new deployment', () => {
    const cards = Object.fromEntries(board.columns.flatMap((column) => column.cards).map((card) => [card.task.key, card]))
    expect(cards['WEB-1']).toMatchObject({ readyToTest: true, needsDeployment: false })
    expect(cards['WEB-6']).toMatchObject({ readyToTest: false, needsDeployment: true })
    expect(board.counts).toEqual({ readyToTest: 1, waiting: 2, needsDeployment: 1 })
  })

  it('keeps work still being written or reviewed off the environment its release is on', () => {
    const board = deliveryBoard({
      releases,
      deployments,
      tasks: [task(20, 'todo', 'r-14'), task(21, 'in_progress', 'r-14'), task(22, 'in_review', 'r-14'), task(23, 'in_review', 'r-14')],
      gitLinks: [merged('t-23', '2026-11-19T10:00:00.000Z')],
    })
    expect(keysIn(board, 'staging')).toEqual(['WEB-23']) // merged before the staging deployment
    expect(keysIn(board, WAITING)).toEqual(['WEB-22']) // in review, not merged: ready, not deployed
  })

  it('shows only the release on production now, not older shipped ones', () => {
    const later = deliveryBoard({
      releases,
      deployments: [...deployments, deploy('r-14', 'production', 'succeeded', '2026-11-25T10:00:00.000Z')],
      tasks,
      gitLinks: [],
    })
    expect(keysIn(later, 'production')).toEqual(['WEB-1', 'WEB-6'])
  })

  it('shows development once something was deployed there', () => {
    const withDev = deliveryBoard({
      releases,
      deployments: [deploy('r-15', 'development', 'succeeded', '2026-11-23T10:00:00.000Z')],
      tasks,
      gitLinks: [merged('t-3', '2026-11-22T10:00:00.000Z')],
    })
    expect(withDev.columns.map((column) => column.key)).toEqual([WAITING, 'development', 'staging', 'production'])
    expect(keysIn(withDev, 'development')).toEqual(['WEB-3'])
  })

  it('says which stories and tasks on their way to QA have no handoff', () => {
    const withHandoffs = deliveryBoard({ releases, deployments, tasks, gitLinks, handoffs: [{ taskId: 't-1' }] })
    const cards = Object.fromEntries(withHandoffs.columns.flatMap((column) => column.cards).map((card) => [card.task.key, card.handoff]))
    expect(cards).toMatchObject({ 'WEB-1': 'written', 'WEB-6': 'missing', 'WEB-4': 'missing', 'WEB-2': null })
    const bug = deliveryBoard({ releases, deployments, gitLinks: [], tasks: [task(9, 'qa', null, { type: 'bug' })] })
    expect(bug.columns[0].cards[0].handoff).toBeNull()
  })

  it('filters to what is ready to test, or to my work', () => {
    const mine = deliveryBoard({
      releases, deployments, gitLinks: [], tasks: [task(1, 'qa', 'r-14', { assigneeId: 'u-1' }), task(4, 'in_review')],
    })
    expect(filterBoard(mine, 'ready', 'u-1').columns.flatMap((column) => column.cards).map((card) => card.task.key)).toEqual(['WEB-1'])
    expect(filterBoard(mine, 'mine', 'u-1').columns.flatMap((column) => column.cards).map((card) => card.task.key)).toEqual(['WEB-1'])
    expect(filterBoard(mine, 'all', 'u-1')).toBe(mine)
  })
})
