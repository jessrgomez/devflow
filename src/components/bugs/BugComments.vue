<script setup>
/*
 * Comments on a bug: the bug's ticket discussion, the same conversation Team Chat
 * shows under Tickets (so @mentions, notifications and live updates work the same).
 */
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import MessageComposer from '@/components/chat/MessageComposer.vue'
import MessageList from '@/components/chat/MessageList.vue'
import { useConversation } from '@/composables/useConversation.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { markConversationRead } from '@/services/chatService.js'

const props = defineProps({
  /** { id, key, projectId } */
  bug: { type: Object, required: true },
  projectKey: { type: String, required: true },
  members: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  currentUserId: { type: String, default: null },
  canComment: { type: Boolean, default: false },
  readOnlyReason: { type: String, default: '' },
})

const target = computed(() => ({ type: 'ticket', id: props.bug.id }))
const conversation = useConversation(() => target.value)
const feedback = ref(null)
const mentionable = computed(() => props.members.filter((user) => user.id !== props.currentUserId))

// Reading the comments also reads your notifications about them.
watch(
  () => conversation.status.value,
  (status) => {
    if (status === 'success') markConversationRead(target.value).catch(() => {})
  },
)

useLiveEvents((event) => {
  if (event.type === 'message.created') conversation.receive(event.data)
  else if (event.type === 'resync') conversation.refresh()
})

async function send(body) {
  const { notifiedUserIds } = await conversation.send(body)
  const names = notifiedUserIds.map((id) => props.usersById[id]?.name).filter(Boolean)
  feedback.value = { tone: 'success', message: names.length ? `Sent. Notified ${names.join(', ')}.` : 'Sent.' }
}
</script>

<template>
  <div class="comments">
    <StateMessage
      v-if="conversation.status.value === 'error'"
      variant="error"
      compact
      title="Comments couldn't be loaded"
      :description="conversation.error.value?.message"
      retryable
      @retry="conversation.reload"
    />

    <div v-else class="comments__list">
      <MessageList
        :conversation-key="conversation.key.value ?? bug.id"
        :label="`Comments on ${bug.key}`"
        :messages="conversation.messages.value"
        :users-by-id="usersById"
        :current-user-id="currentUserId"
        :project-key="projectKey"
        :unread-after="conversation.lastReadAt.value"
        :loading="conversation.status.value !== 'success'"
      >
        <template #empty>
          <p class="comments__empty">No comments yet. Ask a question or add what you found.</p>
        </template>
      </MessageList>
    </div>

    <MessageComposer
      v-if="canComment"
      :conversation-key="conversation.key.value ?? bug.id"
      :label="`Comment on ${bug.key}`"
      :placeholder="`Comment on ${bug.key}. Type @ to mention someone.`"
      :members="mentionable"
      :submit="send"
      :disabled="conversation.status.value !== 'success'"
      :feedback="feedback"
    />
    <p v-else class="comments__read-only" role="note">
      <AppIcon name="shield" :size="16" />
      {{ readOnlyReason }} You can still read the comments.
    </p>
  </div>
</template>

<style scoped>
.comments {
  display: grid;
  /* One column no wider than the panel: an auto column grew to the messages' width at 320 px. */
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-3);
}

.comments__list {
  display: flex;
  flex-direction: column;
  max-height: 420px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

.comments__empty {
  padding: var(--space-4);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.comments__read-only {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
