/*
 * Everything the dashboard needs for one project, in one call:
 *   tasks     -> GET /api/projects/{id}/tasks
 *   sprint    -> GET /api/projects/{id}/sprints/current   (204, so null, when none is running)
 *   qaSummary -> GET /api/projects/{id}/qa/summary        (204, so null, when nothing was run)
 *   activity  -> GET /api/projects/{id}/activity?limit=20
 *   members   -> GET /api/projects/{id}/members
 * and, separately, what the blocker radar adds to the tasks for those who can see Releases:
 *   releases, deployments, gitLinks -> GET /api/projects/{id}/releases, /deployments, /git-links
 * Separately so that when those fail, only the radar is affected: it falls back to the tasks alone
 * and the rest of the dashboard still shows.
 */
import { api } from './http.js'

const ACTIVITY_LIMIT = 20

/** @param {{ qa?: boolean }} sees  qa false: the QA Center isn't yours here, so no QA summary (null). */
export async function fetchProjectDashboard(projectId, { qa = true } = {}) {
  const base = `/projects/${encodeURIComponent(projectId)}`
  const options = { simulatable: true }
  const [tasks, sprint, qaSummary, activity, members] = await Promise.all([
    api.get(`${base}/tasks`, options),
    api.get(`${base}/sprints/current`, options),
    qa ? api.get(`${base}/qa/summary`, options) : Promise.resolve(null),
    api.get(`${base}/activity?limit=${ACTIVITY_LIMIT}`, options),
    api.get(`${base}/members`, options),
  ])
  return { tasks, sprint, qaSummary, activity, members }
}

/** The blocker radar's release data (only for those with releases.view in the project). */
export async function fetchBlockerSignals(projectId) {
  const base = `/projects/${encodeURIComponent(projectId)}`
  const options = { simulatable: true }
  const [releases, deployments, gitLinks] = await Promise.all([
    api.get(`${base}/releases`, options),
    api.get(`${base}/deployments`, options),
    api.get(`${base}/git-links`, options),
  ])
  return { releases, deployments, gitLinks }
}
