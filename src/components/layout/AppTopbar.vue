<script setup>
import AppIcon from '@/components/base/AppIcon.vue'
import GlobalSearch from './GlobalSearch.vue'
import LiveStatus from './LiveStatus.vue'
import NotificationMenu from './NotificationMenu.vue'
import ProjectSelector from './ProjectSelector.vue'
import ConnectionStatus from './ConnectionStatus.vue'
import EnvironmentBadge from './EnvironmentBadge.vue'
import SyncStatus from './SyncStatus.vue'
import UserMenu from './UserMenu.vue'

defineProps({
  navOpen: { type: Boolean, default: false },
})

const emit = defineEmits(['open-nav'])
</script>

<template>
  <header class="topbar">
    <button
      type="button"
      class="icon-btn topbar__menu-btn"
      aria-label="Open navigation"
      aria-controls="app-sidebar"
      :aria-expanded="navOpen"
      @click="emit('open-nav')"
    >
      <AppIcon name="menu" :size="20" />
    </button>

    <ProjectSelector />

    <GlobalSearch />

    <div class="topbar__actions">
      <EnvironmentBadge />
      <ConnectionStatus />
      <SyncStatus />
      <LiveStatus />
      <NotificationMenu />
      <span class="topbar__divider" aria-hidden="true" />
      <UserMenu />
    </div>
  </header>
</template>

<style scoped>
.topbar {
  position: sticky;
  top: 0;
  z-index: var(--z-topbar);
  display: flex;
  align-items: center;
  gap: var(--space-3);
  height: var(--topbar-height);
  padding: 0 var(--page-gutter);
  border-bottom: 1px solid var(--color-border);
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: saturate(180%) blur(8px);
  -webkit-backdrop-filter: saturate(180%) blur(8px);
}

.topbar__menu-btn {
  margin-left: calc(var(--space-2) * -1);
}

/* ---------- Search placeholder ---------- */
.topbar__actions {
  display: flex;
  align-items: center;
  gap: var(--space-1);
  margin-left: auto;
}

.topbar__divider {
  display: none;
  width: 1px;
  height: 24px;
  margin: 0 var(--space-2);
  background: var(--color-border);
}

@media (min-width: 640px) {
  .topbar__divider {
    display: block;
  }
}

/* Breakpoints: keep in sync with MEDIA_QUERIES in useMediaQuery.js */
@media (min-width: 768px) {
  .topbar__menu-btn {
    display: none;
  }
}

</style>
