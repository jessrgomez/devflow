<script setup>
/*
 * "History" on an opened meeting: what happened to it, newest first (scheduled, changed and what changed,
 * minutes, files, linked work, workflow entries, decisions), from the project's activity feed, 30 at a
 * time with "Show earlier". Closed until opened, so it loads only when someone wants it. The API
 * leaves out entries about a bug for people who don't see Issues & Bugs. Updates live while open.
 * Plain text only. Not shown in demo mode (the parent decides).
 *
 * Android app (Step 1A): the newest page is kept on the phone; offline it's shown read-only with when it
 * was saved on this phone (a local copy, never synced back). Earlier pages aren't kept, so "Show
 * earlier" needs a connection.
 */
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData } from '@/composables/useMeetingsPageData.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'
import { appendPage, historyIcon } from '@/utils/meetingHistory.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
})

const workspace = useWorkspaceStore()
const auth = useAuthStore()
const pageData = useMeetingsPageData()
const panelId = computed(() => `meeting-history-${props.meeting.id}`)

const isOpen = ref(false)
const entries = ref([])
/** How the newest page was loaded: { fromCache, cachedAt, error } (the phone's copy, in the app). */
const saved = ref(null)
const fromPhone = computed(() => Boolean(saved.value?.fromCache))
const nextCursor = ref(null)
const status = ref('idle') // idle | loading | success | error
const error = ref(null)
const isLoadingMore = ref(false)
const moreError = ref('')
let latestRequest = 0
let refreshTimer = null

/** The newest page; quiet keeps what's shown until it arrives (live updates). */
async function loadFirst({ quiet = false } = {}) {
  const request = ++latestRequest
  if (!quiet) status.value = 'loading'
  try {
    const loaded = await pageData.loadHistory(props.meeting)
    if (request !== latestRequest) return
    entries.value = Array.isArray(loaded.data?.entries) ? loaded.data.entries : []
    nextCursor.value = loaded.data?.nextCursor ?? null
    saved.value = loaded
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
  if (!nextCursor.value || isLoadingMore.value || fromPhone.value) return
  const request = latestRequest
  isLoadingMore.value = true
  moreError.value = ''
  try {
    const { data: page } = await pageData.loadHistory(props.meeting, { before: nextCursor.value })
    if (request !== latestRequest) return
    entries.value = appendPage(entries.value, Array.isArray(page?.entries) ? page.entries : [])
    nextCursor.value = page?.nextCursor ?? null
  } catch (err) {
    moreError.value = err.message
  } finally {
    isLoadingMore.value = false
  }
}

const syncNote = computed(() => syncNoteOf(saved.value, 'Offline: the latest history only.'))
const offlineProblem = computed(() =>
  status.value === 'error'
    ? offlineProblemOf(error.value, 'This meeting’s history hasn’t been saved on this phone yet. Open History once while online.')
    : null,
)
// Back online (or offline again): read again if it's open, from the server or the phone.
watch(
  () => auth.isOffline,
  () => {
    if (isOpen.value) loadFirst()
    else status.value = 'idle'
  },
)

function toggle() {
  isOpen.value = !isOpen.value
  if (isOpen.value && status.value !== 'success') loadFirst()
}

useLiveEvents((event) => {
  if (!isOpen.value || status.value !== 'success') return
  const aboutThis =
    event.type === 'resync' ||
    (event.projectId === props.project.id &&
      event.type?.startsWith('meeting.') &&
      (event.type === 'meeting.decisions' || (event.data?.meetingId ?? event.data?.id) === props.meeting.id))
  if (!aboutThis) return
  clearTimeout(refreshTimer)
  refreshTimer = setTimeout(() => loadFirst({ quiet: true }), 300)
})

/** " · renamed from “Prep”" after the target (right after it, so the space is in the text). */
const detailText = (entry) => (entry.detail ? ` · ${entry.detail}` : '')

function actorName(entry) {
  if (!entry.actorId) return 'Someone'
  return workspace.usersById[entry.actorId]?.name ?? 'A former member'
}
</script>

<template>
  <section class="meeting-history" :aria-labelledby="`${panelId}-title`">
    <h3 :id="`${panelId}-title`" class="meeting-history__title">
      <button
        type="button"
        class="meeting-history__toggle"
        :aria-expanded="isOpen"
        :aria-controls="panelId"
        @click="toggle"
      >
        <AppIcon :name="isOpen ? 'chevron-down' : 'chevron-right'" :size="16" />
        History
      </button>
    </h3>

    <div v-if="isOpen" :id="panelId" class="meeting-history__panel">
      <OfflineNote v-if="syncNote && status === 'success'" :text="syncNote" />
      <div v-if="status === 'loading'" class="meeting-history__list" aria-busy="true" aria-label="Loading history">
        <span v-for="n in 3" :key="n" class="skeleton" style="height: 36px; border-radius: 8px" />
      </div>
      <StateMessage
        v-else-if="offlineProblem"
        compact
        :icon="offlineProblem.icon"
        :title="offlineProblem.title"
        :description="offlineProblem.description"
      />
      <StateMessage
        v-else-if="status === 'error'"
        variant="error"
        compact
        title="Couldn’t load the history"
        :description="error?.message"
        retryable
        @retry="loadFirst()"
      />
      <p v-else-if="!entries.length" class="meeting-history__empty">Nothing has happened to this meeting yet.</p>
      <template v-else>
        <ol class="meeting-history__list" role="list">
          <li v-for="entry in entries" :key="entry.id" class="history-entry">
            <span class="history-entry__icon" aria-hidden="true">
              <AppIcon :name="historyIcon(entry.action)" :size="14" />
            </span>
            <div class="history-entry__body">
              <p class="history-entry__text">
                <strong>{{ actorName(entry) }}</strong>
                {{ entry.action }}
                <span class="history-entry__target">{{ entry.target }}</span>{{ detailText(entry) }}
              </p>
              <time class="history-entry__time" :datetime="entry.createdAt" :title="formatDateTime(entry.createdAt)">
                {{ formatRelativeTime(entry.createdAt) }}
              </time>
            </div>
          </li>
        </ol>
        <p v-if="moreError" class="meeting-history__error" role="alert">{{ moreError }}</p>
        <p v-if="nextCursor && fromPhone" class="meeting-history__empty">
          Earlier history isn’t saved on this phone. Connect to the server to see it.
        </p>
        <button
          v-if="nextCursor && !fromPhone"
          type="button"
          class="btn btn--ghost btn--sm meeting-history__more"
          :disabled="isLoadingMore"
          @click="loadMore"
        >
          {{ isLoadingMore ? 'Loading…' : 'Show earlier' }}
        </button>
      </template>
    </div>
  </section>
</template>

<style scoped>
.meeting-history {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
  font-size: var(--text-sm);
}

.meeting-history__title {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.meeting-history__toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  padding: 0;
  border: 0;
  background: none;
  color: inherit;
  font: inherit;
  cursor: pointer;
}

.meeting-history__toggle:hover {
  color: var(--color-primary-600);
}

.meeting-history__panel {
  display: grid;
  gap: var(--space-2);
}

.meeting-history__empty {
  color: var(--color-text-muted);
}

.meeting-history__error {
  color: var(--tone-red-fg);
}

.meeting-history__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.meeting-history__more {
  justify-self: start;
}

.history-entry {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  min-width: 0;
}

.history-entry__icon {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: var(--tone-neutral-bg);
  color: var(--tone-neutral-fg);
}

.history-entry__body {
  display: grid;
  gap: 2px;
  min-width: 0;
}

.history-entry__text {
  color: var(--color-gray-700);
  line-height: 1.45;
  overflow-wrap: anywhere;
}

.history-entry__text strong,
.history-entry__target {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.history-entry__time {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
