<script setup>
/*
 * The strip under a Team Chat conversation's header (a channel's or a ticket discussion's): the
 * project's next meeting ("Next: Daily standup · 9:30 AM", or "Now: ..." while it's on), who last
 * started a call and when, "Join call" / "Start call", and "Schedule meeting" for those who may
 * schedule (meetings.manage), in the same dialog as the Meetings page; from a ticket discussion the
 * title starts as the ticket's ("WEB-147: ..."). Updates live (meeting.saved, call.started) and
 * every 30 seconds. Hidden offline and without Meetings in the project.
 */
import { computed, onScopeDispose, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import CallActions from '@/components/meetings/CallActions.vue'
import MeetingFormDialog from '@/components/meetings/MeetingFormDialog.vue'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { createMeeting, fetchLatestCall, fetchProjectMeetings } from '@/services/meetingService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { isSafeMeetingLink } from '@/utils/meetingLink.js'
import {
  callStartedLabel,
  currentOrNext,
  flattenOccurrences,
  formatMeetingTime,
  isLive,
  startsIn,
  ticketMeetingTitle,
} from '@/utils/meetings.js'

const props = defineProps({
  project: { type: Object, required: true },
  /** The task when this is its ticket discussion: a meeting scheduled here is titled after it. */
  task: { type: Object, default: null },
})

const auth = useAuthStore()
const toast = useToastStore()
const workspace = useWorkspaceStore()
const perms = usePermissions(computed(() => props.project))
const visible = computed(() => !auth.isOffline && perms.canIn(PROJECT_PERMISSIONS.VIEW_MEETINGS))
const canSchedule = computed(() => perms.canIn(PROJECT_PERMISSIONS.MANAGE_MEETINGS))

const WEEK_MS = 7 * 24 * 60 * 60 * 1000
const now = ref(Date.now())
const timer = setInterval(() => (now.value = Date.now()), 30_000)
onScopeDispose(() => clearInterval(timer))

const meetings = ref([])
const latestCall = ref(null)
let loadId = 0

async function load() {
  const id = ++loadId
  if (!visible.value) {
    meetings.value = []
    latestCall.value = null
    return
  }
  const from = new Date(Date.now() - 8 * 60 * 60 * 1000) // a meeting that started earlier may still be on
  try {
    const [list, call] = await Promise.all([
      fetchProjectMeetings(props.project.id, { from, to: new Date(from.getTime() + WEEK_MS) }),
      fetchLatestCall(props.project.id),
    ])
    if (id !== loadId) return
    meetings.value = list
    latestCall.value = call
  } catch {
    // Not worth an error here: the strip just shows less. Meetings shows the error.
    if (id === loadId) meetings.value = []
  }
}

watch(() => [props.project.id, visible.value], load, { immediate: true })

useLiveEvents((event) => {
  if (event.type === 'resync') load()
  if (event.projectId !== props.project.id) return
  if (event.type === 'meeting.saved') load()
  if (event.type === 'call.started') latestCall.value = event.data
})

const next = computed(() => currentOrNext(flattenOccurrences(meetings.value), now.value))
const nextIsLive = computed(() => Boolean(next.value) && isLive(next.value, now.value))
const nextJoinUrl = computed(() => (next.value && isSafeMeetingLink(next.value.meeting.joinUrl) ? next.value.meeting.joinUrl : ''))
const callLabel = computed(() => callStartedLabel(latestCall.value, { userId: auth.user?.id, now: now.value }))
const meetingsLink = computed(() => ({
  name: 'meetings',
  params: { projectKey: props.project.key },
  query: next.value ? { meeting: next.value.meeting.id } : {},
}))

// ---------- Schedule a meeting from the chat ----------
const dialog = reactive({ open: false })
const members = computed(() => (props.project.memberIds ?? []).map((id) => workspace.usersById[id]).filter(Boolean))
const suggestedTitle = computed(() => (props.task ? ticketMeetingTitle(props.task) : ''))

/** Called by MeetingFormDialog. Throws on failure so the form can show the error. */
async function scheduleMeeting(payload) {
  const created = await createMeeting(props.project.id, payload)
  toast.success(`Scheduled “${created.title}”. The people invited were notified.`)
  load()
}
</script>

<template>
  <div v-if="visible" class="call-bar">
    <RouterLink v-if="next" :to="meetingsLink" class="call-bar__next" :class="{ 'is-live': nextIsLive }">
      <AppIcon name="calendar" :size="14" />
      <span class="call-bar__label">{{ nextIsLive ? 'Now:' : 'Next:' }}</span>
      <span class="call-bar__title">{{ next.meeting.title }}</span>
      <span class="call-bar__time">
        {{ nextIsLive ? `until ${formatMeetingTime(next.endsAt)}` : `${formatMeetingTime(next.startsAt)} · ${startsIn(next.startsAt, now)}` }}
      </span>
    </RouterLink>
    <RouterLink v-else :to="meetingsLink" class="call-bar__next call-bar__next--none">
      <AppIcon name="calendar" :size="14" />
      No meetings this week
    </RouterLink>

    <p v-if="callLabel" class="call-bar__call" title="DevFlow knows who started a call and when, not who is in it.">
      <AppIcon name="video" :size="14" />
      {{ callLabel }}
    </p>

    <div class="call-bar__actions">
      <a
        v-if="nextIsLive && nextJoinUrl && nextJoinUrl !== project.meetingUrl"
        :href="nextJoinUrl"
        target="_blank"
        rel="noopener noreferrer"
        class="btn btn--secondary btn--sm"
      >
        <AppIcon name="video" :size="16" />
        Join {{ next.meeting.title }}
      </a>
      <button
        v-if="canSchedule"
        type="button"
        class="btn btn--secondary btn--sm call-bar__schedule"
        aria-label="Schedule meeting"
        title="Schedule meeting"
        @click="dialog.open = true"
      >
        <AppIcon name="calendar" :size="16" />
        <span class="call-bar__schedule-label">Schedule meeting</span>
      </button>
      <CallActions :project="project" compact @started="latestCall = $event" />
    </div>
  </div>

  <!-- Outside the strip, so it doesn't take on the strip's smaller text. -->
  <MeetingFormDialog
    v-if="visible && canSchedule"
    :open="dialog.open"
    :project="project"
    :members="members"
    :current-user-id="auth.user?.id ?? null"
    :suggested-title="suggestedTitle"
    :submit="scheduleMeeting"
    @close="dialog.open = false"
  />
</template>

<style scoped>
.call-bar {
  display: flex;
  flex-wrap: wrap;
  flex-shrink: 0;
  align-items: center;
  gap: var(--space-2) var(--space-4);
  padding: var(--space-2) var(--space-5);
  border-bottom: 1px solid var(--color-border);
  background: var(--color-bg-subtle);
  font-size: var(--text-sm);
}

.call-bar__next {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  min-width: 0;
  color: var(--color-text-secondary);
  text-decoration: none;
}

.call-bar__next:hover .call-bar__title {
  text-decoration: underline;
}

.call-bar__next.is-live {
  color: var(--tone-teal-fg);
}

.call-bar__next--none {
  color: var(--color-text-muted);
}

.call-bar__label {
  font-weight: var(--weight-semibold);
}

.call-bar__title {
  overflow: hidden;
  color: var(--color-text);
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.call-bar__time {
  flex-shrink: 0;
  color: var(--color-text-muted);
}

.call-bar__call {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  color: var(--color-text-muted);
}

.call-bar__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-left: auto;
}

@media (max-width: 479px) {
  .call-bar {
    padding: var(--space-2) var(--space-4);
  }

  .call-bar__actions {
    margin-left: 0;
  }

  /* Just the calendar on a phone, so the three buttons fit on one line. */
  .call-bar__schedule-label {
    display: none;
  }
}
</style>
