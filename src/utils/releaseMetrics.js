/*
 * Pure functions for the Releases page: ordering, progress, the readiness
 * checklist and release notes. No Vue, no API calls (unit tested).
 */
import { ENVIRONMENTS, getEnvironmentMeta } from '@/constants/releaseMeta.js'
import { latestResultByCase } from './qaMetrics.js'
import { normalizeVersion } from './releaseValidation.js'

const NOTE_SECTIONS = [
  { type: 'story', title: 'New' },
  { type: 'bug', title: 'Fixes' },
  { type: 'task', title: 'Improvements' },
]

/**
 * Compares versions part by part, numbers as numbers: 2.10.0 is after 2.9.1.
 * A leading "v" is ignored; a pre-release ("2.0.0-rc.1") comes before the release.
 */
export function compareVersions(a, b) {
  const [aMain, aPre = ''] = normalizeVersion(a).split('-', 2)
  const [bMain, bPre = ''] = normalizeVersion(b).split('-', 2)
  const aParts = aMain.split(/[.+_]/)
  const bParts = bMain.split(/[.+_]/)
  for (let i = 0; i < Math.max(aParts.length, bParts.length); i++) {
    const order = comparePart(aParts[i] ?? '0', bParts[i] ?? '0')
    if (order !== 0) return order
  }
  if (aPre === bPre) return 0
  if (!aPre) return 1
  if (!bPre) return -1
  return comparePart(aPre, bPre)
}

function comparePart(a, b) {
  const numberA = Number(a)
  const numberB = Number(b)
  if (Number.isInteger(numberA) && Number.isInteger(numberB)) return Math.sign(numberA - numberB)
  return a.localeCompare(b, undefined, { numeric: true })
}

/**
 * Planned releases first, the next one due on top (no target date last, then by version),
 * then released ones, most recent first.
 */
export function sortReleases(releases) {
  const planned = releases
    .filter((release) => release.status !== 'released')
    .sort((a, b) => {
      if (a.targetDate !== b.targetDate) {
        if (!a.targetDate) return 1
        if (!b.targetDate) return -1
        return a.targetDate.localeCompare(b.targetDate)
      }
      return compareVersions(a.version, b.version)
    })
  const released = releases
    .filter((release) => release.status === 'released')
    .sort((a, b) => (b.releasedAt ?? '').localeCompare(a.releasedAt ?? '') || compareVersions(b.version, a.version))
  return [...planned, ...released]
}

/** Is this where QA tests (staging, UAT)? */
export function isTestingEnvironment(environment) {
  return ENVIRONMENTS.some((candidate) => candidate.key === environment && candidate.testing)
}

/** "staging or UAT" */
function testingEnvironmentNames() {
  const names = ENVIRONMENTS.filter((environment) => environment.testing).map((environment) => environment.label)
  return names.length > 1 ? `${names.slice(0, -1).join(', ')} or ${names.at(-1)}` : names.join('')
}

/** "v2.14.0" (unless the version already starts with a v). */
export function releaseLabel(release) {
  return /^v\d/i.test(release.version) ? release.version : `v${release.version}`
}

export function tasksInRelease(release, tasks) {
  return tasks.filter((task) => task.releaseId === release.id)
}

/** { total, done, percent } of the release's tasks. */
export function releaseProgress(release, tasks) {
  const releaseTasks = tasksInRelease(release, tasks)
  const done = releaseTasks.filter((task) => task.status === 'done').length
  return {
    total: releaseTasks.length,
    done,
    percent: releaseTasks.length ? Math.round((done / releaseTasks.length) * 100) : 0,
  }
}

/** The release's deployments, newest first. */
export function deploymentsOf(release, deployments) {
  return deployments
    .filter((deployment) => deployment.releaseId === release.id)
    .sort((a, b) => b.deployedAt.localeCompare(a.deployedAt))
}

function keyList(tasks, limit = 3) {
  const keys = tasks.slice(0, limit).map((task) => task.key)
  const more = tasks.length - keys.length
  return more > 0 ? `${keys.join(', ')} and ${more} more` : keys.join(', ')
}

/**
 * The checklist shown before shipping. Each item: { key, label, state, detail },
 * state 'ok' | 'problem' | 'none' (nothing to check). `ready` when nothing is a problem.
 *
 * @param {Object} release
 * @param {{ tasks, testCases, results, deployments }} data  The project's.
 */
export function releaseReadiness(release, { tasks, testCases, results, deployments }) {
  const releaseTasks = tasksInRelease(release, tasks)
  const open = releaseTasks.filter((task) => task.status !== 'done')
  const openBugs = open.filter((task) => task.type === 'bug')

  const taskIds = new Set(releaseTasks.map((task) => task.id))
  const linkedCases = testCases.filter((testCase) => taskIds.has(testCase.taskId))
  const latest = latestResultByCase(results)
  const failing = linkedCases.filter((testCase) => ['failed', 'blocked'].includes(latest[testCase.id]?.status))
  const notRun = linkedCases.filter((testCase) => !latest[testCase.id])

  // Staging or UAT, whichever was deployed last: some teams test on one, some on both.
  const lastTesting = deploymentsOf(release, deployments).find((deployment) => isTestingEnvironment(deployment.environment))
  const lastTestingLabel = lastTesting ? getEnvironmentMeta(lastTesting.environment).label : ''

  const items = [
    {
      key: 'tasks',
      label: 'All tasks done',
      state: releaseTasks.length === 0 ? 'problem' : open.length ? 'problem' : 'ok',
      detail:
        releaseTasks.length === 0
          ? 'No tasks are planned into this release yet.'
          : `${releaseTasks.length - open.length} of ${releaseTasks.length} done${open.length ? `; still open: ${keyList(open)}` : ''}.`,
    },
    {
      key: 'bugs',
      label: 'No open bugs',
      state: openBugs.length ? 'problem' : 'ok',
      detail: openBugs.length
        ? `${openBugs.length} open ${openBugs.length === 1 ? 'bug' : 'bugs'}: ${keyList(openBugs)}.`
        : 'Every bug in this release is fixed.',
    },
    {
      key: 'tests',
      label: 'Tests passing',
      state: linkedCases.length === 0 ? 'none' : failing.length ? 'problem' : 'ok',
      detail:
        linkedCases.length === 0
          ? 'No test cases are linked to these tasks.'
          : failing.length
            ? `${failing.length} of ${linkedCases.length} linked test ${linkedCases.length === 1 ? 'case' : 'cases'} failed or blocked: ${keyList(failing)}.`
            : `${linkedCases.length - notRun.length} of ${linkedCases.length} linked test cases passed${notRun.length ? `; ${notRun.length} not run yet` : ''}.`,
    },
    {
      key: 'testing',
      label: 'Deployed for testing',
      state: lastTesting?.status === 'succeeded' ? 'ok' : 'problem',
      detail: !lastTesting
        ? `Not deployed to ${testingEnvironmentNames()} yet.`
        : lastTesting.status === 'succeeded'
          ? `The latest ${lastTestingLabel} deployment succeeded.`
          : `The latest ${lastTestingLabel} deployment failed.`,
    },
  ]
  return { items, ready: items.every((item) => item.state !== 'problem') }
}

/**
 * Release notes in Markdown from the release's finished tasks, grouped as
 * New (stories), Fixes (bugs) and Improvements (tasks).
 */
export function releaseNotes(release, tasks) {
  const done = tasksInRelease(release, tasks)
    .filter((task) => task.status === 'done')
    .sort((a, b) => a.key.localeCompare(b.key, undefined, { numeric: true }))
  const date = release.releasedAt ? release.releasedAt.slice(0, 10) : release.targetDate
  const heading = [`## ${releaseLabel(release)}`, release.name ? `: ${release.name}` : '', date ? ` (${date})` : '']
  const lines = [heading.join('')]
  if (release.description) lines.push('', release.description)

  for (const section of NOTE_SECTIONS) {
    const sectionTasks = done.filter((task) => task.type === section.type)
    if (!sectionTasks.length) continue
    lines.push('', `### ${section.title}`, ...sectionTasks.map((task) => `- ${task.key} ${task.title}`))
  }
  if (!done.length) lines.push('', '_Nothing in this release is done yet._')
  return lines.join('\n')
}
