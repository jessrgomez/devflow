import { describe, expect, it } from 'vitest'
import {
  compareVersions,
  releaseLabel,
  releaseNotes,
  releaseProgress,
  releaseReadiness,
  sortReleases,
} from './releaseMetrics.js'

const release = { id: 'rel-1', version: '2.14.0', name: 'Invoices', description: '', status: 'planned', targetDate: '2026-11-14' }

const task = (id, fields) => ({ id, key: `WEB-${id}`, title: `Task ${id}`, type: 'task', status: 'todo', releaseId: 'rel-1', ...fields })

describe('compareVersions', () => {
  it('compares numbers as numbers and ignores a leading v', () => {
    expect(compareVersions('2.10.0', '2.9.1')).toBe(1)
    expect(compareVersions('v2.14.0', '2.14.0')).toBe(0)
    expect(compareVersions('2.14', '2.14.0')).toBe(0)
    expect(compareVersions('1.0.0', '1.0.1')).toBe(-1)
  })

  it('puts a pre-release before its release', () => {
    expect(compareVersions('3.0.0-rc.1', '3.0.0')).toBe(-1)
    expect(compareVersions('3.0.0-rc.2', '3.0.0-rc.10')).toBe(-1)
  })
})

describe('sortReleases', () => {
  it('lists the next planned release first and shipped ones newest first', () => {
    const sorted = sortReleases([
      { id: 'a', version: '2.12.0', status: 'released', releasedAt: '2026-10-01T10:00:00.000Z' },
      { id: 'b', version: '2.15.0', status: 'planned', targetDate: null },
      { id: 'c', version: '2.14.0', status: 'planned', targetDate: '2026-11-14' },
      { id: 'd', version: '2.13.0', status: 'released', releasedAt: '2026-10-20T10:00:00.000Z' },
      { id: 'e', version: '2.13.1', status: 'planned', targetDate: '2026-11-01' },
    ])
    expect(sorted.map((item) => item.id)).toEqual(['e', 'c', 'b', 'd', 'a'])
  })
})

describe('releaseLabel', () => {
  it('adds a v unless there is one', () => {
    expect(releaseLabel({ version: '2.14.0' })).toBe('v2.14.0')
    expect(releaseLabel({ version: 'V3' })).toBe('V3')
    expect(releaseLabel({ version: '2026.10' })).toBe('v2026.10')
  })
})

describe('releaseProgress', () => {
  it('counts only the release’s tasks', () => {
    const tasks = [task(1, { status: 'done' }), task(2), task(3, { releaseId: 'other' })]
    expect(releaseProgress(release, tasks)).toEqual({ total: 2, done: 1, percent: 50 })
    expect(releaseProgress(release, [])).toEqual({ total: 0, done: 0, percent: 0 })
  })
})

describe('releaseReadiness', () => {
  const ready = {
    tasks: [task(1, { status: 'done' }), task(2, { status: 'done', type: 'bug' })],
    testCases: [{ id: 'tc-1', key: 'TC-1', taskId: 1 }],
    results: [{ testCaseId: 'tc-1', status: 'passed', executedAt: '2026-10-28T10:00:00.000Z' }],
    deployments: [{ releaseId: 'rel-1', environment: 'staging', status: 'succeeded', deployedAt: '2026-10-28T11:00:00.000Z' }],
  }

  it('is ready when every check passes', () => {
    const readiness = releaseReadiness(release, ready)
    expect(readiness.ready).toBe(true)
    expect(readiness.items.map((item) => item.state)).toEqual(['ok', 'ok', 'ok', 'ok'])
  })

  it('names what is left: open tasks, open bugs, failing tests, a failed staging deployment', () => {
    const readiness = releaseReadiness(release, {
      tasks: [task(1), task(2, { type: 'bug' }), task(3, { status: 'done' })],
      testCases: [{ id: 'tc-1', key: 'TC-1', taskId: 1 }],
      results: [
        { testCaseId: 'tc-1', status: 'passed', executedAt: '2026-10-27T10:00:00.000Z' },
        { testCaseId: 'tc-1', status: 'failed', executedAt: '2026-10-28T10:00:00.000Z' },
      ],
      deployments: [
        { releaseId: 'rel-1', environment: 'staging', status: 'succeeded', deployedAt: '2026-10-27T10:00:00.000Z' },
        { releaseId: 'rel-1', environment: 'staging', status: 'failed', deployedAt: '2026-10-28T10:00:00.000Z' },
      ],
    })
    expect(readiness.ready).toBe(false)
    const byKey = Object.fromEntries(readiness.items.map((item) => [item.key, item]))
    expect(byKey.tasks.detail).toBe('1 of 3 done; still open: WEB-1, WEB-2.')
    expect(byKey.bugs.detail).toBe('1 open bug: WEB-2.')
    expect(byKey.tests.state).toBe('problem') // the newest result counts, not the older pass
    expect(byKey.testing.detail).toBe('The latest Staging deployment failed.')
  })

  it('counts a UAT deployment for testing, and not a development one', () => {
    const deployed = (environment) =>
      releaseReadiness(release, {
        ...ready,
        deployments: [{ releaseId: 'rel-1', environment, status: 'succeeded', deployedAt: '2026-10-28T11:00:00.000Z' }],
      }).items.find((item) => item.key === 'testing')
    expect(deployed('uat')).toMatchObject({ state: 'ok', detail: 'The latest UAT deployment succeeded.' })
    expect(deployed('development')).toMatchObject({ state: 'problem', detail: 'Not deployed to Staging or UAT yet.' })
  })

  it('treats an empty release as not ready, and no linked tests as nothing to check', () => {
    const readiness = releaseReadiness(release, { tasks: [], testCases: [], results: [], deployments: [] })
    const byKey = Object.fromEntries(readiness.items.map((item) => [item.key, item]))
    expect(byKey.tasks.state).toBe('problem')
    expect(byKey.tests.state).toBe('none')
    expect(byKey.testing.detail).toBe('Not deployed to Staging or UAT yet.')
  })
})

describe('releaseNotes', () => {
  it('groups finished tasks into New, Fixes and Improvements', () => {
    const notes = releaseNotes({ ...release, description: 'Invoices for everyone.' }, [
      task(10, { type: 'story', status: 'done', title: 'Invoice table' }),
      task(9, { type: 'bug', status: 'done', title: 'Safari date picker' }),
      task(2, { type: 'task', status: 'done', title: 'Drop unused locales' }),
      task(11, { type: 'story', status: 'in_progress', title: 'Not finished' }),
    ])
    expect(notes).toBe(
      [
        '## v2.14.0: Invoices (2026-11-14)',
        '',
        'Invoices for everyone.',
        '',
        '### New',
        '- WEB-10 Invoice table',
        '',
        '### Fixes',
        '- WEB-9 Safari date picker',
        '',
        '### Improvements',
        '- WEB-2 Drop unused locales',
      ].join('\n'),
    )
  })

  it('says when nothing is done yet and uses the release date once shipped', () => {
    const notes = releaseNotes({ ...release, name: '', status: 'released', releasedAt: '2026-10-20T09:00:00.000Z' }, [])
    expect(notes).toBe('## v2.14.0 (2026-10-20)\n\n_Nothing in this release is done yet._')
  })
})
