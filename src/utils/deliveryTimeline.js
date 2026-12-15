/*
 * "Saan na?": where one task is on its way to production, from data the app already has
 * (the task, its pull requests and commits, its release and that release's deployments).
 * Pure functions, no Vue and no API calls (unit tested). Used by the task panel's timeline
 * and the Delivery page.
 *
 * Steps, in order:
 *   started      the task left To do
 *   code         the developer's pull request (commits alone: still in development)
 *   review       In review, then passed (In QA or Done)
 *   release      planned into a release
 *   testing      the release is on a testing environment (staging, UAT) with the merged code
 *   qa           In QA, then Done (passed QA)
 *   production   the release is on production
 *
 * Each step: { key, label, state, detail, at } (the testing step also `where`: the environment's
 * label, when the task can be tested there). state is
 *   'done'      finished
 *   'current'   where the task is now (one step at most, from its status)
 *   'problem'   blocks the step the task is at (QA can't test: not deployed, failed, old build)
 *   'upcoming'  later
 *   'skipped'   passed over without it (reviewed without a pull request, done without a release)
 * The task's status decides where it is; Git links and deployments fill in the details, so a
 * team that doesn't use releases or GitHub still gets a sensible timeline.
 */
import { ENVIRONMENTS, getEnvironmentMeta } from '@/constants/releaseMeta.js'
import { deploymentsOf, isTestingEnvironment, releaseLabel } from './releaseMetrics.js'

const STATUS_ORDER = ['todo', 'in_progress', 'in_review', 'qa', 'done']

const reached = (task, status) => STATUS_ORDER.indexOf(task.status) >= STATUS_ORDER.indexOf(status)
const plural = (count, one, many) => `${count} ${count === 1 ? one : many}`

/** The newest succeeded deployment per environment key, of the release's deployments. */
export function liveDeployments(release, deployments) {
  const live = {}
  if (!release) return live
  for (const deployment of deploymentsOf(release, deployments)) {
    if (deployment.status === 'succeeded' && !live[deployment.environment]) live[deployment.environment] = deployment
  }
  return live
}

/** The furthest environment (ENVIRONMENTS order) the release has a succeeded deployment on, or null. */
export function furthestEnvironment(release, deployments) {
  const live = liveDeployments(release, deployments)
  return ENVIRONMENTS.filter((environment) => live[environment.key]).at(-1)?.key ?? null
}

/** When the task's code was last merged (its newest merged pull request), or null. */
export function lastMergedAt(links) {
  return (
    links
      .filter((link) => link.kind === 'pull_request' && link.state === 'merged')
      .map((link) => link.updatedAt)
      .sort()
      .at(-1) ?? null
  )
}

/** "#42 merged", "#42 and 1 more open", or '' (newest first; open ones before merged ones). */
function pullRequestSummary(links) {
  const pullRequests = links.filter((link) => link.kind === 'pull_request' && link.state !== 'closed')
  if (!pullRequests.length) return ''
  const open = pullRequests.filter((link) => link.state === 'open')
  const shown = open.length ? open : pullRequests
  const newest = [...shown].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))[0]
  const more = shown.length > 1 ? ` and ${shown.length - 1} more` : ''
  return `#${newest.externalId}${more} ${open.length ? 'open' : 'merged'}`
}

function codeStep(task, links) {
  const step = { key: 'code', label: 'Pull request', at: null }
  const summary = pullRequestSummary(links)
  const commits = links.filter((link) => link.kind === 'commit').length
  if (reached(task, 'in_review')) {
    return summary ? { ...step, state: 'done', detail: summary } : { ...step, state: 'skipped', detail: 'No pull request mentions it' }
  }
  const detail = summary || (commits ? `${plural(commits, 'commit', 'commits')}, no pull request yet` : '')
  if (task.status === 'in_progress') return { ...step, state: 'current', detail: detail || 'In development' }
  return { ...step, state: 'upcoming', detail }
}

/**
 * Where QA can test it: the release's newest succeeded staging or UAT deployment that has the
 * task's code. A failed redeploy doesn't stop QA while an earlier good build with the code is there.
 */
function testingStep(task, release, deployments, links) {
  const step = { key: 'testing', label: 'Test environment', at: null }
  if (!release) {
    return reached(task, 'done')
      ? { ...step, state: 'skipped', detail: '' }
      : { ...step, state: 'upcoming', detail: 'Tracked once it’s in a release' }
  }
  // While the task is in QA, anything that stops QA testing it is a problem; before, it's just later.
  const blocking = task.status === 'qa' ? 'problem' : 'upcoming'
  const testing = deploymentsOf(release, deployments).filter((deployment) => isTestingEnvironment(deployment.environment))
  const newest = testing[0]
  const live = testing.find((deployment) => deployment.status === 'succeeded')
  if (!newest) {
    return reached(task, 'done')
      ? { ...step, state: 'skipped', detail: `${releaseLabel(release)} wasn’t deployed to staging or UAT` }
      : { ...step, state: blocking, detail: `${releaseLabel(release)} isn’t on staging or UAT yet` }
  }
  const label = (deployment) => getEnvironmentMeta(deployment.environment).label
  const testable = (deployment) => ({
    ...step,
    state: 'done',
    detail: `${releaseLabel(release)} on ${label(deployment)}`,
    at: deployment.deployedAt,
    where: label(deployment),
  })
  if (reached(task, 'done')) return live ? testable(live) : { ...step, state: 'skipped', detail: '' }
  if (live && hasCodeIn(task, links, live.deployedAt)) return testable(live)

  // No good build with this task's code: say why, most useful first.
  if (newest.status === 'failed') {
    return {
      ...step,
      state: blocking,
      detail: `The ${label(newest)} deployment of ${releaseLabel(release)} failed`,
      at: newest.deployedAt,
    }
  }
  if (lastMergedAt(links)) {
    return {
      ...step,
      state: blocking,
      detail: `Merged after the last ${label(live)} deployment: needs a new one`,
      at: live.deployedAt,
    }
  }
  // Still being written or reviewed: the release is there, this task's code isn't yet.
  return { ...step, state: 'upcoming', detail: `Not in it yet (${releaseLabel(release)} is on ${label(live)})`, at: null }
}

/**
 * Is the task's code in a deployment made at `deployedAt`? Its newest pull request was merged
 * before it; without merged pull requests, only a task that passed review (In QA, Done) is assumed
 * to be in it, since its release was deployed with it.
 */
export function hasCodeIn(task, links, deployedAt) {
  const merged = lastMergedAt(links)
  if (merged) return merged <= deployedAt
  return reached(task, 'qa')
}

/**
 * @param {Object} task
 * @param {{ links?: Object[], release?: Object|null, deployments?: Object[] }} context
 *   links: the task's Git links; release: the task's release (or null); deployments: the project's
 * @returns {{ steps: Object[], now: Object|null, inProduction: boolean }} now: the current step
 *   (null once the task is done and there's nothing left to wait for)
 */
export function taskTimeline(task, { links = [], release = null, deployments = [] } = {}) {
  const production = liveDeployments(release, deployments).production ?? null
  const testing = testingStep(task, release, deployments, links)
  const steps = [
    {
      key: 'started',
      label: 'Started',
      state: reached(task, 'in_progress') ? 'done' : 'current',
      detail: reached(task, 'in_progress') ? '' : 'Waiting in To do',
      at: null,
    },
    codeStep(task, links),
    {
      key: 'review',
      label: 'Code review',
      state: reached(task, 'qa') ? 'done' : task.status === 'in_review' ? 'current' : 'upcoming',
      detail: reached(task, 'qa') ? 'Passed' : task.status === 'in_review' ? 'Waiting for a reviewer' : '',
      at: null,
    },
    {
      key: 'release',
      label: 'Release',
      state: release ? 'done' : reached(task, 'done') ? 'skipped' : 'upcoming',
      detail: release
        ? `In ${releaseLabel(release)}${release.name ? ` · ${release.name}` : ''}`
        : reached(task, 'done') ? 'Not planned into a release' : 'Not planned into a release yet',
      at: null,
    },
    testing,
    {
      key: 'qa',
      label: 'QA',
      state: reached(task, 'done') ? 'done' : task.status === 'qa' ? 'current' : 'upcoming',
      detail: reached(task, 'done')
        ? 'Passed QA'
        : task.status === 'qa'
          ? testing.where ? `Being tested on ${testing.where}` : 'Being tested'
          : '',
      at: null,
    },
    {
      key: 'production',
      label: 'Production',
      state: production ? 'done' : reached(task, 'done') && release ? 'current' : 'upcoming',
      detail: production
        ? `Released in ${releaseLabel(release)}`
        : reached(task, 'done') && release ? `Waiting for ${releaseLabel(release)} to ship` : '',
      at: production?.deployedAt ?? null,
    },
  ]
  return { steps, now: steps.find((step) => step.state === 'current') ?? null, inProduction: Boolean(production) }
}

/** One line for "where is it now?": "QA · Being tested on Staging", "In production", "Done". */
export function whereNow(timeline) {
  if (timeline.now) return timeline.now.detail ? `${timeline.now.label} · ${timeline.now.detail}` : timeline.now.label
  return timeline.inProduction ? 'In production' : 'Done'
}

/** The steps that block the current one (shown as warnings). */
export function timelineProblems(timeline) {
  return timeline.steps.filter((step) => step.state === 'problem')
}
