/*
 * Blocker radar (dashboard): work in a project that has stopped moving, so nobody has to ask.
 * Pure functions, no Vue and no API calls (unit tested).
 *
 *   failed-deployment  the newest deployment on an environment failed            (red)
 *   qa-blocked         In QA, but QA can't test it: its release isn't on staging   (amber)
 *                      or UAT, that deployment failed, or its code is newer
 *   stuck-review       In review with no change for REVIEW_DAYS or more            (amber)
 *   stuck-qa           In QA with no change for QA_DAYS or more                    (amber)
 *   open-pull-request  a pull request open PULL_REQUEST_DAYS or more on unfinished work (blue)
 *
 * "No change" uses the task's updatedAt (any edit), so the radar never claims more than it knows.
 * One item per task at most, the most serious. Git links, deployments and releases are only
 * there for those who can see Releases; without them the radar uses the tasks alone.
 */
import { getEnvironmentMeta } from '@/constants/releaseMeta.js'
import { environmentStatus } from './deliveryBoard.js'
import { taskTimeline, timelineProblems } from './deliveryTimeline.js'
import { releaseLabel } from './releaseMetrics.js'

export const REVIEW_DAYS = 2
export const QA_DAYS = 3
export const PULL_REQUEST_DAYS = 3

const DAY_MS = 24 * 60 * 60 * 1000
const SEVERITY = { red: 0, amber: 1, blue: 2 }

const daysSince = (iso, now) => Math.floor((now.getTime() - Date.parse(iso)) / DAY_MS)
const days = (count) => `${count} ${count === 1 ? 'day' : 'days'}`

/**
 * @param {{ tasks: Object[], gitLinks?: Object[], deployments?: Object[], releases?: Object[] }} data
 * @param {Date} [now]
 * @returns {Object[]} [{ id, kind, tone, icon, title, detail, task, age }], most serious first
 */
export function findBlockers({ tasks, gitLinks = [], deployments = [], releases = [] }, now = new Date()) {
  const items = []
  const releasesById = Object.fromEntries(releases.map((release) => [release.id, release]))
  const linksByTask = {}
  for (const link of gitLinks) (linksByTask[link.taskId] ??= []).push(link)

  // Environments whose newest deployment failed.
  const status = environmentStatus(releases, deployments)
  for (const [environment, { failed }] of Object.entries(status)) {
    if (!failed) continue
    items.push({
      id: `deploy-${environment}`,
      kind: 'failed-deployment',
      tone: 'red',
      icon: 'x-circle',
      title: `${getEnvironmentMeta(environment).label}: ${releaseLabel(failed.release)} failed to deploy`,
      detail: !status[environment].current
        ? 'Nothing is running there from DevFlow’s records.'
        : status[environment].current.release.id === failed.release.id
          ? `The earlier ${releaseLabel(failed.release)} build is still running there.`
          : `Still on ${releaseLabel(status[environment].current.release)}.`,
      task: null,
      age: daysSince(failed.deployment.deployedAt, now),
    })
  }

  for (const task of tasks) {
    if (task.status === 'done' || task.status === 'todo') continue
    const links = linksByTask[task.id] ?? []
    const idle = daysSince(task.updatedAt, now)
    const release = releasesById[task.releaseId] ?? null

    // In QA but not testable (only knowable with the release data).
    if (task.status === 'qa' && release) {
      const [problem] = timelineProblems(taskTimeline(task, { links, release, deployments }))
      if (problem) {
        items.push({
          id: `task-${task.id}`,
          kind: 'qa-blocked',
          tone: 'amber',
          icon: 'alert',
          title: 'QA can’t test it yet',
          detail: `${problem.detail}.`,
          task,
          age: idle,
        })
        continue
      }
    }
    if (task.status === 'in_review' && idle >= REVIEW_DAYS) {
      items.push({
        id: `task-${task.id}`,
        kind: 'stuck-review',
        tone: 'amber',
        icon: 'clock',
        title: 'Waiting for code review',
        detail: `No change in ${days(idle)}.`,
        task,
        age: idle,
      })
      continue
    }
    if (task.status === 'qa' && idle >= QA_DAYS) {
      items.push({
        id: `task-${task.id}`,
        kind: 'stuck-qa',
        tone: 'amber',
        icon: 'clock',
        title: 'Waiting in QA',
        detail: `No change in ${days(idle)}.`,
        task,
        age: idle,
      })
      continue
    }
    const oldestOpen = links
      .filter((link) => link.kind === 'pull_request' && link.state === 'open')
      .sort((a, b) => a.createdAt.localeCompare(b.createdAt))[0]
    if (oldestOpen && daysSince(oldestOpen.createdAt, now) >= PULL_REQUEST_DAYS) {
      const open = daysSince(oldestOpen.createdAt, now)
      items.push({
        id: `task-${task.id}`,
        kind: 'open-pull-request',
        tone: 'blue',
        icon: 'git-pull-request',
        title: `Pull request #${oldestOpen.externalId} open for ${days(open)}`,
        detail: oldestOpen.title ? `“${oldestOpen.title}”` : '',
        task,
        age: open,
      })
    }
  }

  return items.sort((a, b) => SEVERITY[a.tone] - SEVERITY[b.tone] || b.age - a.age)
}
