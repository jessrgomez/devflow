<script setup>
/*
 * Application shell: sidebar + top bar + routed page.
 * Owns the mobile navigation drawer, loads the shared workspace data and keeps
 * the live-updates connection open while a signed-in page is shown.
 */
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppSidebar from '@/components/layout/AppSidebar.vue'
import AppTopbar from '@/components/layout/AppTopbar.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ConfirmDialog from '@/components/base/ConfirmDialog.vue'
import ToastRegion from '@/components/base/ToastRegion.vue'
import { MEDIA_QUERIES, useMediaQuery } from '@/composables/useMediaQuery.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useLiveStore } from '@/stores/liveStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

const workspace = useWorkspaceStore()
const auth = useAuthStore()
const live = useLiveStore()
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

// An admin can change your role while you're on a page only the old role could open.
watch(
  () => auth.permissions,
  () => {
    const permission = route.meta.permission
    if (!permission || auth.can(permission)) return
    toast.info(`Your role changed, so ${route.meta.title ?? 'this page'} is no longer available to you.`)
    router.replace('/')
  },
)

onMounted(() => {
  if (workspace.status === 'idle') workspace.loadWorkspace()
  live.start()
  document.addEventListener('keydown', handleKeydown)
})

onBeforeUnmount(() => {
  live.stop()
  document.removeEventListener('keydown', handleKeydown)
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
        <StateMessage
          v-if="workspace.status === 'error'"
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
