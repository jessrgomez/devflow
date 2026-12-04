<script setup>
/*
 * "Related meetings" on a task (the board's drawer) or a bug (its page): the meetings it's linked to,
 * each opening the meeting in Meetings. Upcoming ones first, with their next start (the API sends it
 * however far ahead); then past and cancelled ones. The parent shows this only online, outside demo
 * mode, for work that's on the server, and to people who see Meetings in the project. Updates live.
 */
import { computed } from 'vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { fetchTaskMeetings } from '@/services/meetingService.js'
import { splitTaskMeetings } from '@/utils/meetingWorkItems.js'
import { formatMeetingDay, formatMeetingTime, repeatLabel } from '@/utils/meetings.js'

const props = defineProps({
  taskId: { type: String, required: true },
  projectKey: { type: String, required: true },
})

const data = useAsyncData(() => props.taskId, fetchTaskMeetings)
const meetings = computed(() => data.data.value ?? [])
const groups = computed(() => splitTaskMeetings(meetings.value))
const ordered = computed(() => [...groups.value.upcoming, ...groups.value.past])

useLiveEvents((event) => {
  // Any link change may be this task's (the event only names the meeting); a saved meeting only if listed.
  if (event.type === 'resync' || event.type === 'meeting.work_items') data.refreshSoon()
  if (event.type === 'meeting.saved' && meetings.value.some((meeting) => meeting.id === event.data?.id)) {
    data.refreshSoon()
  }
})

const linkTo = (meeting) => ({ name: 'meetings', params: { projectKey: props.projectKey }, query: { meeting: meeting.id } })
</script>

<template>
  <div class="related-meetings">
    <span
      v-if="data.status.value === 'idle' || data.status.value === 'loading'"
      class="skeleton"
      style="display: block; height: 40px; border-radius: 8px"
      aria-busy="true"
      aria-label="Loading related meetings"
    />
    <StateMessage
      v-else-if="data.status.value === 'error'"
      variant="error"
      compact
      title="Couldn’t load the meetings"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />
    <p v-else-if="!meetings.length" class="related-meetings__empty">Not linked to any meeting yet.</p>
    <ul v-else class="related-meetings__list">
      <li v-for="meeting in ordered" :key="meeting.id" class="related-meetings__item">
        <RouterLink :to="linkTo(meeting)" class="related-meetings__title">{{ meeting.title }}</RouterLink>
        <span class="related-meetings__when">
          <BaseBadge v-if="meeting.cancelledAt" tone="red">Cancelled</BaseBadge>
          <template v-else-if="meeting.occurrences?.length">
            Next: {{ formatMeetingDay(meeting.occurrences[0]) }}, {{ formatMeetingTime(meeting.occurrences[0]) }} ·
            {{ repeatLabel(meeting) }}
          </template>
          <template v-else>No upcoming time</template>
        </span>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.related-meetings__empty {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.related-meetings__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.related-meetings__item {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  font-size: var(--text-sm);
}

.related-meetings__title {
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.related-meetings__when {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1);
  color: var(--color-text-muted);
}
</style>
