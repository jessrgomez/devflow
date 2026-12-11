<script setup>
/*
 * The project's past meetings (the Meetings page's Past tab): every occurrence that's over, newest
 * first, by day in your time zone, 30 days at a time ("Show earlier meetings"), cancelled one-off
 * meetings too. Each says whether it has minutes (drafts only for people who may write them), how many
 * decisions were logged from them and how many of their action items are still open, and opens the
 * meeting with that day's minutes. Updates live while only the newest days are shown. Not shown in
 * demo mode (the parent decides).
 *
 * Android app (Step 1A): each page is kept on the phone; offline (or with the server out of reach) the
 * pages kept are shown, read-only, with when they were saved on this phone (a local copy, never synced
 * back). An earlier page never opened online is said to be missing.
 */
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import OfflineNote from './OfflineNote.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { MEETING_CACHE_ERRORS } from '@/composables/useMeetingCache.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData } from '@/composables/useMeetingsPageData.js'
import { getMeetingTypeMeta } from '@/constants/meetingTypes.js'
import { useAuthStore } from '@/stores/authStore.js'
import { formatShortDate } from '@/utils/dates.js'
import { actionItemsLabel, appendPage, decisionsLabel, minutesLabel, pastKey } from '@/utils/meetingHistory.js'
import { formatDuration, formatMeetingTime, groupByDay } from '@/utils/meetings.js'

const props = defineProps({
  project: { type: Object, required: true },
})

const auth = useAuthStore()
const pageData = useMeetingsPageData()

const items = ref([])
/** How the newest page was loaded: { fromCache, cachedAt, error } (the phone's copy, in the app). */
const saved = ref(null)
const nextBefore = ref(null)
const pages = ref(0)
const status = ref('idle') // idle | loading | success | error
const error = ref(null)
const isLoadingMore = ref(false)
const moreError = ref('')
let latestRequest = 0
let refreshTimer = null

async function loadFirst({ quiet = false } = {}) {
  const request = ++latestRequest
  if (!quiet) status.value = 'loading'
  try {
    const loaded = await pageData.loadPast(props.project.id)
    if (request !== latestRequest) return
    items.value = Array.isArray(loaded.page?.items) ? loaded.page.items : []
    nextBefore.value = loaded.page?.nextBefore ?? null
    saved.value = loaded
    pages.value = 1
    moreError.value = ''
    status.value = 'success'
  } catch (err) {
    if (request !== latestRequest) return
    if (!quiet || status.value !== 'success') {
      error.value = err
      status.value = 'error'
    }
  }
}

async function loadMore() {
  if (!nextBefore.value || isLoadingMore.value) return
  const request = latestRequest
  isLoadingMore.value = true
  moreError.value = ''
  try {
    const loaded = await pageData.loadPast(props.project.id, { before: nextBefore.value })
    if (request !== latestRequest) return
    items.value = appendPage(items.value, Array.isArray(loaded.page?.items) ? loaded.page.items : [], pastKey)
    nextBefore.value = loaded.page?.nextBefore ?? null
    pages.value += 1
  } catch (err) {
    moreError.value =
      err?.code === MEETING_CACHE_ERRORS.OFFLINE_NO_DATA
        ? 'Earlier meetings weren’t saved on this phone. Connect to the server to see them.'
        : err.message
  } finally {
    isLoadingMore.value = false
  }
}

watch(() => props.project.id, () => loadFirst(), { immediate: true })
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => loadFirst(),
)

const syncNote = computed(() => syncNoteOf(saved.value, 'Offline, read-only.'))
const offlineProblem = computed(() =>
  status.value === 'error'
    ? offlineProblemOf(
        error.value,
        'This project’s past meetings haven’t been saved on this phone yet. Open Past meetings once while online, and they stay available offline.',
      )
    : null,
)

useLiveEvents((event) => {
  // Older pages stay as they are: reloading would lose them.
  if (status.value !== 'success' || pages.value > 1) return
  const relevant =
    event.type === 'resync' ||
    (event.projectId === props.project.id &&
      ['meeting.saved', 'meeting.minutes', 'meeting.decisions'].includes(event.type))
  if (!relevant) return
  clearTimeout(refreshTimer)
  refreshTimer = setTimeout(() => loadFirst({ quiet: true }), 300)
})

const days = computed(() => groupByDay(items.value))
const shownSince = computed(() => (items.value.length ? items.value[items.value.length - 1].date : null))

/** The meeting, opened with that day's minutes (when there are some to open). */
function linkTo(item) {
  const query = { meeting: item.meetingId }
  if (item.minutes) query.minutes = item.date
  return { name: 'meetings', params: { projectKey: props.project.key }, query }
}
</script>

<template>
  <section class="past-meetings" aria-label="Past meetings">
    <OfflineNote v-if="syncNote && status === 'success'" :text="syncNote" />
    <div
      v-if="status === 'loading' || status === 'idle'" class="past-meetings__list" aria-busy="true"
      aria-label="Loading past meetings"
    >
      <span v-for="n in 4" :key="n" class="skeleton" style="height: 64px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="offlineProblem"
      :icon="offlineProblem.icon"
      :title="offlineProblem.title"
      :description="offlineProblem.description"
    />
    <StateMessage
      v-else-if="status === 'error'"
      variant="error"
      title="Couldn’t load past meetings"
      :description="error?.message"
      retryable
      @retry="loadFirst()"
    />
    <StateMessage
      v-else-if="!items.length"
      icon="calendar"
      title="No past meetings yet"
      description="Meetings that are over are listed here, with their minutes, decisions and action items."
    />
    <template v-else>
      <section v-for="day in days" :key="day.day" class="past-day" :aria-label="day.day">
        <h2 class="past-day__title">{{ day.day }}</h2>
        <ul role="list" class="past-meetings__list">
          <li v-for="item in day.items" :key="`${item.meetingId}|${item.date}`">
            <RouterLink :to="linkTo(item)" class="past-meeting" :class="{ 'is-cancelled': item.cancelled }">
              <span class="past-meeting__time">
                <span>{{ formatMeetingTime(item.startsAt) }}</span>
                <span class="past-meeting__length">{{ formatDuration(item.durationMinutes) }}</span>
              </span>
              <span class="past-meeting__body">
                <span class="past-meeting__title">
                  <span class="past-meeting__name">{{ item.title }}</span>
                  <BaseBadge v-if="item.meetingType !== 'general'" :tone="getMeetingTypeMeta(item.meetingType).tone">
                    {{ getMeetingTypeMeta(item.meetingType).label }}
                  </BaseBadge>
                  <BaseBadge v-if="item.cancelled" tone="red">Cancelled</BaseBadge>
                </span>
                <span v-if="!item.cancelled" class="past-meeting__facts">
                  <BaseBadge :tone="minutesLabel(item.minutes).tone">
                    <AppIcon name="file" :size="12" />
                    {{ minutesLabel(item.minutes).label }}
                  </BaseBadge>
                  <span v-if="decisionsLabel(item.decisions)" class="past-meeting__fact">
                    <AppIcon name="flag" :size="12" />
                    {{ decisionsLabel(item.decisions) }}
                  </span>
                  <span
                    v-if="actionItemsLabel(item.openActionItems, item.actionItems)"
                    class="past-meeting__fact"
                    :class="{ 'is-open': item.openActionItems > 0 }"
                  >
                    <AppIcon name="check-circle" :size="12" />
                    {{ actionItemsLabel(item.openActionItems, item.actionItems) }}
                  </span>
                </span>
              </span>
              <AppIcon name="chevron-right" :size="16" class="past-meeting__chevron" />
            </RouterLink>
          </li>
        </ul>
      </section>

      <div class="past-meetings__footer">
        <p v-if="shownSince" class="past-meetings__since">Showing meetings since {{ formatShortDate(shownSince) }}.</p>
        <p v-if="moreError" class="past-meetings__error" role="alert">{{ moreError }}</p>
        <button
          v-if="nextBefore"
          type="button"
          class="btn btn--secondary btn--sm"
          :disabled="isLoadingMore"
          @click="loadMore"
        >
          {{ isLoadingMore ? 'Loading…' : 'Show earlier meetings' }}
        </button>
      </div>
    </template>
  </section>
</template>

<style scoped>
.past-meetings {
  display: grid;
  gap: var(--space-5);
}

.past-meetings__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.past-day__title {
  margin-bottom: var(--space-2);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.past-meeting {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  color: inherit;
  text-decoration: none;
}

.past-meeting:hover {
  background: var(--color-bg-hover);
  text-decoration: none;
}

.past-meeting.is-cancelled .past-meeting__name {
  text-decoration: line-through;
}

.past-meeting__time {
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  min-width: 72px;
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.past-meeting__length {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-normal);
}

.past-meeting__body {
  display: grid;
  flex: 1;
  gap: var(--space-1);
  min-width: 0;
}

.past-meeting__title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-weight: var(--weight-semibold);
}

.past-meeting__name {
  overflow-wrap: anywhere;
}

.past-meeting__facts {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.past-meeting__fact {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.past-meeting__fact.is-open {
  color: var(--tone-amber-fg);
}

.past-meeting__chevron {
  flex-shrink: 0;
  color: var(--color-text-muted);
}

.past-meetings__footer {
  display: grid;
  justify-items: start;
  gap: var(--space-2);
}

.past-meetings__since {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.past-meetings__error {
  color: var(--tone-red-fg);
  font-size: var(--text-sm);
}

@media (max-width: 479px) {
  .past-meeting {
    gap: var(--space-3);
    padding: var(--space-3);
  }

  .past-meeting__time {
    min-width: 56px;
  }
}
</style>
