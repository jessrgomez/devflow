/**
 * The key of the project a route is about, upper case, or '': /qa/WEB, /issues/WEB-147,
 * /issues?project=WEB ("all" is no one project). Trimmed as the pages read it, so the router guard
 * and AppLayout check the same project the page then opens.
 */
export function projectKeyOf(route) {
  if (route.params.projectKey) return String(route.params.projectKey).trim().toUpperCase()
  if (route.params.bugKey) return String(route.params.bugKey).split('-')[0].trim().toUpperCase()
  const project = typeof route.query.project === 'string' ? route.query.project.trim() : ''
  return project && project.toLowerCase() !== 'all' ? project.toUpperCase() : ''
}
