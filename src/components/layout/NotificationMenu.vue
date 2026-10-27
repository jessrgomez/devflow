<script setup>
/*
 * Bell button + dropdown with the latest notifications.
 * "Read" state is kept locally in this component for Phase 1 (there is no
 * backend to save it), so it resets on page reload.
 */
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useDismissable } from '@/composables/useDismissable.js'
import { fetchNotifications } from '@/services/notificationService.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatRelativeTime } from '@/utils/dates.js'

const TYPE_ICONS = {
  mention: 'at-sign',
  review_requested: 'git-branch',
  assigned: 'user',
  test_failed: 'x-circle',
  deploy: 'rocket',
}

const workspace = useWorkspaceStore()
const { data, status, reload } = useAsyncData('current-user', () => fetchNotifications())

const isOpen = ref(false)
const rootRef = ref(null)
const triggerRef = ref(null)
useDismissable(rootRef, isOpen, { returnFocusTo: triggerRef })

const locallyReadIds = ref(new Set())

const notifications = computed(() => data.value ?? [])
const isUnread = (notification) =>
  !notification.read && !locallyReadIds.value.has(notification.id)
const unreadCount = computed(() => notifications.value.filter(isUnread).length)
const badgeText = computed(() => (unreadCount.value > 9 ? '9+' : String(unreadCount.value)))
const triggerLabel = computed(() =>
  unreadCount.value ? `Notifications, ${unreadCount.value} unread` : 'Notifications',
)

function projectKey(projectId) {
  return workspace.projects.find((project) => project.id === projectId)?.key ?? ''
}

function markAsRead(notification) {
  locallyReadIds.value.add(notification.id)
}

function markAllAsRead() {
  notifications.value.forEach(markAsRead)
}
</script>

<template>
  <div ref="rootRef" class="notifications">
    <button
      ref="triggerRef"
      type="button"
      class="icon-btn"
      :aria-label="triggerLabel"
      aria-haspopup="true"
      aria-controls="notification-panel"
      :aria-expanded="isOpen"
      @click="isOpen = !isOpen"
    >
      <AppIcon name="bell" :size="20" />
      <span v-if="unreadCount" class="notifications__badge" aria-hidden="true">{{ badgeText }}</span>
    </button>

    <div
      v-if="isOpen"
      id="notification-panel"
      class="menu-panel notifications__panel"
      role="region"
      aria-label="Notifications"
    >
      <header class="notifications__header">
        <h2 class="notifications__title">Notifications</h2>
        <button
          type="button"
          class="btn btn--ghost btn--sm"
          :disabled="unreadCount === 0"
          @click="markAllAsRead"
        >
          Mark all as read
        </button>
      </header>

      <div v-if="status === 'loading'" class="notifications__loading" aria-label="Loading notifications">
        <span v-for="n in 3" :key="n" class="skeleton notifications__skeleton" />
      </div>

      <StateMessage
        v-else-if="status === 'error'"
        compact
        variant="error"
        title="Couldn't load notifications"
        retryable
        @retry="reload"
      />

      <StateMessage
        v-else-if="notifications.length === 0"
        compact
        icon="bell"
        title="You're all caught up"
        description="Mentions, review requests and test results will appear here."
      />

      <ul v-else role="list" class="notifications__list">
        <li v-for="notification in notifications" :key="notification.id">
          <button
            type="button"
            class="notification"
            :class="{ 'is-unread': isUnread(notification) }"
            @click="markAsRead(notification)"
          >
            <span class="notification__icon" :class="`notification__icon--${notification.type}`">
              <AppIcon :name="TYPE_ICONS[notification.type] ?? 'bell'" :size="16" />
            </span>
            <span class="notification__body">
              <span class="notification__text">
                <strong>{{ notification.actor?.name ?? 'Someone' }}</strong>
                {{ notification.message }}
                <span class="notification__target">{{ notification.target }}</span>
              </span>
              <span v-if="notification.excerpt" class="notification__excerpt">
                “{{ notification.excerpt }}”
              </span>
              <span class="notification__meta">
                <span class="task-key">{{ projectKey(notification.projectId) }}</span>
                · {{ formatRelativeTime(notification.createdAt) }}
              </span>
            </span>
            <span v-if="isUnread(notification)" class="notification__dot">
              <span class="visually-hidden">Unread</span>
            </span>
          </button>
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.notifications {
  position: relative;
}

.notifications__badge {
  position: absolute;
  top: 4px;
  right: 3px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 17px;
  height: 17px;
  padding: 0 4px;
  border: 2px solid #fff;
  border-radius: var(--radius-full);
  background: var(--tone-red-fg);
  color: #fff;
  font-size: 10px;
  font-weight: var(--weight-bold);
  line-height: 1;
}

.notifications__panel {
  right: 0;
  width: 380px;
  padding: 0;
  overflow: hidden;
}

.notifications__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--space-3) var(--space-3) var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.notifications__title {
  font-size: var(--text-md);
}

.notifications__loading {
  display: grid;
  gap: var(--space-3);
  padding: var(--space-4);
}

.notifications__skeleton {
  height: 48px;
}

.notifications__list {
  max-height: min(420px, 60vh);
  margin: 0;
  overflow-y: auto;
}

.notification {
  display: flex;
  gap: var(--space-3);
  width: 100%;
  padding: var(--space-3) var(--space-4);
  border: 0;
  border-bottom: 1px solid var(--color-gray-100);
  background: transparent;
  text-align: left;
}

.notification:hover {
  background: var(--color-bg-hover);
}

.notification.is-unread {
  background: #f5faff;
}

.notification.is-unread:hover {
  background: var(--color-primary-50);
}

.notification__icon {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: var(--tone-neutral-bg);
  color: var(--tone-neutral-fg);
}

.notification__icon--mention {
  background: var(--tone-violet-bg);
  color: var(--tone-violet-fg);
}

.notification__icon--review_requested {
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
}

.notification__icon--assigned {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.notification__icon--test_failed {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}

.notification__icon--deploy {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}

.notification__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.notification__text {
  color: var(--color-gray-700);
  font-size: var(--text-sm);
  line-height: 1.45;
}

.notification__text strong {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.notification__target {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.notification__excerpt {
  overflow: hidden;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.notification__meta {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.notification__dot {
  flex-shrink: 0;
  width: 8px;
  height: 8px;
  margin-top: 6px;
  border-radius: 50%;
  background: var(--color-primary-500);
}

@media (max-width: 479px) {
  .notifications__panel {
    position: fixed;
    top: calc(var(--topbar-height) + var(--space-2));
    left: var(--space-3);
    right: var(--space-3);
    width: auto;
  }
}
</style>
