<script setup>
/*
 * Bell button + dropdown with the latest notifications (shared store, so
 * Team Chat can mark them read too). Selecting a notification marks it read
 * and opens what it's about: the message, task or test case.
 */
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { useDismissable } from '@/composables/useDismissable.js'
import { useNotificationStore } from '@/stores/notificationStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatRelativeTime } from '@/utils/dates.js'
import { notificationLink } from '@/utils/notifications.js'

const TYPE_ICONS = {
  mention: 'at-sign',
  discussion: 'message',
  review_requested: 'git-branch',
  assigned: 'user',
  test_failed: 'x-circle',
  deploy: 'rocket',
  bug_status: 'bug',
  meeting_invite: 'calendar',
  meeting_reminder: 'video',
  meeting_work: 'link',
  meeting_action: 'check-circle',
  meeting_file: 'paperclip',
  meeting_minutes: 'file',
  meeting_followup: 'clock',
}

const workspace = useWorkspaceStore()
const store = useNotificationStore()

onMounted(() => {
  if (store.status === 'idle') store.load()
})

const isOpen = ref(false)
const rootRef = ref(null)
const triggerRef = ref(null)
useDismissable(rootRef, isOpen, { returnFocusTo: triggerRef })

const isLoading = computed(() => store.status === 'idle' || store.status === 'loading')
const items = computed(() =>
  store.notifications.map((notification) => {
    const projectKey = workspace.projectsById[notification.projectId]?.key ?? ''
    return { ...notification, projectKey, link: notificationLink(notification, projectKey) }
  }),
)
const unreadCount = computed(() => store.unreadCount)
const badgeText = computed(() => (unreadCount.value > 9 ? '9+' : String(unreadCount.value)))
const triggerLabel = computed(() =>
  unreadCount.value ? `Notifications, ${unreadCount.value} unread` : 'Notifications',
)

/** Links navigate on their own; this marks the item read and closes the menu. */
function openNotification(item) {
  store.markRead([item.id])
  if (item.link) isOpen.value = false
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
          @click="store.markAllRead()"
        >
          Mark all as read
        </button>
      </header>

      <div v-if="isLoading" class="notifications__loading" aria-label="Loading notifications">
        <span v-for="n in 3" :key="n" class="skeleton notifications__skeleton" />
      </div>

      <StateMessage
        v-else-if="store.status === 'error'"
        compact
        variant="error"
        title="Couldn't load notifications"
        retryable
        @retry="store.load()"
      />

      <StateMessage
        v-else-if="items.length === 0"
        compact
        icon="bell"
        title="You're all caught up"
        description="Mentions, replies to your tasks' discussions, assignments and test results will appear here."
      />

      <ul v-else role="list" class="notifications__list">
        <li v-for="item in items" :key="item.id">
          <!-- A link when the notification has somewhere to go, otherwise a button that marks it read. -->
          <component
            :is="item.link ? RouterLink : 'button'"
            v-bind="item.link ? { to: item.link } : { type: 'button' }"
            class="notification"
            :class="{ 'is-unread': !item.read }"
            @click="openNotification(item)"
          >
            <span class="notification__icon" :class="`notification__icon--${item.type}`">
              <AppIcon :name="TYPE_ICONS[item.type] ?? 'bell'" :size="16" />
            </span>
            <span class="notification__body">
              <!-- A reminder is DevFlow's own: "Daily standup starts in 10 minutes". -->
              <span v-if="item.type === 'meeting_reminder'" class="notification__text">
                <span class="notification__target">{{ item.target }}</span>
                {{ item.message }}
              </span>
              <!-- A follow-up reminder is DevFlow's own: "Action item due tomorrow: Fix the saved-card flow". -->
              <span v-else-if="item.type === 'meeting_followup'" class="notification__text">
                <strong>{{ item.message }}:</strong>
                {{ item.target }}
              </span>
              <!-- Your task linked to a meeting: "Alex Rivera linked WEB-147 to “Daily standup”". -->
              <span v-else-if="item.type === 'meeting_work'" class="notification__text">
                <strong>{{ item.actor?.name ?? 'Someone' }}</strong>
                linked
                <span class="notification__target">{{ item.target }}</span>
                to “{{ item.excerpt }}”
              </span>
              <span v-else class="notification__text">
                <strong>{{ item.actor?.name ?? 'Someone' }}</strong>
                {{ item.message }}
                <span class="notification__target">{{ item.target }}</span>
              </span>
              <span v-if="item.type === 'meeting_followup' && item.excerpt" class="notification__excerpt">{{ item.excerpt }}</span>
              <span v-else-if="item.excerpt && item.type !== 'meeting_work'" class="notification__excerpt">“{{ item.excerpt }}”</span>
              <span class="notification__meta">
                <span class="task-key">{{ item.projectKey }}</span>
                · {{ formatRelativeTime(item.createdAt) }}
              </span>
            </span>
            <span v-if="!item.read" class="notification__dot">
              <span class="visually-hidden">Unread</span>
            </span>
          </component>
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
  color: inherit;
  text-align: left;
  text-decoration: none;
}

.notification:hover {
  background: var(--color-bg-hover);
  text-decoration: none;
}

.notification:active {
  background: var(--color-gray-100);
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

.notification__icon--discussion {
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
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

.notification__icon--bug_status {
  background: var(--tone-violet-bg);
  color: var(--tone-violet-fg);
}

.notification__icon--deploy {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}

.notification__icon--meeting_followup {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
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
