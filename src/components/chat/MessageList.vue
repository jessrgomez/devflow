<script setup>
/*
 * The messages of one conversation, grouped by day. Consecutive messages by
 * the same person share a header; a "New messages" divider marks where your
 * unread messages start. On opening it scrolls to the linked message
 * (?message=, highlighted), else the first unread one, else the latest.
 */
import { computed, ref, watch } from 'vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import MessageBody from './MessageBody.vue'
import { groupMessagesByDay } from '@/utils/chatMessages.js'
import { formatDateTime, formatDayLabel, formatTime } from '@/utils/dates.js'

const props = defineProps({
  /** Changes when another conversation is opened (used to scroll once per conversation). */
  conversationKey: { type: String, required: true },
  /** Accessible name of the scroll area, e.g. "Messages in #general". */
  label: { type: String, required: true },
  messages: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  currentUserId: { type: String, default: null },
  tasksByKey: { type: Object, default: () => ({}) },
  projectKey: { type: String, required: true },
  /** Your read marker before this visit: later messages by others are new. */
  unreadAfter: { type: String, default: null },
  highlightId: { type: String, default: null },
  loading: { type: Boolean, default: false },
})

const scrollRef = ref(null)
const days = computed(() =>
  groupMessagesByDay(props.messages, { unreadAfter: props.unreadAfter, currentUserId: props.currentUserId }),
)

const authorOf = (message) => props.usersById[message.authorId] ?? null
const mentionedUsers = (message) => message.mentionIds.map((id) => props.usersById[id]).filter(Boolean)
const mentionsMe = (message) => Boolean(props.currentUserId) && message.mentionIds.includes(props.currentUserId)

// ---------- Scrolling ----------
function scrollToBottom() {
  const container = scrollRef.value
  if (container) container.scrollTop = container.scrollHeight
}

function scrollToOpeningPosition() {
  const highlighted = props.highlightId && document.getElementById(`message-${props.highlightId}`)
  if (highlighted) {
    highlighted.scrollIntoView({ block: 'center' })
    return
  }
  const divider = scrollRef.value?.querySelector('.new-divider')
  if (divider) divider.scrollIntoView({ block: 'start' })
  else scrollToBottom()
}

let scrolledFor = null
watch(
  () => [props.conversationKey, props.loading, props.messages.length],
  ([key, loading, count], previous) => {
    if (loading) return
    if (key !== scrolledFor) {
      scrolledFor = key
      scrollToOpeningPosition()
    } else if (previous && count > previous[2]) {
      scrollToBottom() // a message was just sent
    }
  },
  { immediate: true, flush: 'post' },
)

// Following another notification into the same conversation.
watch(
  () => props.highlightId,
  () => {
    if (!props.loading) scrollToOpeningPosition()
  },
  { flush: 'post' },
)
</script>

<template>
  <section ref="scrollRef" class="message-list" :aria-label="label" :aria-busy="loading" tabindex="0">
    <div v-if="loading" class="message-list__loading">
      <div v-for="n in 4" :key="n" class="message">
        <span class="skeleton" style="width: 32px; height: 32px; border-radius: 50%" />
        <div class="message__content">
          <span class="skeleton" style="width: 140px; height: 12px" />
          <span class="skeleton" style="width: 80%; height: 14px; margin-top: 8px" />
        </div>
      </div>
    </div>

    <slot v-else-if="messages.length === 0" name="empty" />

    <ol v-else role="list" class="days">
      <li v-for="day in days" :key="day.dayKey" class="day">
        <h3 class="day__label"><span>{{ formatDayLabel(day.dayKey) }}</span></h3>
        <ol role="list" class="day__messages">
          <template v-for="item in day.items" :key="item.message.id">
            <li v-if="item.startsUnread" class="new-divider"><span>New messages</span></li>
            <li
              :id="`message-${item.message.id}`"
              class="message"
              :class="{
                'message--continued': !item.startsGroup,
                'message--mentions-me': mentionsMe(item.message),
                'is-highlighted': item.message.id === highlightId,
              }"
            >
              <BaseAvatar v-if="item.startsGroup" :user="authorOf(item.message)" :size="32" decorative />
              <time v-else class="message__gutter-time" :datetime="item.message.createdAt" aria-hidden="true">
                {{ formatTime(item.message.createdAt) }}
              </time>

              <div class="message__content">
                <p v-if="item.startsGroup" class="message__header">
                  <strong>{{ authorOf(item.message)?.name ?? 'Someone' }}</strong>
                  <time :datetime="item.message.createdAt" :title="formatDateTime(item.message.createdAt)">
                    {{ formatTime(item.message.createdAt) }}
                  </time>
                </p>
                <!-- Continued messages hide the header, but each message still reads on its own. -->
                <p v-else class="visually-hidden">
                  {{ authorOf(item.message)?.name ?? 'Someone' }}, {{ formatTime(item.message.createdAt) }}
                </p>
                <MessageBody
                  :body="item.message.body"
                  :mentioned-users="mentionedUsers(item.message)"
                  :tasks-by-key="tasksByKey"
                  :project-key="projectKey"
                  :current-user-id="currentUserId"
                />
              </div>
            </li>
          </template>
        </ol>
      </li>
    </ol>
  </section>
</template>

<style scoped>
.message-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-2) 0 var(--space-4);
  overscroll-behavior: contain;
}

.message-list:focus-visible {
  outline-offset: -2px;
}

.message-list__loading {
  padding-top: var(--space-4);
}

.days,
.day__messages {
  margin: 0;
}

.day__label {
  position: sticky;
  top: 0;
  z-index: 1;
  display: flex;
  justify-content: center;
  margin: var(--space-3) 0 var(--space-1);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.day__label span {
  padding: 2px var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-full);
  background: var(--color-bg-surface);
  color: var(--color-text-secondary);
}

.new-divider {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin: var(--space-2) var(--space-5);
  color: var(--tone-red-fg);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.new-divider::before,
.new-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: currentColor;
  opacity: 0.4;
}

.message {
  display: flex;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-5);
}

.message--continued {
  padding-top: 2px;
}

.message:hover {
  background: var(--color-bg-subtle);
}

.message--mentions-me {
  box-shadow: inset 3px 0 0 var(--tone-amber-fg);
  background: #fffaf0;
}

.message.is-highlighted {
  animation: highlight 2.4s var(--ease-out);
}

@keyframes highlight {
  0%,
  40% {
    background: var(--color-primary-100);
  }
}

.message__gutter-time {
  flex-shrink: 0;
  width: 32px;
  padding-top: 3px;
  color: transparent;
  font-size: 10px;
  text-align: right;
  white-space: nowrap;
}

.message:hover .message__gutter-time {
  color: var(--color-text-muted);
}

.message__content {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.message__header {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
  margin-bottom: 2px;
}

.message__header strong {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.message__header time {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

@media (max-width: 479px) {
  .message {
    padding: var(--space-2) var(--space-4);
  }
}
</style>
