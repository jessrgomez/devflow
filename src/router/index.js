import { createRouter, createWebHistory } from 'vue-router'
import { MODULES } from '@/constants/modules.js'
import AppLayout from '@/layouts/AppLayout.vue'
import DashboardView from '@/views/DashboardView.vue'

// Modules that aren't built yet get an honest "planned" page instead of a dead link.
const plannedModuleRoutes = MODULES.filter((module) => !module.available).map((module) => ({
  path: module.path.slice(1), // child routes use relative paths
  name: module.name,
  component: () => import('@/views/ModulePlaceholderView.vue'),
  meta: { title: module.label, moduleName: module.name },
}))

const routes = [
  {
    path: '/',
    component: AppLayout,
    children: [
      { path: '', name: 'dashboard', component: DashboardView, meta: { title: 'Dashboard' } },
      {
        path: 'my-tasks',
        name: 'my-tasks',
        component: () => import('@/views/MyTasksView.vue'),
        meta: { title: 'My Tasks' },
      },
      {
        path: 'projects',
        name: 'projects',
        component: () => import('@/views/ProjectsView.vue'),
        meta: { title: 'Projects' },
      },
      {
        // The view sets the title itself, because it includes the project name.
        path: 'projects/:projectKey',
        name: 'project-board',
        component: () => import('@/views/ProjectBoardView.vue'),
      },
      {
        // /qa opens the selected project (the view adds its key); the view sets the full title.
        path: 'qa/:projectKey?',
        name: 'qa',
        component: () => import('@/views/QaCenterView.vue'),
        meta: { title: 'QA Center' },
      },
      // Team Chat: both routes use the same view, which sets the title itself.
      // "tickets" can't be a channel name, so /chat/WEB/tickets/... is never a channel.
      {
        path: 'chat/:projectKey?/:channelName?',
        name: 'chat',
        component: () => import('@/views/TeamChatView.vue'),
      },
      {
        path: 'chat/:projectKey/tickets/:taskKey',
        name: 'chat-ticket',
        component: () => import('@/views/TeamChatView.vue'),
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

router.afterEach((to) => {
  if (to.meta.title) document.title = `${to.meta.title} · DevFlow`
})

export default router
