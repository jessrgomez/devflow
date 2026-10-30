/*
 * Global search helpers (pure functions): result categories, grouping, the
 * matched text to highlight, and the page each result opens.
 * To search a new module: add its category here and its query in the backend's
 * SearchService; GlobalSearch.vue needs no change.
 */
import { getReleaseStatusMeta } from '@/constants/releaseMeta.js'
import { getRoleMeta } from '@/constants/roles.js'
import { getStatusMeta } from '@/constants/taskMeta.js'

/** The API ignores shorter searches. */
export const SEARCH_MIN_LENGTH = 2

/** In display order. */
export const SEARCH_CATEGORIES = [
  { type: 'task', label: 'Tasks', icon: 'check-square' },
  { type: 'bug', label: 'Bugs', icon: 'bug' },
  { type: 'project', label: 'Projects', icon: 'folder' },
  { type: 'person', label: 'People', icon: 'user' },
  { type: 'testCase', label: 'QA', icon: 'qa' },
  { type: 'release', label: 'Releases', icon: 'rocket' },
]

/** [{ type, label, icon, results, more }] for the categories that have results, in display order. */
export function groupResults(results, truncated = []) {
  return SEARCH_CATEGORIES.map((category) => ({
    ...category,
    results: results.filter((result) => result.type === category.type),
    more: truncated.includes(category.type),
  })).filter((group) => group.results.length > 0)
}

const escapeRegExp = (text) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/**
 * Splits text into [{ text, match }] pieces, marking where the search text appears
 * (case-insensitive). Rendered as text, never as HTML. If the whole search text doesn't
 * appear, its words do ("invoice table" marks "invoice" and "table").
 */
export function highlightParts(text, query) {
  const source = String(text ?? '')
  const needle = String(query ?? '').trim()
  if (!source || !needle) return source ? [{ text: source, match: false }] : []

  const words = needle.split(/\s+/).filter((word) => word.length >= SEARCH_MIN_LENGTH)
  const terms = source.toLowerCase().includes(needle.toLowerCase()) ? [needle] : words
  if (!terms.length) return [{ text: source, match: false }]

  const pattern = new RegExp(`(${terms.map(escapeRegExp).join('|')})`, 'gi')
  return source
    .split(pattern)
    .filter((piece) => piece !== '')
    .map((piece) => ({ text: piece, match: terms.some((term) => term.toLowerCase() === piece.toLowerCase()) }))
}

/** The status or role shown next to a result, or ''. */
export function resultBadge(result) {
  if ((result.type === 'task' || result.type === 'bug') && result.status) return getStatusMeta(result.status).label
  if (result.type === 'release' && result.status) return getReleaseStatusMeta(result.status).label
  if (result.type === 'person' && result.status) return getRoleMeta(result.status).label
  return ''
}

/**
 * The page a result opens (a router location), or null when there's none to open.
 * People: admins open them on Team & roles; others see the board of a project the
 * person is on (the selected project first), filtered to their tasks.
 *
 * @param {Object} result
 * @param {{ isAdmin: boolean, projects: Array, currentProjectId?: string }} context
 */
export function resultRoute(result, { isAdmin = false, projects = [], currentProjectId = null } = {}) {
  switch (result.type) {
    case 'task':
      return { name: 'project-board', params: { projectKey: result.projectKey }, query: { task: result.key } }
    case 'bug':
      return { name: 'bug', params: { bugKey: result.key } }
    case 'project':
      return { name: 'project-board', params: { projectKey: result.key } }
    case 'testCase':
      return { name: 'qa', params: { projectKey: result.projectKey }, query: { case: result.key } }
    case 'release':
      return { name: 'releases', params: { projectKey: result.projectKey }, query: { release: result.key } }
    case 'person': {
      if (isAdmin) return { name: 'team', query: { q: result.title } }
      const theirs = projects.filter((project) => project.memberIds.includes(result.id))
      const project = theirs.find((item) => item.id === currentProjectId) ?? theirs[0]
      return project
        ? { name: 'project-board', params: { projectKey: project.key }, query: { assignee: result.id } }
        : null
    }
    default:
      return null
  }
}
