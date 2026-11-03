/*
 * What the dashboard puts first for someone, from their workspace role and their role in the
 * selected project (Phase 4: module access). It only changes what is shown first: the data is
 * the same project data everyone who can see the project may read (the API checks that).
 *
 *   admin      system overview + project performance and team workload
 *   lead       managers, Project Manager, Team Lead, Tech Lead: project performance and workload
 *   developer  Frontend / Backend Developers and members without a project role: their work
 *   qa         QA Engineers: the testing queue and fixes waiting for verification
 *   design     UI/UX Designers: their design work and what's in review
 *   viewer     read-only overview of the project
 */

export const DASHBOARD_FOCUS = {
  ADMIN: 'admin',
  LEAD: 'lead',
  DEVELOPER: 'developer',
  QA: 'qa',
  DESIGN: 'design',
  VIEWER: 'viewer',
}

const LEAD_PROJECT_ROLES = ['project_manager', 'team_lead', 'tech_lead']

/**
 * @param {string} workspaceRole  admin | manager | member | viewer
 * @param {string|null} projectRole  a PROJECT_ROLES key in the selected project, or null
 */
export function dashboardFocus(workspaceRole, projectRole) {
  if (workspaceRole === 'viewer') return DASHBOARD_FOCUS.VIEWER
  if (workspaceRole === 'admin') return DASHBOARD_FOCUS.ADMIN
  if (workspaceRole === 'manager' || LEAD_PROJECT_ROLES.includes(projectRole)) return DASHBOARD_FOCUS.LEAD
  if (projectRole === 'qa_engineer') return DASHBOARD_FOCUS.QA
  if (projectRole === 'ui_ux_designer') return DASHBOARD_FOCUS.DESIGN
  return DASHBOARD_FOCUS.DEVELOPER
}

/** Does this focus show the team workload panel? */
export function showsTeamWorkload(focus) {
  return focus === DASHBOARD_FOCUS.ADMIN || focus === DASHBOARD_FOCUS.LEAD
}
