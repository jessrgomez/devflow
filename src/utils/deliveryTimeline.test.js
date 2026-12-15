import { describe, expect, it } from 'vitest'
import { furthestEnvironment, lastMergedAt, taskTimeline, timelineProblems, whereNow } from './deliveryTimeline.js'

const task = (status, extra = {}) => ({ id: 't-1', key: 'WEB-142', status, releaseId: null, ...extra })
const release = { id: 'rel-1', version: '2.14.0', name: '', status: 'planned' }
const pr = (number, state, updatedAt = '2026-11-20T10:00:00.000Z') => ({
  id: `pr-${number}`, kind: 'pull_request', externalId: String(number), state, createdAt: '2026-11-19T10:00:00.000Z', updatedAt,
})
const commit = (sha) => ({ id: `c-${sha}`, kind: 'commit', externalId: sha, createdAt: '2026-11-19T10:00:00.000Z' })
const deploy = (environment, status, deployedAt) => ({ releaseId: 'rel-1', environment, status, deployedAt })
const stateOf = (timeline) => Object.fromEntries(timeline.steps.map((step) => [step.key, step.state]))
const stepOf = (timeline, key) => timeline.steps.find((step) => step.key === key)

describe('taskTimeline', () => {
  it('starts at To do with everything ahead', () => {
    const timeline = taskTimeline(task('todo'))
    expect(stateOf(timeline)).toEqual({
      started: 'current', code: 'upcoming', review: 'upcoming', release: 'upcoming',
      testing: 'upcoming', qa: 'upcoming', production: 'upcoming',
    })
    expect(whereNow(timeline)).toBe('Started · Waiting in To do')
  })

  it('shows the open pull request while in development, and commits when there is none', () => {
    expect(whereNow(taskTimeline(task('in_progress'), { links: [pr(42, 'open')] }))).toBe('Pull request · #42 open')
    expect(whereNow(taskTimeline(task('in_progress'), { links: [commit('abc1234'), commit('def5678')] }))).toBe(
      'Pull request · 2 commits, no pull request yet',
    )
    expect(whereNow(taskTimeline(task('in_progress')))).toBe('Pull request · In development')
  })

  it('waits for a reviewer in review, and skips the pull request step when none mentions the task', () => {
    const timeline = taskTimeline(task('in_review'))
    expect(stateOf(timeline)).toMatchObject({ started: 'done', code: 'skipped', review: 'current' })
    expect(whereNow(timeline)).toBe('Code review · Waiting for a reviewer')
  })

  it('is being tested on the environment its release is on', () => {
    const timeline = taskTimeline(task('qa', { releaseId: 'rel-1' }), {
      links: [pr(42, 'merged', '2026-11-20T10:00:00.000Z')],
      release,
      deployments: [deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z')],
    })
    expect(stateOf(timeline)).toEqual({
      started: 'done', code: 'done', review: 'done', release: 'done', testing: 'done', qa: 'current', production: 'upcoming',
    })
    expect(stepOf(timeline, 'code').detail).toBe('#42 merged')
    expect(stepOf(timeline, 'testing').detail).toBe('v2.14.0 on Staging')
    expect(whereNow(timeline)).toBe('QA · Being tested on Staging')
    expect(timelineProblems(timeline)).toEqual([])
  })

  it('takes the newest staging or UAT deployment, and ignores development', () => {
    const timeline = taskTimeline(task('qa', { releaseId: 'rel-1' }), {
      release,
      deployments: [
        deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z'),
        deploy('uat', 'succeeded', '2026-11-22T10:00:00.000Z'),
        deploy('development', 'succeeded', '2026-11-23T10:00:00.000Z'),
      ],
    })
    expect(whereNow(timeline)).toBe('QA · Being tested on UAT')
  })

  it('flags what stops QA: not deployed, a failed deployment, or code merged after the deployment', () => {
    const inQa = task('qa', { releaseId: 'rel-1' })
    const notDeployed = taskTimeline(inQa, { release })
    expect(timelineProblems(notDeployed).map((step) => step.detail)).toEqual(['v2.14.0 isn’t on staging or UAT yet'])
    expect(whereNow(notDeployed)).toBe('QA · Being tested')

    const failed = taskTimeline(inQa, { release, deployments: [deploy('staging', 'failed', '2026-11-21T10:00:00.000Z')] })
    expect(timelineProblems(failed).map((step) => step.detail)).toEqual(['The Staging deployment of v2.14.0 failed'])

    const stale = taskTimeline(inQa, {
      release,
      links: [pr(42, 'merged', '2026-11-22T10:00:00.000Z')],
      deployments: [deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z')],
    })
    expect(timelineProblems(stale).map((step) => step.detail)).toEqual([
      'Merged after the last Staging deployment: needs a new one',
    ])
  })

  it('keeps a task testable when a redeploy fails but the earlier good build has its code', () => {
    const timeline = taskTimeline(task('qa', { releaseId: 'rel-1' }), {
      release,
      links: [pr(42, 'merged', '2026-11-20T10:00:00.000Z')],
      deployments: [
        deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z'),
        deploy('staging', 'failed', '2026-11-22T10:00:00.000Z'),
      ],
    })
    expect(timelineProblems(timeline)).toEqual([])
    expect(whereNow(timeline)).toBe('QA · Being tested on Staging')
  })

  it('does not count a deployment that came before the task’s code', () => {
    const inProgress = taskTimeline(task('in_progress', { releaseId: 'rel-1' }), {
      release,
      deployments: [deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z')],
    })
    expect(stepOf(inProgress, 'testing')).toMatchObject({ state: 'upcoming', detail: 'Not in it yet (v2.14.0 is on Staging)' })
    const mergedBefore = taskTimeline(task('in_review', { releaseId: 'rel-1' }), {
      release,
      links: [pr(42, 'merged', '2026-11-20T10:00:00.000Z')],
      deployments: [deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z')],
    })
    expect(stepOf(mergedBefore, 'testing').state).toBe('done')
  })

  it('does not call a missing deployment a problem before the task reaches QA', () => {
    const timeline = taskTimeline(task('in_review', { releaseId: 'rel-1' }), { release })
    expect(stepOf(timeline, 'testing').state).toBe('upcoming')
    expect(timelineProblems(timeline)).toEqual([])
  })

  it('waits for the release to ship once done, then is in production', () => {
    const done = task('done', { releaseId: 'rel-1' })
    const staged = [deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z')]
    const waiting = taskTimeline(done, { release, deployments: staged })
    expect(whereNow(waiting)).toBe('Production · Waiting for v2.14.0 to ship')

    const shipped = taskTimeline(done, {
      release,
      deployments: [...staged, deploy('production', 'succeeded', '2026-11-25T10:00:00.000Z')],
    })
    expect(shipped.now).toBeNull()
    expect(whereNow(shipped)).toBe('In production')
    expect(stepOf(shipped, 'production')).toMatchObject({ state: 'done', at: '2026-11-25T10:00:00.000Z' })
  })

  it('is simply done for a team that does not use releases', () => {
    const timeline = taskTimeline(task('done'))
    expect(stateOf(timeline)).toMatchObject({ release: 'skipped', testing: 'skipped', qa: 'done', production: 'upcoming' })
    expect(whereNow(timeline)).toBe('Done')
  })

  it('leaves closed pull requests out', () => {
    const timeline = taskTimeline(task('in_review'), { links: [pr(41, 'closed'), pr(42, 'open')] })
    expect(stepOf(timeline, 'code').detail).toBe('#42 open')
  })
})

describe('furthestEnvironment and lastMergedAt', () => {
  it('finds the furthest environment with a succeeded deployment', () => {
    expect(furthestEnvironment(release, [])).toBeNull()
    expect(
      furthestEnvironment(release, [
        deploy('uat', 'failed', '2026-11-22T10:00:00.000Z'),
        deploy('staging', 'succeeded', '2026-11-21T10:00:00.000Z'),
      ]),
    ).toBe('staging')
  })

  it('takes the newest merge', () => {
    expect(lastMergedAt([pr(1, 'merged', '2026-11-01T00:00:00.000Z'), pr(2, 'merged', '2026-11-03T00:00:00.000Z'), pr(3, 'open')])).toBe(
      '2026-11-03T00:00:00.000Z',
    )
    expect(lastMergedAt([])).toBeNull()
  })
})
