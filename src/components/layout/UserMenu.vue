<script setup>
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import { useDismissable } from '@/composables/useDismissable.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

const workspace = useWorkspaceStore()
const user = computed(() => workspace.currentUser)

const isOpen = ref(false)
const rootRef = ref(null)
const triggerRef = ref(null)
useDismissable(rootRef, isOpen, { returnFocusTo: triggerRef })

function close() {
  isOpen.value = false
}
</script>

<template>
  <div ref="rootRef" class="user-menu">
    <span v-if="!user" class="skeleton user-menu__skeleton" aria-label="Loading account" />

    <button
      v-else
      ref="triggerRef"
      type="button"
      class="user-menu__trigger"
      aria-haspopup="true"
      aria-controls="user-menu-panel"
      :aria-expanded="isOpen"
      @click="isOpen = !isOpen"
    >
      <span class="visually-hidden">Account menu:</span>
      <BaseAvatar :user="user" :size="32" />
      <span class="user-menu__text" aria-hidden="true">
        <span class="user-menu__name">{{ user.name }}</span>
        <span class="user-menu__role">{{ user.title }}</span>
      </span>
      <AppIcon name="chevron-down" :size="16" class="user-menu__chevron" />
    </button>

    <div v-if="isOpen" id="user-menu-panel" class="menu-panel user-menu__panel">
      <div class="user-menu__header">
        <BaseAvatar :user="user" :size="40" />
        <div class="user-menu__identity">
          <p class="user-menu__name">{{ user.name }}</p>
          <p class="user-menu__email">{{ user.email }}</p>
        </div>
      </div>

      <hr class="menu-divider" />

      <RouterLink to="/settings" class="menu-item" @click="close">
        <AppIcon name="settings" :size="16" />
        Profile &amp; settings
      </RouterLink>

      <hr class="menu-divider" />

      <!-- Authentication arrives in Phase 7; until then there is no session to end. -->
      <button type="button" class="menu-item" disabled aria-describedby="sign-out-note">
        <AppIcon name="logout" :size="16" />
        Sign out
        <span id="sign-out-note" class="user-menu__note">Phase 7</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.user-menu {
  position: relative;
}

.user-menu__skeleton {
  width: 32px;
  height: 32px;
  border-radius: 50%;
}

.user-menu__trigger {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 3px;
  border: 1px solid transparent;
  border-radius: var(--radius-full);
  background: transparent;
  text-align: left;
}

.user-menu__trigger:hover,
.user-menu__trigger[aria-expanded='true'] {
  border-color: var(--color-border);
  background: var(--color-bg-subtle);
}

.user-menu__text {
  display: none;
  flex-direction: column;
  line-height: 1.2;
}

.user-menu__name {
  color: var(--color-text);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.user-menu__role {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.user-menu__chevron {
  display: none;
  margin-right: var(--space-1);
  color: var(--color-text-muted);
}

.user-menu__panel {
  right: 0;
  width: 272px;
}

.user-menu__header {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
}

.user-menu__identity {
  min-width: 0;
}

.user-menu__email {
  overflow: hidden;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-menu__note {
  margin-left: auto;
  padding: 1px 6px;
  border-radius: var(--radius-full);
  background: var(--color-gray-100);
  color: var(--color-text-secondary);
  font-size: 11px;
  font-weight: var(--weight-medium);
}

@media (min-width: 1100px) {
  .user-menu__trigger {
    padding-right: var(--space-2);
    border-radius: var(--radius-md);
  }

  .user-menu__text {
    display: flex;
  }

  .user-menu__chevron {
    display: block;
  }
}
</style>
