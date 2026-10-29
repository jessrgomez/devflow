/*
 * Labels and badge tones for releases and deployments (mirrors the backend's
 * Release and Deployment constants).
 */

export const RELEASE_STATUSES = [
  { key: 'planned', label: 'Planned', tone: 'blue' },
  { key: 'released', label: 'Released', tone: 'teal' },
]

export const ENVIRONMENTS = [
  { key: 'staging', label: 'Staging' },
  { key: 'production', label: 'Production' },
]

export const DEPLOYMENT_STATUSES = [
  { key: 'succeeded', label: 'Succeeded', tone: 'teal', icon: 'check-circle' },
  { key: 'failed', label: 'Failed', tone: 'red', icon: 'x-circle' },
]

/** Pull request states, as GitHub reports them. */
export const PULL_REQUEST_STATES = {
  open: { label: 'Open', tone: 'teal', icon: 'git-pull-request' },
  merged: { label: 'Merged', tone: 'violet', icon: 'git-merge' },
  closed: { label: 'Closed', tone: 'neutral', icon: 'git-pull-request' },
}

const byKey = (list, key) => list.find((item) => item.key === key) ?? list[0]

export const getReleaseStatusMeta = (key) => byKey(RELEASE_STATUSES, key)
export const getEnvironmentMeta = (key) => byKey(ENVIRONMENTS, key)
export const getDeploymentStatusMeta = (key) => byKey(DEPLOYMENT_STATUSES, key)
export const getPullRequestStateMeta = (state) => PULL_REQUEST_STATES[state] ?? PULL_REQUEST_STATES.open
