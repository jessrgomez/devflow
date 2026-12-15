import { createRouter, createWebHistory } from 'vue-router'
import { MODULES, getModule } from '@/constants/modules.js'
import AppLayout from '@/layouts/AppLayout.vue'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { projectKeyOf } from '@/utils/routeProject.js'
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
        // offline: the Android app keeps My Tasks on the phone (Step 5).
        meta: { title: 'My Tasks', module: 'my-tasks', offline: true },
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
        // offline: the Android app keeps bugs on the phone (Step 6).
        path: 'issues',
        name: 'issues',
        component: () => import('@/views/IssuesView.vue'),
        meta: { title: 'Issues & Bugs', module: 'issues', offline: true },
      },
      {
        // One bug by key: /issues/WEB-145 (or /issues/DRAFT-1A2B3C4D, reported offline). The view sets the title.
        path: 'issues/:bugKey',
        name: 'bug',
        component: () => import('@/views/BugDetailView.vue'),
        meta: { module: 'issues', offline: true },
      },
      {
        // /qa opens the selected project (the view adds its key); the view sets the full title.
        // offline: the Android app keeps each project's QA data on the phone (Step 7).
        path: 'qa/:projectKey?',
        name: 'qa',
        component: () => import('@/views/QaCenterView.vue'),
        meta: { title: 'QA Center', module: 'qa', offline: true },
      },
      {
        // /delivery opens the selected project (the view adds its key); ?show=ready|mine filters it.
        path: 'delivery/:projectKey?',
        name: 'delivery',
        component: () => import('@/views/DeliveryView.vue'),
        meta: { title: 'Delivery', module: 'delivery' },
      },
      {
        // /releases opens the selected project (the view adds its key); ?release=2.14.0 opens a release.
        // No meta.title: the view sets the title, which would otherwise be overwritten on every ?release change.
        path: 'releases/:projectKey?',
        name: 'releases',
        component: () => import('@/views/ReleasesView.vue'),
        meta: { module: 'releases' },
      },
      {
        // /meetings opens the selected project (the view adds its key); ?meeting=<id> highlights one.
        // No meta.title: the view sets it. offline: the Android app shows the meetings kept on the
        // phone, read-only (Step 1A); calls and every change need the server.
        path: 'meetings/:projectKey?',
        name: 'meetings',
        component: () => import('@/views/MeetingsView.vue'),
        meta: { module: 'meetings', offline: true },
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
        // offline: shown in the Android app's offline mode too (needs no server).
        meta: { title: 'No access', offline: true },
      },
      ...plannedModuleRoutes,
      {
        path: ':pathMatch(.*)*',
        name: 'not-found',
        component: () => import('@/views/NotFoundView.vue'),
        meta: { title: 'Page not found', offline: true },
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
      if (!key && ['qa', 'delivery', 'releases', 'chat', 'meetings'].includes(String(to.name)) && !auth.canOpenModuleIn(module, workspace.currentProject)) {
        // "/qa" opens the selected project: pick one where the module is yours instead.
        const allowed = workspace.projects.find((candidate) => auth.canOpenModuleIn(module, candidate))
        if (allowed) return { name: to.name, params: { ...to.params, projectKey: allowed.key }, query: to.query }
      }
    }
  }
  return true
})

router.afterEach((to) => {
  if (to.meta.title) document.title = `${to.meta.title} · DevFlow`
})

export default router
