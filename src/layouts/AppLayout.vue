<script setup>
/*
 * Application shell: sidebar + top bar + routed page.
 * Owns the mobile navigation drawer, loads the shared workspace data and keeps
 * the live-updates connection open while a signed-in page is shown.
 */
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppSidebar from '@/components/layout/AppSidebar.vue'
import AppTopbar from '@/components/layout/AppTopbar.vue'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ConfirmDialog from '@/components/base/ConfirmDialog.vue'
import ToastRegion from '@/components/base/ToastRegion.vue'
import MeetingAlerts from '@/components/meetings/MeetingAlerts.vue'
import { getModule } from '@/constants/modules.js'
import { IS_DEMO } from '@/demo/demoMode.js'
import { MEDIA_QUERIES, useMediaQuery } from '@/composables/useMediaQuery.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useLiveStore } from '@/stores/liveStore.js'
import { useNotificationStore } from '@/stores/notificationStore.js'
import { useSyncStore } from '@/stores/syncStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { draftKey } from '@/offline/taskChanges.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { projectKeyOf } from '@/utils/routeProject.js'

// DevFlow Demo build only: the line saying changes stay in the demo. Not in any other build.
const DemoBanner = IS_DEMO ? defineAsyncComponent(() => import('@/components/demo/DemoBanner.vue')) : null

const workspace = useWorkspaceStore()
const auth = useAuthStore()
const live = useLiveStore()
const notifications = useNotificationStore()
const toast = useToastStore()
const route = useRoute()
const router = useRouter()
const isTabletUp = useMediaQuery(MEDIA_QUERIES.tabletUp)

const isNavOpen = ref(false)
const mainRef = ref(null)
let focusBeforeOpen = null

function openNav() {
  focusBeforeOpen = document.activeElement
  isNavOpen.value = true
}

function closeNav({ restoreFocus = true } = {}) {
  if (!isNavOpen.value) return
  isNavOpen.value = false
  if (restoreFocus) focusBeforeOpen?.focus()
}

function handleKeydown(event) {
  if (event.key === 'Escape' && isNavOpen.value) closeNav()
}

// Navigating from the drawer closes it and moves focus to the new page.
watch(
  () => route.fullPath,
  () => {
    if (!isNavOpen.value) return
    closeNav({ restoreFocus: false })
    mainRef.value?.focus()
  },
)

// The drawer only exists on mobile; close it if the screen grows (e.g. rotation).
watch(isTabletUp, (tabletUp) => {
  if (tabletUp) closeNav({ restoreFocus: false })
})

// Stop the page behind the open drawer from scrolling.
watch(isNavOpen, (open) => {
  document.documentElement.classList.toggle('is-scroll-locked', open)
})

// Access can change while a page is open: an admin changes your role, a lead takes you off a
// project or restricts you. When the page's module is no longer open to you, leave it (the same
// rule as the sidebar and the router guard). The API refuses the data either way.
const canStay = computed(() => {
  const module = getModule(route.meta.module)
  if (!auth.canOpenModule(module)) return false
  const key = projectKeyOf(route) // the project the page is about: /qa/WEB, /issues/WEB-147, ?project=WEB
  const project = key && module?.view ? workspace.findProjectByKey(key) : null
  return !project || auth.canOpenModuleIn(module, project)
})
watch(canStay, (allowed) => {
  if (allowed || workspace.status !== 'ready') return
  toast.info('Your access has changed. Some records or actions are no longer available.')
  // Still yours in another project: its own page opens one of those; else the dashboard.
  const module = getModule(route.meta.module)
  router.replace(auth.canOpenModule(module) && module?.path ? module.path : '/')
})

// Taken off the project this page shows: go to the module's own page (it opens a project you
// still have) instead of leaving a page whose data the API now refuses.
watch(
  () => workspace.projects.map((project) => project.key),
  (keys, previousKeys) => {
    const key = String(route.params.projectKey ?? '').toUpperCase()
    if (!key || keys.includes(key) || !previousKeys?.includes(key)) return
    const module = getModule(route.meta.module)
    toast.info(`You no longer have access to ${key}.`)
    router.replace(module?.path ?? '/')
  },
)

// Coming back to the tab: check the session and load access again, as either may have changed
// while the page was hidden (the live connection catches most changes, not all).
async function handleVisibility() {
  if (document.visibilityState !== 'visible') return
  await auth.ensureSessionChecked({ maxAgeMs: 30_000 })
  if (!auth.isSignedIn) {
    router.push({ name: 'login', query: { redirect: route.fullPath, reason: 'expired' } })
    return
  }
  if (!auth.isOffline) workspace.refreshAccess({ minIntervalMs: 30_000 })
}

// ---------- Offline (Android app) ----------
// Offline, the app runs on what the server last confirmed (authStore). Pages whose data the phone
// keeps (route meta `offline: true`, from Step 5 on) open; the others say they need a connection
// instead of asking a server that can't answer. Live updates wait until the server is back.
const needsConnection = computed(() => auth.isOffline && !route.meta.offline)
const offlineSince = computed(() => {
  if (!auth.offlineVerifiedAt) return ''
  return new Date(auth.offlineVerifiedAt).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
})
async function reconnect() {
  await auth.revalidate()
  if (auth.isOffline) toast.info('DevFlow still can’t reach the server, so you’re still offline.')
}
watch(
  () => auth.isOffline,
  (offline) => {
    if (offline) {
      live.stop()
    } else if (auth.isSignedIn) {
      live.start()
      if (notifications.status === 'error') notifications.load() // tried while offline
    }
  },
)

// Changes saved on the phone are sent when the server is back (Step 8: syncStore). A draft whose
// page is open (/issues/DRAFT-1A2B3C4D, ?task=DRAFT-…) moves to the key the server gave it.
const sync = useSyncStore()
watch(
  () => sync.mappings,
  (mappings) => {
    let path = route.fullPath
    for (const { localId, serverKey } of mappings) {
      if (serverKey) path = path.split(draftKey(localId)).join(serverKey)
    }
    if (path !== route.fullPath) router.replace(path)
  },
)

onMounted(() => {
  if (workspace.status === 'idle') workspace.loadWorkspace()
  if (!auth.isOffline) live.start()
  sync.start()
  document.addEventListener('keydown', handleKeydown)
  document.addEventListener('visibilitychange', handleVisibility)
})

onBeforeUnmount(() => {
  live.stop()
  document.removeEventListener('keydown', handleKeydown)
  document.removeEventListener('visibilitychange', handleVisibility)
  document.documentElement.classList.remove('is-scroll-locked')
})
</script>

<template>
  <div class="app-shell">
    <a class="skip-link" href="#main-content">Skip to main content</a>

    <AppSidebar :open="isNavOpen" @close="closeNav()" />

    <Transition name="fade">
      <div v-if="isNavOpen" class="app-shell__overlay" aria-hidden="true" @click="closeNav()" />
    </Transition>

    <div class="app-shell__body">
      <AppTopbar :nav-open="isNavOpen" @open-nav="openNav" />

      <main id="main-content" ref="mainRef" class="app-shell__main" tabindex="-1">
        <component :is="DemoBanner" v-if="DemoBanner" />
        <!-- One compact line (Step 9); the top bar's indicator says offline or server unavailable. -->
        <div v-if="auth.isOffline" class="offline-banner" role="status">
          <AppIcon name="wifi-off" :size="14" />
          <p class="offline-banner__text">
            You are using previously authorized offline access. Some information may be outdated.
            <span v-if="offlineSince" class="offline-banner__since">Last confirmed online {{ offlineSince }}.</span>
          </p>
          <button
            type="button"
            class="btn btn--ghost btn--sm offline-banner__action"
            :disabled="auth.revalidating"
            @click="reconnect"
          >
            {{ auth.revalidating ? 'Checking…' : 'Reconnect' }}
          </button>
        </div>
        <StateMessage
          v-if="needsConnection"
          icon="wifi-off"
          :title="`${route.meta.title ?? 'This page'} needs a connection`"
          description="This page isn't available offline yet. It opens again once DevFlow can reach the server."
        />
        <StateMessage
          v-else-if="workspace.status === 'error'"
          variant="error"
          title="We couldn't load your workspace"
          :description="workspace.error?.message"
          retryable
          @retry="workspace.loadWorkspace()"
        />
        <RouterView v-else />
      </main>
    </div>

    <ToastRegion />
    <MeetingAlerts />
    <ConfirmDialog />
  </div>
</template>

<style scoped>
.app-shell {
  min-height: 100vh;
  min-height: 100dvh;
}

.app-shell__body {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 100vh;
  min-height: 100dvh;
}

.app-shell__main {
  flex: 1;
  width: 100%;
  max-width: var(--page-max-width);
  margin: 0 auto;
  padding: var(--space-6) var(--page-gutter) var(--space-12);
}

.app-shell__main:focus {
  outline: none;
}

.offline-banner {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
  padding: 0 0 var(--space-2);
  border-bottom: 1px solid var(--color-border);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.offline-banner__text {
  flex: 1 1 auto;
  min-width: 0;
  margin: 0;
  overflow-wrap: anywhere;
}

.offline-banner__since {
  white-space: nowrap;
}

.offline-banner__action {
  flex-shrink: 0;
}

.app-shell__overlay {
  position: fixed;
  inset: 0;
  z-index: var(--z-overlay);
  background: rgba(10, 23, 41, 0.5);
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--duration-base) ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

/* Breakpoints: keep in sync with MEDIA_QUERIES in useMediaQuery.js */
@media (min-width: 768px) {
  .app-shell__body {
    margin-left: var(--sidebar-rail-width);
  }
}

@media (min-width: 1024px) {
  .app-shell__body {
    margin-left: var(--sidebar-width);
  }
}
</style>
