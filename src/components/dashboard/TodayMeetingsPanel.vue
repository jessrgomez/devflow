<script setup>
/*
 * Dashboard: your meetings today, across your projects (GET /api/meetings/upcoming for today in your
 * time zone), with "Join" for the one that's on or next. Updates live and every 30 seconds.
 * Hidden without Meetings in any project, and in the Android app offline (it needs the server).
 */
import { computed, onScopeDispose, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { getModule } from '@/constants/modules.js'
import { fetchUpcomingMeetings } from '@/services/meetingService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { isSafeMeetingLink } from '@/utils/meetingLink.js'
import { currentOrNext, flattenOccurrences, formatMeetingTime, isLive, startsIn, todayRange } from '@/utils/meetings.js'

const auth = useAuthStore()
const workspace = useWorkspaceStore()
const visible = computed(() => !auth.isOffline && auth.canOpenModule(getModule('meetings')))

const now = ref(Date.now())
const timer = setInterval(() => (now.value = Date.now()), 30_000)
onScopeDispose(() => clearInterval(timer))

const data = useAsyncData(
  () => (visible.value ? new Date(todayRange().from).toDateString() : null),
  () => fetchUpcomingMeetings(todayRange()),
)
const occurrences = computed(() => flattenOccurrences(data.data.value ?? []))
const next = computed(() => currentOrNext(occurrences.value, now.value))
const isLoading = computed(() => data.status.value === 'idle' || data.status.value === 'loading')

useLiveEvents((event) => {
  if (event.type === 'meeting.saved' || event.type === 'resync') data.refreshSoon()
})

function projectOf(occurrence) {
  return workspace.projectsById[occurrence.meeting.projectId] ?? null
}

function joinUrlOf(occurrence) {
  return isSafeMeetingLink(occurrence.meeting.joinUrl) ? occurrence.meeting.joinUrl : ''
}

function isOver(occurrence) {
  return new Date(occurrence.endsAt).getTime() <= now.value
}
</script>

<template>
  <BasePanel v-if="visible" title="Today’s meetings" :subtitle="isLoading ? '' : 'Across your projects, in your time zone'">
    <div v-if="isLoading" aria-label="Loading meetings" class="today__skeleton">
      <span v-for="n in 2" :key="n" class="skeleton" style="height: 44px; border-radius: 6px" />
    </div>

    <StateMessage
      v-else-if="data.status.value === 'error'"
      compact
      variant="error"
      title="Couldn't load your meetings"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />

    <StateMessage
      v-else-if="occurrences.length === 0"
      compact
      icon="calendar"
      title="No meetings today"
      description="Meetings you’re invited to show up here, with a Join button when they start."
    />

    <ul v-else role="list" class="today">
      <li
        v-for="item in occurrences"
        :key="item.key"
        class="today__item"
        :class="{ 'is-over': isOver(item), 'is-next': next?.key === item.key }"
      >
        <span class="today__time">{{ formatMeetingTime(item.startsAt) }}</span>
        <span class="today__body">
          <RouterLink
            v-if="projectOf(item)"
            :to="{ name: 'meetings', params: { projectKey: projectOf(item).key }, query: { meeting: item.meeting.id } }"
            class="today__title"
          >
            {{ item.meeting.title }}
          </RouterLink>
          <span class="today__meta">
            <span v-if="projectOf(item)" class="task-key">{{ projectOf(item).key }}</span>
            <BaseBadge v-if="isLive(item, now)" tone="teal" dot>Now</BaseBadge>
            <span v-else-if="!isOver(item)">{{ startsIn(item.startsAt, now) }}</span>
            <span v-else>Ended</span>
          </span>
        </span>
        <a
          v-if="joinUrlOf(item) && !isOver(item)"
          :href="joinUrlOf(item)"
          target="_blank"
          rel="noopener noreferrer"
          class="btn btn--sm"
          :class="isLive(item, now) || next?.key === item.key ? 'btn--primary' : 'btn--secondary'"
          :aria-label="`Join ${item.meeting.title}`"
        >
          <AppIcon name="video" :size="14" />
          Join
        </a>
      </li>
    </ul>
  </BasePanel>
</template>

<style scoped>
.today__skeleton {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.today {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}

.today__item {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--color-border);
}

.today__item:last-child {
  border-bottom: 0;
}

.today__item.is-over {
  opacity: 0.6;
}

.today__time {
  min-width: 64px;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.today__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.today__title {
  overflow: hidden;
  color: var(--color-text);
  font-weight: var(--weight-medium);
  text-decoration: none;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.today__title:hover {
  text-decoration: underline;
}

.today__meta {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.today__item .btn {
  flex-shrink: 0;
  text-decoration: none;
}
</style>
