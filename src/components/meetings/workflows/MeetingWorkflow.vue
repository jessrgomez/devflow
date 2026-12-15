<script setup>
/*
 * The opened meeting's own section for its kind: Daily Standup, Bug Review or Sprint Review (a plain
 * meeting has none). The parent shows it outside demo mode; in the Android app, offline, each panel shows
 * the copy kept on the phone, read-only (Step 1A).
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BugReviewPanel from '@/components/meetings/workflows/BugReviewPanel.vue'
import SprintReviewPanel from '@/components/meetings/workflows/SprintReviewPanel.vue'
import StandupPanel from '@/components/meetings/workflows/StandupPanel.vue'
import { getMeetingTypeMeta } from '@/constants/meetingTypes.js'
import { meetingTypeOf } from '@/utils/meetingWorkflows.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
})

const type = computed(() => meetingTypeOf(props.meeting))
const meta = computed(() => getMeetingTypeMeta(type.value))
const headingId = computed(() => `workflow-${props.meeting.id}`)
</script>

<template>
  <section v-if="type !== 'general'" class="meeting-workflow" :aria-labelledby="headingId">
    <h3 :id="headingId" class="meeting-workflow__title">
      <AppIcon :name="meta.icon" :size="16" />
      {{ meta.label }}
    </h3>
    <StandupPanel v-if="type === 'standup'" :meeting="meeting" :project="project" />
    <BugReviewPanel v-else-if="type === 'bug_review'" :meeting="meeting" :project="project" />
    <SprintReviewPanel v-else-if="type === 'sprint_review'" :meeting="meeting" :project="project" />
  </section>
</template>

<style scoped>
.meeting-workflow {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.meeting-workflow__title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}
</style>
