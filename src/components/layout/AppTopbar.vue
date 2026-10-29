<script setup>
import AppIcon from '@/components/base/AppIcon.vue'
import LiveStatus from './LiveStatus.vue'
import NotificationMenu from './NotificationMenu.vue'
import ProjectSelector from './ProjectSelector.vue'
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

    <!-- Search is a visual placeholder until tasks and issues have real data (Phase 2). -->
    <div class="topbar__search" role="search">
      <AppIcon name="search" :size="16" />
      <input
        type="search"
        class="topbar__search-input"
        placeholder="Search tasks, issues and people"
        aria-label="Search (not available yet)"
        aria-describedby="search-status"
        disabled
      />
      <span id="search-status" class="topbar__search-tag">Coming soon</span>
    </div>

    <div class="topbar__actions">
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
.topbar__search {
  display: none;
  flex: 1;
  align-items: center;
  gap: var(--space-2);
  max-width: 420px;
  height: 38px;
  margin-left: var(--space-2);
  padding: 0 var(--space-2) 0 var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  color: var(--color-text-muted);
  cursor: not-allowed; /* disabled until search exists (Phase 2) */
}

.topbar__search-input {
  flex: 1;
  min-width: 0;
  height: 100%;
  border: 0;
  background: transparent;
  cursor: not-allowed;
  font-size: var(--text-base);
  outline: none;
}

.topbar__search-input::placeholder {
  color: var(--color-text-muted);
}

.topbar__search-tag {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: var(--radius-full);
  background: var(--color-gray-100);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

/* ---------- Right-hand actions ---------- */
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

@media (min-width: 900px) {
  .topbar__search {
    display: flex;
  }
}
</style>
