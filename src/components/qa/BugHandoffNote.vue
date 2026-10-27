<script setup>
/*
 * Where a failed test stands with developers:
 *   ready for retest  the linked bug is In QA or Done
 *   awaiting fix      the linked bug is still being worked on
 *   no bug            the failure hasn't been handed off
 * Renders nothing for passed, blocked or not-run cases.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import { getStatusMeta } from '@/constants/taskMeta.js'

const props = defineProps({
  /** A row from buildTestCaseRows(): needs status, bugTask, readyForRetest. */
  row: { type: Object, required: true },
  projectKey: { type: String, required: true },
})

const state = computed(() => {
  if (props.row.status !== 'failed') return null
  if (props.row.readyForRetest) return 'retest'
  return props.row.bugTask ? 'awaiting-fix' : 'no-bug'
})
const bugStatusLabel = computed(() => (props.row.bugTask ? getStatusMeta(props.row.bugTask.status).label : ''))
</script>

<template>
  <p v-if="state" class="handoff" :class="`handoff--${state}`">
    <template v-if="state === 'retest'">
      <AppIcon name="refresh" :size="14" />
      <span>
        Ready for retest: <TaskKeyLink :task="row.bugTask" :project-key="projectKey" /> is {{ bugStatusLabel }}
      </span>
    </template>
    <template v-else-if="state === 'awaiting-fix'">
      <AppIcon name="bug" :size="14" />
      <span>
        Bug <TaskKeyLink :task="row.bugTask" :project-key="projectKey" /> · {{ bugStatusLabel }}
      </span>
    </template>
    <template v-else>
      <AppIcon name="alert" :size="14" />
      <span>No bug linked yet</span>
    </template>
  </p>
</template>

<style scoped>
.handoff {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  line-height: 1.4;
}

.handoff--retest {
  color: var(--tone-violet-fg);
  font-weight: var(--weight-semibold);
}

.handoff--retest :deep(.task-key-link) {
  color: inherit;
  text-decoration: underline;
}
</style>
