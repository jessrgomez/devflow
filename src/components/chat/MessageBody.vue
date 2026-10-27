<script setup>
/*
 * A message's text with @mentions highlighted and task keys linked.
 * Built from parsed pieces and rendered as text, never as HTML.
 */
import { computed } from 'vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import { parseMessageBody } from '@/utils/chatMessages.js'

const props = defineProps({
  body: { type: String, required: true },
  /** Users the server found mentioned in this message. */
  mentionedUsers: { type: Array, default: () => [] },
  /** Task key -> task, for linking keys like WEB-142. */
  tasksByKey: { type: Object, default: () => ({}) },
  projectKey: { type: String, required: true },
  currentUserId: { type: String, default: null },
})

const segments = computed(() =>
  parseMessageBody(props.body, { mentionedUsers: props.mentionedUsers, tasksByKey: props.tasksByKey }),
)
</script>

<!-- Kept on few lines on purpose: whitespace inside is shown as-is (pre-wrap). -->
<template>
  <p class="message-body"><template v-for="(segment, index) in segments" :key="index"><span v-if="segment.type === 'mention'" class="mention" :class="{ 'mention--me': segment.user.id === currentUserId }">{{ segment.text }}</span><TaskKeyLink v-else-if="segment.type === 'task'" :task="segment.task" :project-key="projectKey" /><template v-else>{{ segment.text }}</template></template></p>
</template>

<style scoped>
.message-body {
  color: var(--color-gray-800);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.mention {
  padding: 0 2px;
  border-radius: var(--radius-sm);
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
  font-weight: var(--weight-semibold);
}

.mention--me {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}
</style>
