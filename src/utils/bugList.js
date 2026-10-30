/*
 * The Issues & Bugs list state, kept in the URL so a filtered list can be bookmarked
 * and shared: /issues?project=WEB&q=&status=&severity=&priority=&assignee=&sort=&page=
 * Pure functions.
 */
import { BUG_SEVERITIES, BUG_SORTS, BUG_STATUSES } from '@/constants/bugMeta.js'
import { TASK_PRIORITIES } from '@/constants/taskMeta.js'

export const ALL_PROJECTS = 'all'
export const UNASSIGNED = 'unassigned'
export const BUG_PAGE_SIZE = 20

const text = (value) => (typeof value === 'string' ? value : Array.isArray(value) ? text(value[0]) : '')
const oneOf = (list, value) => (list.some((item) => item.key === value) ? value : '')

/**
 * Reads the list state from the route query. Unknown values are dropped.
 * `project` is a project key, 'all', or '' (the selected project).
 */
export function readBugQuery(query) {
  const project = text(query.project).trim()
  return {
    project: project.toLowerCase() === ALL_PROJECTS ? ALL_PROJECTS : project.toUpperCase(),
    q: text(query.q).trim().slice(0, 100),
    status: oneOf(BUG_STATUSES, text(query.status)),
    severity: oneOf(BUG_SEVERITIES, text(query.severity)),
    priority: oneOf(TASK_PRIORITIES, text(query.priority)),
    assignee: text(query.assignee).trim(),
    sort: oneOf(BUG_SORTS, text(query.sort)) || 'newest',
    page: Math.max(0, (Number.parseInt(text(query.page), 10) || 1) - 1), // ?page= counts from 1
  }
}

/** The route query for a list state (defaults are left out, so URLs stay short). */
export function toBugQuery(state) {
  return {
    project: state.project || undefined,
    q: state.q || undefined,
    status: state.status || undefined,
    severity: state.severity || undefined,
    priority: state.priority || undefined,
    assignee: state.assignee || undefined,
    sort: state.sort && state.sort !== 'newest' ? state.sort : undefined,
    page: state.page ? String(state.page + 1) : undefined,
  }
}

/** How many filters (not the project, sort or page) are on. */
export function countBugFilters(state) {
  return ['q', 'status', 'severity', 'priority', 'assignee'].filter((key) => state[key]).length
}

/** The API parameters for a list state; projectId is the project's id or 'all'. */
export function toBugParams(state, projectId) {
  return {
    projectId,
    q: state.q,
    status: state.status,
    severity: state.severity,
    priority: state.priority,
    assigneeId: state.assignee,
    sort: state.sort,
    page: state.page,
    size: BUG_PAGE_SIZE,
  }
}

/** "21–40 of 57", or null when there is nothing to page through. */
export function describeBugPage(page) {
  if (!page || page.totalItems === 0) return null
  const first = page.page * page.size + 1
  return {
    first,
    last: first + page.items.length - 1,
    total: page.totalItems,
    page: page.page,
    totalPages: page.totalPages,
  }
}
