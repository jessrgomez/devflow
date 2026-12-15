<script setup>
/*
 * Daily Standup section of an opened meeting: one standup day at a time (its latest up to today, or
 * an earlier one of its last 14). The organizer's summary (counts from the updates themselves),
 * your own update, everyone's updates and the blockers. Participants, the organizer and whoever may
 * schedule meetings see the updates; everyone else who sees Meetings gets the counts only (the API
 * decides). Updates live ("meeting.workflow" for this meeting, and the tasks it names).
 *
 * Android app (Step 1A): each standup day opened is kept on the phone; offline it's shown read-only with
 * when it was saved on this phone (a local copy, never synced back). Nothing can be posted, and
 * blockers can't be reported or resolved.
 */
import { computed, ref, watch } from 'vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import StandupBlockerList from '@/components/meetings/workflows/StandupBlockerList.vue'
import StandupUpdateForm from '@/components/meetings/workflows/StandupUpdateForm.vue'
import WorkflowStats from '@/components/meetings/workflows/WorkflowStats.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData, useSavedAsyncData } from '@/composables/useMeetingsPageData.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { addStandupBlocker, saveMyStandupUpdate, updateStandupBlocker } from '@/services/meetingWorkflowService.js'
import { fetchProjectTasks } from '@/services/taskService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatStandupDay, myUpdate, standupTaskOptions } from '@/utils/meetingWorkflows.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
})

const auth = useAuthStore()
const workspace = useWorkspaceStore()
const toast = useToastStore()
const perms = usePermissions(computed(() => props.project))
const userId = computed(() => auth.user?.id ?? null)

/** '' = the standup's latest day up to today. */
const day = ref('')
const pageData = useMeetingsPageData()
const data = useSavedAsyncData(
  () => `${props.meeting.id}|${day.value}`,
  (key) => pageData.loadStandup(props.meeting, key.slice(key.lastIndexOf('|') + 1)),
)
const standup = computed(() => data.data.value)
const isLoading = computed(() => data.status.value === 'idle' || data.status.value === 'loading')
const mine = computed(() => myUpdate(standup.value, userId.value))

// The project's tasks for the pickers, loaded once the user may post.
const tasksData = useAsyncData(
  () => (standup.value?.canSubmit && !auth.isOffline ? props.project.id : null),
  (projectId) => fetchProjectTasks(projectId),
)
const taskOptions = computed(() => standupTaskOptions(tasksData.data.value ?? [], userId.value))
const members = computed(() => workspace.membersOf(props.project))
const nameOf = (id) => workspace.usersById[id]?.name ?? 'Someone'

const namedTaskIds = computed(() => {
  const ids = new Set()
  for (const update of standup.value?.updates ?? []) {
    for (const task of [...update.completedTasks, ...update.todayTasks]) ids.add(task.taskId)
  }
  return ids
})

useLiveEvents((event) => {
  if (event.type === 'resync') data.refreshSoon()
  if (event.type === 'meeting.workflow' && event.data?.meetingId === props.meeting.id) data.refreshSoon()
  if ((event.type === 'task.saved' || event.type === 'bug.saved') && namedTaskIds.value.has(event.data?.id)) {
    data.refreshSoon()
  }
})

const stats = computed(() => {
  const summary = standup.value?.summary
  if (!summary) return []
  return [
    { label: 'Participants', value: summary.participants },
    { label: 'Submitted', value: summary.submitted, tone: summary.submitted ? 'teal' : undefined },
    { label: 'Pending', value: summary.pending, tone: summary.pending ? 'amber' : undefined },
    { label: 'Completed tasks', value: summary.completedTasks },
    { label: 'Planned for today', value: summary.plannedTasks },
    { label: 'Active blockers', value: summary.activeBlockers, tone: summary.activeBlockers ? 'red' : undefined },
    { label: 'Need help', value: summary.needHelp, tone: summary.needHelp ? 'amber' : undefined },
  ]
})

/** Everyone in the day, with their update (or none yet). */
const people = computed(() => {
  const updates = new Map((standup.value?.updates ?? []).map((update) => [update.userId, update]))
  return (standup.value?.participantIds ?? []).map((id) => ({ id, user: workspace.usersById[id] ?? null, update: updates.get(id) }))
})

// ---------- The phone's copy (Android app) ----------
const OFFLINE_CHANGE = 'Standup updates and blockers need a connection.'
/** Reporting and resolving blockers need the server: never offline. */
const canManageBlockers = computed(() => perms.canIn(PROJECT_PERMISSIONS.MANAGE_MEETINGS) && !auth.isOffline)
const canParticipate = computed(() => perms.canIn(PROJECT_PERMISSIONS.PARTICIPATE_MEETINGS) && !auth.isOffline)
const syncNote = computed(() =>
  syncNoteOf(data.saved.value, `Offline, read-only. ${OFFLINE_CHANGE}`),
)
const offlineProblem = computed(() =>
  data.status.value === 'error'
    ? offlineProblemOf(data.error.value, 'This standup day hasn’t been saved on this phone yet. Open it once while online.')
    : null,
)
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => data.refresh(),
)

async function saveMine(input) {
  if (auth.isOffline) throw new Error(OFFLINE_CHANGE)
  const isNew = !mine.value
  try {
    data.data.value = await saveMyStandupUpdate(props.meeting.id, standup.value.date, input, mine.value?.version)
    toast.success(isNew ? 'Posted your standup update.' : 'Saved your standup update.')
  } catch (err) {
    if (err?.status === 409) data.refresh()
    throw err
  }
}

async function reportBlocker(input) {
  if (auth.isOffline) throw new Error(OFFLINE_CHANGE)
  data.data.value = await addStandupBlocker(props.meeting.id, standup.value.date, input)
  toast.success(input.responsibleId ? 'Reported the blocker. Who can unblock it was told.' : 'Reported the blocker.')
}

async function changeBlocker(blocker, changes) {
  if (auth.isOffline) throw new Error(OFFLINE_CHANGE)
  try {
    await updateStandupBlocker(blocker.id, changes, blocker.version)
    toast.success(changes.resolved ? 'Marked the blocker resolved.' : 'Reopened the blocker.')
  } catch (err) {
    toast.error(err.message)
    throw err
  } finally {
    data.refresh()
  }
}

const notSubmittingReason = computed(() => {
  if (!standup.value || standup.value.canSubmit) return ''
  if (auth.isOffline) return `Offline: ${OFFLINE_CHANGE.charAt(0).toLowerCase()}${OFFLINE_CHANGE.slice(1)}`
  if (props.meeting.cancelledAt) return 'This standup was cancelled, so nothing more can be posted.'
  if (!standup.value.days.includes(standup.value.date)) return `Updates open on the standup’s first day, ${formatStandupDay(standup.value.date)}.`
  if (!perms.canIn(PROJECT_PERMISSIONS.PARTICIPATE_MEETINGS)) return 'Your roles in this project don’t let you post standup updates.'
  return 'Only the people invited to this standup post updates in it.'
})
</script>

<template>
  <div class="standup">
    <div v-if="isLoading" class="standup__loading" aria-busy="true" aria-label="Loading the standup">
      <span v-for="n in 2" :key="n" class="skeleton" style="height: 56px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="offlineProblem"
      compact
      :icon="offlineProblem.icon"
      :title="offlineProblem.title"
      :description="offlineProblem.description"
    >
      <button v-if="day" type="button" class="btn btn--secondary btn--sm" @click="day = ''">Back to the latest day</button>
    </StateMessage>
    <StateMessage
      v-else-if="data.status.value === 'error'"
      variant="error"
      compact
      title="Couldn’t load the standup"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />
    <template v-else-if="standup">
      <OfflineNote v-if="syncNote" :text="syncNote" />
      <div class="standup__day">
        <label v-if="standup.days.length" for="standup-day" class="standup__day-label">Standup day</label>
        <span v-else class="standup__day-label">Standup day</span>
        <select
          v-if="standup.days.length"
          id="standup-day"
          class="form-control standup__day-select"
          :value="standup.date"
          @change="day = $event.target.value"
        >
          <option v-for="option in standup.days" :key="option" :value="option">
            {{ formatStandupDay(option) }}{{ option === standup.days[0] ? ' (latest)' : '' }}
          </option>
        </select>
        <span v-else>{{ formatStandupDay(standup.date) }} (its first day)</span>
      </div>

      <WorkflowStats :items="stats" :label="`Standup summary for ${formatStandupDay(standup.date)}`" />

      <StandupUpdateForm
        v-if="standup.canSubmit"
        :update="mine"
        :day="standup.date"
        :tasks="taskOptions"
        :user-id="userId"
        :submit="saveMine"
      />
      <p v-else class="standup__note">{{ notSubmittingReason }}</p>

      <template v-if="standup.canSeeAll">
        <section class="standup__team" aria-labelledby="standup-team-title">
          <h4 id="standup-team-title" class="standup__subtitle">Team updates</h4>
          <ul class="standup__people">
            <li v-for="person in people" :key="person.id" class="standup-person">
              <div class="standup-person__header">
                <BaseAvatar :user="person.user" :size="22" decorative />
                <strong>{{ person.user?.name ?? 'Someone' }}</strong>
                <BaseBadge v-if="person.update" tone="teal" dot>Submitted</BaseBadge>
                <BaseBadge v-else tone="neutral">Pending</BaseBadge>
                <BaseBadge v-if="person.update?.needsHelp" tone="amber">Needs help</BaseBadge>
              </div>
              <dl v-if="person.update" class="standup-person__update">
                <template v-if="person.update.yesterday || person.update.completedTasks.length">
                  <dt>Yesterday</dt>
                  <dd>
                    <p v-if="person.update.yesterday" class="standup-person__text">{{ person.update.yesterday }}</p>
                    <ul v-if="person.update.completedTasks.length" class="standup-person__tasks" aria-label="Completed tasks">
                      <li v-for="task in person.update.completedTasks" :key="task.taskId">
                        <TaskKeyLink :task="{ key: task.key, type: task.type }" :project-key="project.key" />
                        <span>{{ task.title }}</span>
                        <TaskStatusBadge :status="task.status" />
                      </li>
                    </ul>
                  </dd>
                </template>
                <template v-if="person.update.today || person.update.todayTasks.length">
                  <dt>Today</dt>
                  <dd>
                    <p v-if="person.update.today" class="standup-person__text">{{ person.update.today }}</p>
                    <ul v-if="person.update.todayTasks.length" class="standup-person__tasks" aria-label="Planned tasks">
                      <li v-for="task in person.update.todayTasks" :key="task.taskId">
                        <TaskKeyLink :task="{ key: task.key, type: task.type }" :project-key="project.key" />
                        <span>{{ task.title }}</span>
                        <TaskStatusBadge :status="task.status" />
                      </li>
                    </ul>
                  </dd>
                </template>
                <template v-if="person.update.notes">
                  <dt>Dependencies and notes</dt>
                  <dd class="standup-person__text">{{ person.update.notes }}</dd>
                </template>
              </dl>
            </li>
          </ul>
        </section>

        <StandupBlockerList
          :blockers="standup.blockers"
          :day="standup.date"
          :can-report="standup.canSubmit"
          :can-manage="canManageBlockers"
          :can-participate="canParticipate"
          :open="!meeting.cancelledAt"
          :tasks="taskOptions"
          :members="members"
          :users-by-id="workspace.usersById"
          :user-id="userId"
          :project-key="project.key"
          :report="reportBlocker"
          :change="changeBlocker"
        />
      </template>
      <template v-else>
        <p class="standup__note">
          Only the people invited to this standup, its organizer ({{ nameOf(meeting.createdBy) }}) and people who may
          schedule meetings see the updates and blockers.
        </p>
        <StandupBlockerList
          v-if="standup.blockers.length"
          :blockers="standup.blockers"
          :day="standup.date"
          :can-report="false"
          :can-manage="canManageBlockers"
          :can-participate="canParticipate"
          :open="!meeting.cancelledAt"
          :tasks="taskOptions"
          :members="members"
          :users-by-id="workspace.usersById"
          :user-id="userId"
          :project-key="project.key"
          :report="reportBlocker"
          :change="changeBlocker"
        />
      </template>
    </template>
  </div>
</template>

<style scoped>
.standup {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
}

.standup__loading {
  display: grid;
  gap: var(--space-2);
}

.standup__day {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.standup__day-label {
  font-weight: var(--weight-medium);
}

.standup__day-select {
  width: auto;
  min-width: 180px;
}

.standup__note {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.standup__subtitle {
  margin-bottom: var(--space-2);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.standup__people {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.standup-person {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  font-size: var(--text-sm);
}

.standup-person__header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.standup-person__update {
  display: grid;
  grid-template-columns: minmax(90px, max-content) 1fr;
  gap: var(--space-1) var(--space-3);
  margin: 0;
}

.standup-person__update dt {
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
}

.standup-person__update dd {
  min-width: 0;
  margin: 0;
}

.standup-person__text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.standup-person__tasks {
  display: grid;
  gap: 4px;
  margin: 4px 0 0;
  padding: 0;
  list-style: none;
}

.standup-person__tasks li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
}

@media (max-width: 559px) {
  .standup-person__update {
    grid-template-columns: 1fr;
  }
}
</style>
