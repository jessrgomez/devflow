import { createRouter, createWebHistory } from 'vue-router'
import { MODULES, getModule } from '@/constants/modules.js'
import AppLayout from '@/layouts/AppLayout.vue'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import DashboardView from '@/views/DashboardView.vue'

// Modules that aren't built yet get an honest "planned" page instead of a dead link.
const plannedModuleRoutes = MODULES.filter((module) => !module.available).map((module) => ({
  path: module.path.slice(1), // child routes use relative paths
  name: module.name,
  component: () => import('@/views/ModulePlaceholderView.vue'),
  meta: { title: module.label, moduleName: module.name, module: module.name },
}))

/*
 * Every page needs a signed-in session except those marked `public`.
 * `module` names the MODULES entry a page belongs to; the guard lets in only people who may open
 * that module (canOpenModule), as the sidebar shows. The API checks every request again.
 */
const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: 'Sign in', public: true },
  },
  {
    path: '/',
    component: AppLayout,
    children: [
      { path: '', name: 'dashboard', component: DashboardView, meta: { title: 'Dashboard', module: 'dashboard' } },
      {
        path: 'my-tasks',
        name: 'my-tasks',
        component: () => import('@/views/MyTasksView.vue'),
        meta: { title: 'My Tasks', module: 'my-tasks' },
      },
      {
        path: 'projects',
        name: 'projects',
        component: () => import('@/views/ProjectsView.vue'),
        meta: { title: 'Projects', module: 'projects' },
      },
      {
        // The view sets the title itself, because it includes the project name.
        path: 'projects/:projectKey',
        name: 'project-board',
        component: () => import('@/views/ProjectBoardView.vue'),
        meta: { module: 'projects' },
      },
      {
        // ?project=WEB (or all) and the filters are in the query; the view sets the title.
        path: 'issues',
        name: 'issues',
        component: () => import('@/views/IssuesView.vue'),
        meta: { title: 'Issues & Bugs', module: 'issues' },
      },
      {
        // One bug by key: /issues/WEB-145. The view sets the title.
        path: 'issues/:bugKey',
        name: 'bug',
        component: () => import('@/views/BugDetailView.vue'),
        meta: { module: 'issues' },
      },
      {
        // /qa opens the selected project (the view adds its key); the view sets the full title.
        path: 'qa/:projectKey?',
        name: 'qa',
        component: () => import('@/views/QaCenterView.vue'),
        meta: { title: 'QA Center', module: 'qa' },
      },
      {
        // /releases opens the selected project (the view adds its key); ?release=2.14.0 opens a release.
        // No meta.title: the view sets the title, which would otherwise be overwritten on every ?release change.
        path: 'releases/:projectKey?',
        name: 'releases',
        component: () => import('@/views/ReleasesView.vue'),
        meta: { module: 'releases' },
      },
      // Team Chat: both routes use the same view, which sets the title itself.
      // "tickets" can't be a channel name, so /chat/WEB/tickets/... is never a channel.
      {
        path: 'chat/:projectKey?/:channelName?',
        name: 'chat',
        component: () => import('@/views/TeamChatView.vue'),
        meta: { module: 'chat' },
      },
      {
        path: 'chat/:projectKey/tickets/:taskKey',
        name: 'chat-ticket',
        component: () => import('@/views/TeamChatView.vue'),
        meta: { module: 'chat' },
      },
      {
        path: 'team',
        name: 'team',
        component: () => import('@/views/TeamView.vue'),
        // Admins (accounts) and anyone who may change some project's members (project members).
        meta: { title: 'Team & roles', module: 'team' },
      },
      {
        // Your profile, notifications and password; project settings; the workspace (admins).
        path: 'settings',
        name: 'settings',
        component: () => import('@/views/SettingsView.vue'),
        meta: { title: 'Settings', module: 'settings' },
      },
      {
        path: 'forbidden',
        name: 'forbidden',
        component: () => import('@/views/ForbiddenView.vue'),
        meta: { title: 'No access' },
      },
      ...plannedModuleRoutes,
      {
        path: ':pathMatch(.*)*',
        name: 'not-found',
        component: () => import('@/views/NotFoundView.vue'),
        meta: { title: 'Page not found' },
      },
    ],
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition // Back/Forward restores the position
    if (to.path === from.path) return false // filter or ?task= change: stay where you are
    return { top: 0 }
  },
})

/**
 * Only follow "?redirect=" to a page of this app: a path starting with a single
 * slash. Anything else ("//evil.example", "https://...") goes to the dashboard,
 * so a crafted sign-in link can't send someone to another site.
 */
export function safeRedirect(target) {
  return typeof target === 'string' && /^\/(?![/\\])/.test(target) ? target : '/'
}

/** How old the last session check may be before a navigation checks again. */
const SESSION_RECHECK_MS = 30_000

router.beforeEach(async (to, from) => {
  const auth = useAuthStore()
  const wasSignedIn = auth.isSignedIn
  await auth.ensureSessionChecked({ maxAgeMs: SESSION_RECHECK_MS })

  if (to.meta.public) {
    // Already signed in: the sign-in page has nothing to do.
    return auth.isSignedIn && to.name === 'login' ? safeRedirect(to.query.redirect) : true
  }
  if (!auth.isSignedIn) {
    const query = to.fullPath === '/' ? {} : { redirect: to.fullPath }
    // Signed in a moment ago: the session ended on the server, so say so.
    if (wasSignedIn && from.name) query.reason = 'expired'
    return { name: 'login', query }
  }
  const module = getModule(to.meta.module)
  if (module && (module.access ?? 'everyone') !== 'everyone') {
    // Project permissions come with the workspace, which may still be loading on a direct visit.
    const workspace = useWorkspaceStore()
    await workspace.ensureLoaded()
    if (!auth.canOpenModule(module)) return { name: 'forbidden', query: { from: to.fullPath } }
    if (module.view) {
      // A module with a view key (QA Center, Team Chat...): only the projects where you have it.
      const key = projectKeyOf(to)
      const project = key ? workspace.findProjectByKey(key) : null
      if (project && !auth.canOpenModuleIn(module, project)) {
        return { name: 'forbidden', query: { from: to.fullPath } }
      }
      if (!key && ['qa', 'releases', 'chat'].includes(String(to.name)) && !auth.canOpenModuleIn(module, workspace.currentProject)) {
        // "/qa" opens the selected project: pick one where the module is yours instead.
        const allowed = workspace.projects.find((candidate) => auth.canOpenModuleIn(module, candidate))
        if (allowed) return { name: to.name, params: { ...to.params, projectKey: allowed.key }, query: to.query }
      }
    }
  }
  return true
})

/** The project a module page is about: /qa/WEB, /issues/WEB-147, /issues?project=WEB. */
function projectKeyOf(to) {
  if (to.params.projectKey) return String(to.params.projectKey).toUpperCase()
  if (to.params.bugKey) return String(to.params.bugKey).split('-')[0].toUpperCase()
  if (typeof to.query.project === 'string' && to.query.project !== 'all') return to.query.project.toUpperCase()
  return ''
}

router.afterEach((to) => {
  if (to.meta.title) document.title = `${to.meta.title} · DevFlow`
})

export default router
