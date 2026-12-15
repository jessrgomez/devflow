/*
 * The Delivery page: what is on each environment of a project, and what is waiting to get
 * there. Pure functions, no Vue and no API calls (unit tested).
 *
 * A task sits in the column of the furthest environment its release has a succeeded deployment
 * on (development < staging < UAT < production), once its code can be there (merged, or In QA or
 * Done); work still being written or reviewed isn't on any environment. Production shows only the release that is on
 * production now, not everything ever shipped. "Waiting for a deployment" has the work whose
 * code is ready (in review, in QA, merged, or done in a release) but isn't deployed anywhere yet.
 *
 * Each card: { task, release, environment, readyToTest, needsDeployment, deployedAt, handoff }
 *   readyToTest      In QA, and on staging or UAT with its latest code
 *   needsDeployment  its code was merged after its release was deployed there
 *   handoff          'written', 'missing' (a story or task in review or QA without one), or null
 */
import { ENVIRONMENTS } from '@/constants/releaseMeta.js'
import { furthestEnvironment, lastMergedAt, liveDeployments } from './deliveryTimeline.js'
import { isTestingEnvironment } from './releaseMetrics.js'

export const WAITING = 'waiting'

/** Environments always shown; the others only once something was deployed there. */
const ALWAYS_SHOWN = ['staging', 'production']

const STATUS_RANK = { qa: 0, in_review: 1, in_progress: 2, todo: 3, done: 4 }

function byStatusThenKey(a, b) {
  return (
    (STATUS_RANK[a.task.status] ?? 9) - (STATUS_RANK[b.task.status] ?? 9) ||
    a.task.key.localeCompare(b.task.key, undefined, { numeric: true })
  )
}

/** The project's Git links grouped by task id. */
function linksByTask(gitLinks) {
  const grouped = {}
  for (const link of gitLinks) (grouped[link.taskId] ??= []).push(link)
  return grouped
}

/**
 * Per environment: the release on it now (its newest succeeded deployment) and, when the newest
 * deployment there failed, that one.
 * @returns {Object<string, { current: { release, deployment }|null, failed: { release, deployment }|null, used: boolean }>}
 */
export function environmentStatus(releases, deployments) {
  const releasesById = Object.fromEntries(releases.map((release) => [release.id, release]))
  const newestFirst = [...deployments].sort((a, b) => b.deployedAt.localeCompare(a.deployedAt))
  const status = {}
  for (const environment of ENVIRONMENTS) {
    const here = newestFirst.filter((deployment) => deployment.environment === environment.key && releasesById[deployment.releaseId])
    const succeeded = here.find((deployment) => deployment.status === 'succeeded')
    const newest = here[0]
    status[environment.key] = {
      current: succeeded ? { release: releasesById[succeeded.releaseId], deployment: succeeded } : null,
      failed: newest?.status === 'failed' ? { release: releasesById[newest.releaseId], deployment: newest } : null,
      used: here.length > 0,
    }
  }
  return status
}

/** Whether QA has the developer's handoff: only asked of stories and tasks on their way to QA. */
function handoffState(task, handoffIds) {
  if (task.type === 'bug') return null
  if (handoffIds.has(task.id)) return 'written'
  return task.status === 'in_review' || task.status === 'qa' ? 'missing' : null
}

/** Is the task's code ready to be deployed (or should it already be)? */
function isCodeReady(task, links, release) {
  if (task.status === 'in_review' || task.status === 'qa') return true
  if (task.status === 'done') return Boolean(release)
  return task.status === 'in_progress' && links.some((link) => link.kind === 'pull_request' && link.state === 'merged')
}

/**
 * @param {{ releases, deployments, tasks, gitLinks, handoffs? }} data  The project's.
 * @returns {{ columns: Object[], counts: { readyToTest, waiting, needsDeployment } }}
 *   columns: [{ key, label, tone, environment (null for waiting), current, failed, cards }]
 */
export function deliveryBoard({ releases, deployments, tasks, gitLinks, handoffs = [] }) {
  const handoffIds = new Set(handoffs.map((handoff) => handoff.taskId))
  const releasesById = Object.fromEntries(releases.map((release) => [release.id, release]))
  const links = linksByTask(gitLinks)
  const status = environmentStatus(releases, deployments)
  const productionReleaseId = status.production.current?.release.id ?? null

  const cardsByColumn = { [WAITING]: [] }
  for (const environment of ENVIRONMENTS) cardsByColumn[environment.key] = []

  for (const task of tasks) {
    const release = releasesById[task.releaseId] ?? null
    const taskLinks = links[task.id] ?? []
    const environment = release ? furthestEnvironment(release, deployments) : null
    const merged = lastMergedAt(taskLinks)
    // On that environment only once some of its code can be there: merged, or past review (no Git
    // links). A task still being written or reviewed isn't in its release's builds yet.
    const deployed = Boolean(environment) && (Boolean(merged) || task.status === 'qa' || task.status === 'done')

    if (!deployed) {
      if (isCodeReady(task, taskLinks, release)) {
        cardsByColumn[WAITING].push({
          task,
          release,
          environment: null,
          readyToTest: false,
          needsDeployment: false,
          deployedAt: null,
          handoff: handoffState(task, handoffIds),
        })
      }
      continue
    }
    // Shipped in an earlier release: history, not what's on production now.
    if (environment === 'production' && release.id !== productionReleaseId) continue

    const deployedAt = liveDeployments(release, deployments)[environment].deployedAt
    const needsDeployment = Boolean(merged && merged > deployedAt) && task.status !== 'done'
    cardsByColumn[environment].push({
      task,
      release,
      environment,
      readyToTest: task.status === 'qa' && isTestingEnvironment(environment) && !needsDeployment,
      needsDeployment,
      deployedAt,
      handoff: handoffState(task, handoffIds),
    })
  }

  const columns = [
    { key: WAITING, label: 'Waiting for a deployment', tone: 'neutral', environment: null, current: null, failed: null },
    ...ENVIRONMENTS.filter((environment) => ALWAYS_SHOWN.includes(environment.key) || status[environment.key].used).map(
      (environment) => ({
        key: environment.key,
        label: environment.label,
        tone: environment.tone,
        environment,
        current: status[environment.key].current,
        failed: status[environment.key].failed,
      }),
    ),
  ].map((column) => ({ ...column, cards: cardsByColumn[column.key].sort(byStatusThenKey) }))

  const all = Object.values(cardsByColumn).flat()
  return {
    columns,
    counts: {
      readyToTest: all.filter((card) => card.readyToTest).length,
      waiting: cardsByColumn[WAITING].length,
      needsDeployment: all.filter((card) => card.needsDeployment).length,
    },
  }
}

/** Keeps the cards a filter asks for: 'all', 'ready' (ready to test) or 'mine' (assigned to userId). */
export function filterBoard(board, filter, userId) {
  if (filter !== 'ready' && filter !== 'mine') return board
  const keep = filter === 'ready' ? (card) => card.readyToTest : (card) => card.task.assigneeId === userId
  return { ...board, columns: board.columns.map((column) => ({ ...column, cards: column.cards.filter(keep) })) }
}
