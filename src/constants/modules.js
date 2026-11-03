/*
 * Single source of truth for the app's modules.
 * The sidebar renders from this list (in this order), and the router
 * creates a placeholder route for every module that isn't built yet.
 *
 * `phase` refers to the DevFlow roadmap; `null` means not scheduled yet.
 * `section` places the link in the main list or the bottom of the sidebar.
 */
export const MODULES = [
  {
    name: 'dashboard',
    path: '/',
    label: 'Dashboard',
    icon: 'dashboard',
    section: 'main',
    phase: 1,
    available: true,
  },
  {
    name: 'my-tasks',
    path: '/my-tasks',
    label: 'My Tasks',
    icon: 'check-square',
    section: 'main',
    phase: 2,
    available: true,
    summary: 'Everything assigned to you across projects, with a Kanban board and filters.',
    planned: [
      'Create and edit tasks',
      'Kanban board with drag and drop',
      'Priorities, assignees and due dates',
      'Filters and task details',
    ],
  },
  {
    name: 'projects',
    path: '/projects',
    label: 'Projects',
    icon: 'folder',
    section: 'main',
    phase: 2,
    available: true,
    summary: 'Create projects, invite team members and keep project details in one place.',
    planned: ['Project list and details', 'Team members per project', 'Project-level settings'],
  },
  {
    name: 'issues',
    path: '/issues',
    label: 'Issues & Bugs',
    icon: 'bug',
    section: 'main',
    phase: 3,
    available: true,
    summary: 'Track bugs with severity, reproduction steps and a clear status history.',
    planned: [
      'Severity and reproduction steps',
      'Attachments and comments',
      'Status transitions',
    ],
  },
  {
    name: 'qa',
    path: '/qa',
    label: 'QA Center',
    icon: 'qa',
    section: 'main',
    phase: 4,
    available: true,
    summary: 'Test cases, execution results and the handoff from failed tests to developers.',
    planned: ['Test cases and suites', 'Execution results', 'Failed-test handoff', 'Retesting'],
  },
  {
    name: 'chat',
    path: '/chat',
    label: 'Team Chat',
    icon: 'chat',
    section: 'main',
    phase: 5,
    available: true,
    summary: 'Project channels and ticket-linked conversations, so context stays with the work.',
    planned: [
      'Project channels',
      'Conversations linked to tasks and bugs',
      'Mentions and notifications',
    ],
  },
  {
    name: 'releases',
    path: '/releases',
    label: 'Releases',
    icon: 'rocket',
    section: 'main',
    phase: 9,
    available: true,
    summary: 'Release readiness, deployment tracking and Git provider integrations.',
    planned: ['Release checklists', 'Deployment history', 'Git provider integration'],
  },
  {
    // Shown to admins (accounts and workspace roles) and to whoever may change some project's
    // members (project members only); see `access` and canOpenTeamPage(). The route checks the same.
    name: 'team',
    path: '/team',
    label: 'Team & roles',
    icon: 'shield',
    section: 'footer',
    phase: 7,
    available: true,
    access: 'team',
  },
  {
    name: 'settings',
    path: '/settings',
    label: 'Settings',
    icon: 'settings',
    section: 'footer',
    phase: null,
    summary: 'Personal preferences and workspace settings.',
    planned: ['Profile', 'Notification preferences', 'Workspace settings'],
  },
]

export function getModule(name) {
  return MODULES.find((module) => module.name === name)
}

export function getModulesBySection(section) {
  return MODULES.filter((module) => module.section === section)
}

export function formatPhase(phase) {
  return phase ? `Phase ${phase}` : 'Not yet scheduled'
}
