<script setup>
/* A task key (WEB-147) that opens the task on its project board, or a bug's page in Issues & Bugs. */
import { computed } from 'vue'

const props = defineProps({
  task: { type: Object, required: true },
  projectKey: { type: String, required: true },
})

const to = computed(() =>
  props.task.type === 'bug'
    ? { name: 'bug', params: { bugKey: props.task.key } }
    : { name: 'project-board', params: { projectKey: props.projectKey }, query: { task: props.task.key } },
)
</script>

<template>
  <RouterLink :to="to" class="task-key-link" :title="task.title">{{ task.key }}</RouterLink>
</template>

<style scoped>
.task-key-link {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  white-space: nowrap;
}
</style>
