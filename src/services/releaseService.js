/*
 * Releases, deployments and Git links.
 *   fetchProjectReleases(projectId)       -> GET  /api/projects/{projectId}/releases
 *                                            GET  /api/projects/{projectId}/deployments
 *                                            GET  /api/projects/{projectId}/git-links
 *                                            GET  /api/projects/{projectId}/tasks, /test-cases, /test-results
 *   fetchProjectDelivery(projectId)       -> GET  /api/projects/{projectId}/releases, /deployments,
 *                                                 /git-links, /tasks, /handoffs
 *   fetchReleases(projectId)              -> GET  /api/projects/{projectId}/releases
 *   fetchDeployments(projectId)           -> GET  /api/projects/{projectId}/deployments
 *   createRelease(projectId, input)       -> POST  /api/projects/{projectId}/releases
 *   updateRelease(releaseId, changes)     -> PATCH /api/releases/{releaseId}
 *   recordDeployment(releaseId, input)    -> POST  /api/releases/{releaseId}/deployments
 *   fetchTaskGitLinks(taskId)             -> GET  /api/tasks/{taskId}/git-links
 * Tasks join or leave a release with taskService.updateTask(taskId, { releaseId }).
 * Commits and pull requests are linked by the GitHub webhook (backend/README.md).
 */
import { api } from './http.js'

/**
 * Everything the Releases page shows for one project: tasks, test cases and
 * results are included for the readiness checklist and release notes.
 */
export async function fetchProjectReleases(projectId) {
  const base = `/projects/${encodeURIComponent(projectId)}`
  const options = { simulatable: true }
  const [releases, deployments, gitLinks, tasks, testCases, results] = await Promise.all([
    api.get(`${base}/releases`, options),
    api.get(`${base}/deployments`, options),
    api.get(`${base}/git-links`, options),
    api.get(`${base}/tasks`, options),
    api.get(`${base}/test-cases`, options),
    api.get(`${base}/test-results`, options),
  ])
  return { releases, deployments, gitLinks, tasks, testCases, results }
}

/** What the Delivery page needs for one project (no test data: it doesn't need the QA Center). */
export async function fetchProjectDelivery(projectId) {
  const base = `/projects/${encodeURIComponent(projectId)}`
  const options = { simulatable: true }
  const [releases, deployments, gitLinks, tasks, handoffs] = await Promise.all([
    api.get(`${base}/releases`, options),
    api.get(`${base}/deployments`, options),
    api.get(`${base}/git-links`, options),
    api.get(`${base}/tasks`, options),
    api.get(`${base}/handoffs`, options),
  ])
  return { releases, deployments, gitLinks, tasks, handoffs }
}

export function fetchReleases(projectId) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/releases`)
}

/** The project's deployments, newest first. */
export function fetchDeployments(projectId) {
  return api.get(`/projects/${encodeURIComponent(projectId)}/deployments`)
}

/** input: { version, name, description, targetDate } */
export function createRelease(projectId, input) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/releases`, { body: input })
}

/** changes: any of { version, name, description, targetDate } */
export function updateRelease(releaseId, changes) {
  return api.patch(`/releases/${encodeURIComponent(releaseId)}`, { body: changes })
}

/** input: { environment, status, commitSha, url, notes }. A successful production deployment ships the release. */
export function recordDeployment(releaseId, input) {
  return api.post(`/releases/${encodeURIComponent(releaseId)}/deployments`, { body: input })
}

export function fetchTaskGitLinks(taskId) {
  return api.get(`/tasks/${encodeURIComponent(taskId)}/git-links`)
}
