<script setup>
/*
 * Primary navigation, rendered from the MODULES config.
 *   mobile   off-canvas drawer, opened from the top bar
 *   tablet   icon rail (labels become tooltips)
 *   desktop  full sidebar
 */
import { computed, nextTick, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import SidebarNavItem from './SidebarNavItem.vue'
import { getModulesBySection } from '@/constants/modules.js'
import { MEDIA_QUERIES, useMediaQuery } from '@/composables/useMediaQuery.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

const props = defineProps({
  /** Drawer state; only has an effect on mobile widths. */
  open: { type: Boolean, default: false },
})

const emit = defineEmits(['close'])

const auth = useAuthStore()
const workspace = useWorkspaceStore()
// The workspace's own name (Settings > Workspace), when it isn't simply "DevFlow".
const workspaceName = computed(() => {
  const name = workspace.settings?.name
  return name && name !== 'DevFlow' ? name : ''
})
if (!workspace.settings) workspace.loadSettings()

// Links to modules the person can't open are left out; the router and the API check the same.
const allowed = (module) => auth.canOpenModule(module)
const mainLinks = computed(() => getModulesBySection('main').filter(allowed))
const footerLinks = computed(() => getModulesBySection('footer').filter(allowed))

const isRail = useMediaQuery(MEDIA_QUERIES.railOnly)
const closeButtonRef = ref(null)

// Move keyboard focus into the drawer when it opens.
watch(
  () => props.open,
  async (open) => {
    if (!open) return
    await nextTick()
    closeButtonRef.value?.focus()
  },
)
</script>

<template>
  <aside id="app-sidebar" class="sidebar" :class="{ 'is-open': open }" aria-label="Primary">
    <div class="sidebar__brand">
      <RouterLink to="/" class="brand" aria-label="DevFlow dashboard">
        <svg class="brand__mark" viewBox="0 0 32 32" aria-hidden="true">
          <rect width="32" height="32" rx="8" fill="#13243d" />
          <path
            d="M9 10h6.5a6 6 0 0 1 0 12H9z"
            fill="none"
            stroke="#0080D3"
            stroke-width="3"
            stroke-linejoin="round"
          />
          <circle cx="22.5" cy="10" r="2.5" fill="#00BCB3" />
        </svg>
        <span class="brand__text">
          <span class="brand__name">DevFlow</span>
          <span v-if="workspaceName" class="brand__workspace">{{ workspaceName }}</span>
        </span>
      </RouterLink>

      <button
        ref="closeButtonRef"
        type="button"
        class="icon-btn sidebar__close"
        aria-label="Close navigation"
        @click="emit('close')"
      >
        <AppIcon name="close" />
      </button>
    </div>

    <nav class="sidebar__nav" aria-label="Modules">
      <ul role="list" class="sidebar__list">
        <li v-for="item in mainLinks" :key="item.name">
          <SidebarNavItem :to="item.path" :label="item.label" :icon="item.icon" :compact="isRail" />
        </li>
      </ul>

      <ul role="list" class="sidebar__list sidebar__list--footer">
        <li v-for="item in footerLinks" :key="item.name">
          <SidebarNavItem :to="item.path" :label="item.label" :icon="item.icon" :compact="isRail" />
        </li>
      </ul>
    </nav>

  </aside>
</template>

<style scoped>
.sidebar {
  position: fixed;
  inset: 0 auto 0 0;
  z-index: var(--z-drawer);
  display: flex;
  flex-direction: column;
  width: min(280px, 85vw);
  background: var(--sidebar-bg);
  color: var(--sidebar-text);
  /* Mobile: hidden off-canvas. `visibility` keeps hidden links out of the tab order. */
  transform: translateX(-100%);
  visibility: hidden;
  transition:
    transform var(--duration-base) var(--ease-out),
    visibility 0s linear var(--duration-base);
}

.sidebar.is-open {
  transform: none;
  visibility: visible;
  box-shadow: var(--shadow-lg);
  transition: transform var(--duration-base) var(--ease-out);
}

.sidebar :focus-visible {
  outline-color: var(--color-brand-teal);
}

/* ---------- Brand ---------- */
.sidebar__brand {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: space-between;
  height: var(--topbar-height);
  padding: 0 var(--space-3) 0 var(--space-5);
  border-bottom: 1px solid var(--sidebar-divider);
}

.brand {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  border-radius: var(--radius-md);
  color: var(--sidebar-text-strong);
  text-decoration: none;
}

.brand:hover {
  text-decoration: none;
}

.brand__mark {
  width: 30px;
  height: 30px;
}

.brand__text {
  display: grid;
  min-width: 0;
  line-height: 1.2;
}

.brand__name {
  font-size: var(--text-lg);
  font-weight: var(--weight-bold);
  letter-spacing: -0.01em;
}

/* The workspace's own name (Settings > Workspace), under the product name. */
.brand__workspace {
  max-width: 150px;
  overflow: hidden;
  color: var(--sidebar-text);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.sidebar__close {
  color: var(--sidebar-text);
}

.sidebar__close:hover {
  background: var(--sidebar-hover-bg);
  color: var(--sidebar-text-strong);
}

/* ---------- Navigation ---------- */
.sidebar__nav {
  display: flex;
  flex: 1;
  flex-direction: column;
  overflow-y: auto;
  padding: var(--space-4) var(--space-3);
  overscroll-behavior: contain;
}

.sidebar__list {
  display: grid;
  gap: 2px;
  margin: 0;
}

/* Settings sits at the bottom of the sidebar. */
.sidebar__list--footer {
  margin-top: auto;
  padding-top: var(--space-4);
}

/* ---------- Tablet and up: always visible ---------- */
@media (min-width: 768px) {
  .sidebar {
    width: var(--sidebar-width);
    transform: none;
    visibility: visible;
    transition: none;
  }

  .sidebar__close {
    display: none;
  }
}

/* ---------- Tablet only: icon rail ---------- */
@media (min-width: 768px) and (max-width: 1023.98px) {
  .sidebar {
    width: var(--sidebar-rail-width);
  }

  .sidebar__brand {
    justify-content: center;
    padding: 0;
  }

  .brand__name,
  .brand__workspace {
    /* visually hidden, still read by screen readers */
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
  }
}
</style>
