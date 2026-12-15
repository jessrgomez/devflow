/*
 * Single source of truth for the app's modules.
 * The sidebar renders from this list (in this order), and the router
 * creates a placeholder route for every module that isn't built yet.
 *
 * `phase` refers to the DevFlow roadmap; `null` means not scheduled yet.
 * `section` places the link in the main list or the bottom of the sidebar.
 * `access` says who the module is for (see canOpenModule in utils/permissions.js, used by the
 * sidebar, the router guard and the layout alike):
 *   'everyone'  every signed-in person
 *   'projects'  people who can see at least one project (admins and managers always)
 *   'team'      admins, and whoever may change some project's members
 * `view` (Issues & Bugs, QA Center, Team Chat, Delivery, Releases): the module's view key in the role
 * permission matrix; the module shows for whoever has it in at least one project, and its pages
 * only for those projects (canOpenModuleIn).
 * The API checks every action again: hiding a link is not a security control.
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
    access: 'everyone',
  },
  {
    name: 'my-tasks',
    access: 'projects',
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
    access: 'projects',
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
    view: 'bugs.view',
    access: 'projects',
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
    view: 'qa.view',
    access: 'projects',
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
    view: 'chat.view',
    access: 'projects',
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
    // Calls and scheduled meetings (the video is in Meet, Teams, Zoom or Jitsi). Offline, the Android
    // app shows the meetings kept on the phone, read-only (Step 1A); calls and changes need the server.
    name: 'meetings',
    view: 'meetings.view',
    access: 'projects',
    path: '/meetings',
    label: 'Meetings',
    icon: 'video',
    section: 'main',
    phase: 11,
    available: true,
    summary: 'A call link per project, one-click calls and scheduled meetings with reminders.',
    planned: ['Project call link', 'Start and join calls', 'Scheduled meetings', 'Reminders'],
  },
  {
    // "Saan na?": the same data as Releases (same view key), seen by environment.
    name: 'delivery',
    view: 'releases.view',
    access: 'projects',
    path: '/delivery',
    label: 'Delivery',
    icon: 'map-pin',
    section: 'main',
    phase: 10,
    available: true,
    summary: 'What is on each environment, what QA can test now, and what is waiting for a deployment.',
    planned: ['Board by environment', 'Ready to test', 'Waiting for a deployment'],
  },
  {
    name: 'releases',
    view: 'releases.view',
    access: 'projects',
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
    available: true,
    access: 'everyone',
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
