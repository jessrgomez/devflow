<script setup>
/*
 * The project's conversations: channels, then ticket discussions (one per
 * task, most recent first). Unread conversations are bold with a count;
 * a count that includes a mention of you is highlighted.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { conversationKey } from '@/utils/chatMessages.js'

const props = defineProps({
  projectKey: { type: String, required: true },
  /** Shown as the name of the project group. */
  projectName: { type: String, default: '' },
  /** Channels with { unreadCount, unreadMentionCount }, in display order. */
  channels: { type: Array, default: () => [] },
  /** [{ task, unreadCount, unreadMentionCount }] in display order. */
  discussions: { type: Array, default: () => [] },
  /** conversationKey() of the open conversation. */
  activeKey: { type: String, default: null },
  loading: { type: Boolean, default: false },
  /** Shows the "New channel" button (people who can work in this project). */
  canCreateChannel: { type: Boolean, default: true },
})

const emit = defineEmits(['create-channel'])

const isActive = (type, id) => props.activeKey === conversationKey({ type, id })

function unreadLabel(item) {
  const messages = `${item.unreadCount} unread ${item.unreadCount === 1 ? 'message' : 'messages'}`
  return item.unreadMentionCount ? `${messages}, mentions you` : messages
}
</script>

<template>
  <nav class="chat-nav" aria-label="Conversations">
    <section class="chat-nav__section" aria-labelledby="chat-nav-channels">
      <div class="chat-nav__heading">
        <h2 id="chat-nav-channels">Channels</h2>
        <button
          v-if="canCreateChannel"
          type="button"
          class="icon-btn chat-nav__add"
          aria-label="New channel"
          title="New channel"
          :disabled="loading"
          @click="emit('create-channel')"
        >
          <AppIcon name="plus" :size="16" />
        </button>
      </div>

      <ul v-if="loading" role="list" class="chat-nav__list" aria-label="Loading channels">
        <li v-for="n in 3" :key="n" class="chat-nav__skeleton"><span class="skeleton" style="width: 70%; height: 14px" /></li>
      </ul>
      <ul v-else role="list" class="chat-nav__list">
        <li v-for="channel in channels" :key="channel.id">
          <RouterLink
            :to="{ name: 'chat', params: { projectKey, channelName: channel.name } }"
            class="chat-nav__link"
            :class="{ 'is-active': isActive('channel', channel.id), 'is-unread': channel.unreadCount > 0 }"
            :aria-current="isActive('channel', channel.id) ? 'page' : undefined"
          >
            <AppIcon
              :name="channel.isProjectGroup ? 'users' : channel.isPrivate ? 'lock' : 'hash'"
              :size="16"
              class="chat-nav__icon"
            />
            <span class="chat-nav__name">{{ channel.isProjectGroup && projectName ? projectName : channel.name }}</span>
            <span v-if="channel.isProjectGroup" class="visually-hidden">(project group)</span>
            <span v-else-if="channel.isPrivate" class="visually-hidden">(private)</span>
            <span
              v-if="channel.unreadCount"
              class="chat-nav__count"
              :class="{ 'chat-nav__count--mention': channel.unreadMentionCount }"
            >
              <span aria-hidden="true">{{ channel.unreadMentionCount ? '@' : '' }}{{ channel.unreadCount }}</span>
              <span class="visually-hidden">{{ unreadLabel(channel) }}</span>
            </span>
          </RouterLink>
        </li>
      </ul>
    </section>

    <section class="chat-nav__section" aria-labelledby="chat-nav-discussions">
      <div class="chat-nav__heading">
        <h2 id="chat-nav-discussions">Ticket discussions</h2>
      </div>

      <ul v-if="!loading && discussions.length" role="list" class="chat-nav__list">
        <li v-for="discussion in discussions" :key="discussion.task.id">
          <RouterLink
            :to="{ name: 'chat-ticket', params: { projectKey, taskKey: discussion.task.key } }"
            class="chat-nav__link chat-nav__link--ticket"
            :class="{
              'is-active': isActive('ticket', discussion.task.id),
              'is-unread': discussion.unreadCount > 0,
            }"
            :aria-current="isActive('ticket', discussion.task.id) ? 'page' : undefined"
            :title="discussion.task.title"
          >
            <TaskTypeIcon :type="discussion.task.type" :size="14" class="chat-nav__icon" />
            <span class="chat-nav__name">
              <span class="task-key">{{ discussion.task.key }}</span>
              {{ discussion.task.title }}
            </span>
            <span
              v-if="discussion.unreadCount"
              class="chat-nav__count"
              :class="{ 'chat-nav__count--mention': discussion.unreadMentionCount }"
            >
              <span aria-hidden="true">
                {{ discussion.unreadMentionCount ? '@' : '' }}{{ discussion.unreadCount }}
              </span>
              <span class="visually-hidden">{{ unreadLabel(discussion) }}</span>
            </span>
          </RouterLink>
        </li>
      </ul>
      <p v-else-if="!loading" class="chat-nav__hint">
        To discuss a task, open it on the board and choose <strong>Open discussion</strong>.
      </p>
    </section>
  </nav>
</template>

<style scoped>
.chat-nav {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-height: 0;
  padding: var(--space-3) var(--space-2);
  overflow-y: auto;
}

.chat-nav__heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 32px;
  padding: 0 var(--space-1) 0 var(--space-3);
}

.chat-nav__heading h2 {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.chat-nav__add {
  width: 30px;
  height: 30px;
}

.chat-nav__add:disabled {
  opacity: 0.4;
}

.chat-nav__list {
  display: grid;
  /* minmax(0, …) lets long titles shrink and end in "…" instead of widening the list. */
  grid-template-columns: minmax(0, 1fr);
  gap: 1px;
  margin: 0;
}

.chat-nav__skeleton {
  padding: var(--space-2) var(--space-3);
}

.chat-nav__link {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 34px;
  padding: 6px var(--space-3);
  border-radius: var(--radius-md);
  color: var(--color-text-secondary);
  text-decoration: none;
  transition: background-color var(--duration-fast) ease;
}

.chat-nav__link:hover {
  background: var(--color-bg-hover);
  color: var(--color-text);
  text-decoration: none;
}

.chat-nav__link:active {
  background: var(--color-gray-100);
}

.chat-nav__link.is-unread {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.chat-nav__link.is-active {
  background: var(--color-primary-50);
  color: var(--color-primary-700);
  font-weight: var(--weight-semibold);
}

.chat-nav__icon {
  flex-shrink: 0;
  color: var(--color-text-muted);
}

.chat-nav__link.is-active .chat-nav__icon {
  color: inherit;
}

.chat-nav__name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-nav__link--ticket .task-key {
  margin-right: 2px;
}

.chat-nav__count {
  flex-shrink: 0;
  min-width: 20px;
  padding: 1px 6px;
  border-radius: var(--radius-full);
  background: var(--tone-neutral-bg);
  color: var(--tone-neutral-fg);
  font-size: var(--text-xs);
  font-weight: var(--weight-bold);
  text-align: center;
}

.chat-nav__count--mention {
  background: var(--tone-red-fg);
  color: #fff;
}

.chat-nav__hint {
  padding: var(--space-1) var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
