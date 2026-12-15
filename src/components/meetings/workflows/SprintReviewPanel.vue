<script setup>
/*
 * Sprint Review section of an opened meeting: its sprint reviewed from the real records. The sprint's
 * work is exactly the tasks in that sprint (nothing else of the project); progress counts their own
 * statuses; QA counts the QA Center's test cases linked to those tasks by their newest result (the
 * pass rate is of executed tests only); blockers bring together blocked tasks (an unresolved standup
 * blocker), open bugs, overdue work and failing tests. Bugs and QA are left out for people who don't
 * see them (the API decides). Release readiness: ReleaseReadinessPanel. Nothing here changes a task.
 *
 * Android app (Step 1A): kept on the phone; offline it's shown read-only with when it was saved on this
 * phone (a local copy, never synced back): no assessment recorded or approved.
 */
import { computed, watch } from 'vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import ProgressBar from '@/components/base/ProgressBar.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ReleaseReadinessPanel from '@/components/meetings/workflows/ReleaseReadinessPanel.vue'
import WorkflowStats from '@/components/meetings/workflows/WorkflowStats.vue'
import TaskDueDate from '@/components/tasks/TaskDueDate.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData, useSavedAsyncData } from '@/composables/useMeetingsPageData.js'
import { getBugStatusMeta, getSeverityMeta } from '@/constants/bugMeta.js'
import { getResultMeta } from '@/constants/qaMeta.js'
import { approveAssessment, recordAssessment } from '@/services/meetingWorkflowService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatStandupDay, passRateText, sprintPercent } from '@/utils/meetingWorkflows.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
})

const workspace = useWorkspaceStore()
const toast = useToastStore()

const auth = useAuthStore()
const pageData = useMeetingsPageData()
const data = useSavedAsyncData(
  () => `${props.meeting.id}|${props.meeting.sprintId}`,
  () => pageData.loadSprintReview(props.meeting),
)
const review = computed(() => data.data.value)

// ---------- The phone's copy (Android app): read-only, every change flag false ----------
const OFFLINE_CHANGE = 'Recording and approving an assessment need a connection.'
const syncNote = computed(() => syncNoteOf(data.saved.value, `Offline, read-only. ${OFFLINE_CHANGE}`))
const offlineProblem = computed(() =>
  data.status.value === 'error'
    ? offlineProblemOf(data.error.value, 'This sprint review hasn’t been saved on this phone yet. Open the meeting once while online.')
    : null,
)
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => data.refresh(),
)
const isLoading = computed(() => data.status.value === 'idle' || data.status.value === 'loading')

// Its facts change with any of the project's tasks, bugs, tests or standups: one refresh per burst.
useLiveEvents((event) => {
  if (event.projectId && event.projectId !== props.project.id) return
  if (event.type === 'resync') data.refreshSoon()
  if (event.type === 'meeting.workflow' && (event.data?.meetingId === props.meeting.id || event.data?.part === 'standup')) {
    data.refreshSoon()
  }
  if (['task.saved', 'bug.saved', 'testResult.saved', 'testCase.saved'].includes(event.type)) data.refreshSoon()
})

const percent = computed(() => sprintPercent(review.value?.progress))
const nameOf = (id) => (id ? workspace.usersById[id]?.name ?? 'Someone' : 'Unassigned')
const person = (id) => (id ? workspace.usersById[id] ?? null : null)
const completedText = (iso) =>
  iso ? `Completed ${new Date(iso).toLocaleDateString(undefined, { month: 'short', day: 'numeric' })}` : 'Completion date not recorded'

const progressStats = computed(() => {
  const progress = review.value?.progress
  if (!progress) return []
  return [
    { label: 'Planned tasks', value: progress.total },
    { label: 'Completed', value: progress.done, tone: 'teal' },
    { label: 'In progress', value: progress.inProgress },
    { label: 'Pending', value: progress.pending },
    { label: 'Blocked', value: progress.blocked, tone: progress.blocked ? 'red' : undefined },
  ]
})

const qaStats = computed(() => {
  const qa = review.value?.qa
  if (!qa) return []
  const items = [
    { label: 'Test cases', value: qa.testCases },
    { label: 'Executed', value: qa.executed },
    { label: 'Not executed', value: qa.notExecuted, tone: qa.notExecuted ? 'amber' : undefined },
    { label: 'Passed', value: qa.passed, tone: 'teal' },
    { label: 'Failed', value: qa.failed, tone: qa.failed ? 'red' : undefined },
    { label: 'Blocked', value: qa.blocked, tone: qa.blocked ? 'amber' : undefined },
  ]
  if (qa.defects != null) {
    items.push({ label: 'Defects found', value: qa.defects })
    items.push({ label: 'Reopened defects', value: qa.reopenedDefects, tone: qa.reopenedDefects ? 'red' : undefined })
  }
  return items
})

async function record(input) {
  if (auth.isOffline) throw new Error(OFFLINE_CHANGE)
  data.data.value = await recordAssessment(props.meeting.id, input)
  toast.success('Recorded the release readiness assessment.')
}

async function approve(assessment, notes) {
  if (auth.isOffline) throw new Error(OFFLINE_CHANGE)
  try {
    data.data.value = await approveAssessment(props.meeting.id, assessment.id, notes)
    toast.success('Approved the assessment. No release or deployment was changed.')
  } catch (err) {
    if (err?.status === 409) data.refresh()
    throw err
  }
}
</script>

<template>
  <div class="sprint-review">
    <div v-if="isLoading" class="sprint-review__loading" aria-busy="true" aria-label="Loading the sprint review">
      <span v-for="n in 2" :key="n" class="skeleton" style="height: 56px; border-radius: 8px" />
    </div>
    <StateMessage
      v-else-if="offlineProblem"
      compact
      :icon="offlineProblem.icon"
      :title="offlineProblem.title"
      :description="offlineProblem.description"
    />
    <StateMessage
      v-else-if="data.status.value === 'error'"
      variant="error"
      compact
      title="Couldn’t load the sprint review"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />
    <template v-else-if="review">
      <OfflineNote v-if="syncNote" :text="syncNote" />
      <div class="sprint-review__sprint">
        <p class="sprint-review__name">
          <strong>{{ review.sprint.name }}</strong>
          <span>{{ formatStandupDay(review.sprint.startDate) }} to {{ formatStandupDay(review.sprint.endDate) }}</span>
          <BaseBadge v-if="review.sprint.ended" tone="neutral">Ended</BaseBadge>
          <BaseBadge v-else tone="blue" dot>Running</BaseBadge>
        </p>
        <p v-if="review.sprint.goal" class="sprint-review__goal">Goal: {{ review.sprint.goal }}</p>
      </div>

      <section class="sprint-review__part" aria-labelledby="sprint-progress-title">
        <h4 id="sprint-progress-title" class="sprint-review__subtitle">Sprint progress</h4>
        <template v-if="review.progress.total">
          <ProgressBar :value="percent" :label="`${review.sprint.name}: tasks completed`" />
          <p class="sprint-review__line">
            {{ review.progress.done }} of {{ review.progress.total }} tasks completed ({{ percent }}%)
          </p>
        </template>
        <p v-else class="sprint-review__empty">No tasks in {{ review.sprint.name }}.</p>
        <WorkflowStats :items="progressStats" label="Sprint task counts" />
        <p class="sprint-review__note">
          Counted: the tasks in {{ review.sprint.name }}, by their own status. Blocked: an open standup blocker on it.
          DevFlow has no cancelled status.
          <template v-if="review.bugsHidden"> Bugs are left out: you don’t see Issues &amp; Bugs.</template>
        </p>
      </section>

      <section class="sprint-review__part" aria-labelledby="sprint-done-title">
        <h4 id="sprint-done-title" class="sprint-review__subtitle">Completed ({{ review.completed.length }})</h4>
        <p v-if="!review.completed.length" class="sprint-review__empty">Nothing completed yet.</p>
        <ul v-else class="sprint-review__rows">
          <li v-for="task in review.completed" :key="task.taskId" class="sprint-row">
            <TaskKeyLink :task="{ key: task.key, type: task.type }" :project-key="project.key" />
            <span class="sprint-row__title">{{ task.title }}</span>
            <span class="sprint-row__person">
              <BaseAvatar :user="person(task.assigneeId)" :size="18" decorative />
              {{ nameOf(task.assigneeId) }}
            </span>
            <span class="sprint-row__muted">{{ completedText(task.completedAt) }}</span>
          </li>
        </ul>
      </section>

      <section class="sprint-review__part" aria-labelledby="sprint-pending-title">
        <h4 id="sprint-pending-title" class="sprint-review__subtitle">Pending ({{ review.pending.length }})</h4>
        <p v-if="!review.pending.length" class="sprint-review__empty">Nothing pending.</p>
        <ul v-else class="sprint-review__rows">
          <li v-for="task in review.pending" :key="task.taskId" class="sprint-row">
            <TaskKeyLink :task="{ key: task.key, type: task.type }" :project-key="project.key" />
            <span class="sprint-row__title">{{ task.title }}</span>
            <BaseBadge v-if="task.type === 'bug' && task.bugStatus" :tone="getBugStatusMeta(task.bugStatus).tone" dot>
              {{ getBugStatusMeta(task.bugStatus).label }}
            </BaseBadge>
            <TaskStatusBadge v-else :status="task.status" />
            <span class="sprint-row__person">
              <BaseAvatar :user="person(task.assigneeId)" :size="18" decorative />
              {{ nameOf(task.assigneeId) }}
            </span>
            <TaskDueDate v-if="task.dueDate" :due-date="task.dueDate" />
            <BaseBadge v-if="task.blocked" tone="red">Blocked</BaseBadge>
            <span v-if="task.delayReason" class="sprint-row__reason">Reason: {{ task.delayReason }}</span>
          </li>
        </ul>
      </section>

      <section class="sprint-review__part" aria-labelledby="sprint-qa-title">
        <h4 id="sprint-qa-title" class="sprint-review__subtitle">QA results</h4>
        <p v-if="review.qaHidden" class="sprint-review__empty">You don’t see the QA Center in this project.</p>
        <template v-else-if="review.qa">
          <p v-if="!review.qa.testCases" class="sprint-review__empty">No test cases are linked to this sprint’s tasks.</p>
          <template v-else>
            <p class="sprint-review__line"><strong>Pass rate:</strong> {{ passRateText(review.qa) }}</p>
            <WorkflowStats :items="qaStats" label="QA counts" />
            <p class="sprint-review__note">
              From the QA Center: the test cases linked to the sprint’s tasks, by their newest result. Tests not run
              never count towards the pass rate.
            </p>
          </template>
        </template>
      </section>

      <section class="sprint-review__part" aria-labelledby="sprint-blockers-title">
        <h4 id="sprint-blockers-title" class="sprint-review__subtitle">Blockers and risks</h4>
        <p
          v-if="
            !review.blockers.blockedTasks.length &&
              !review.blockers.outstandingBugs.length &&
              !review.blockers.delayed.length &&
              !review.blockers.qaFailures.length
          "
          class="sprint-review__empty"
        >
          No blocked tasks, open bugs, overdue work or failing tests.
        </p>
        <div v-else class="sprint-review__risks">
          <div v-if="review.blockers.blockedTasks.length">
            <h5 class="sprint-review__risk-title">Blocked tasks</h5>
            <ul class="sprint-review__chips">
              <li v-for="task in review.blockers.blockedTasks" :key="task.taskId">
                <TaskKeyLink :task="{ key: task.key, type: task.type }" :project-key="project.key" />
                {{ task.title }}
              </li>
            </ul>
          </div>
          <div v-if="review.blockers.outstandingBugs.length">
            <h5 class="sprint-review__risk-title">Outstanding bugs</h5>
            <ul class="sprint-review__chips">
              <li v-for="bug in review.blockers.outstandingBugs" :key="bug.taskId">
                <TaskKeyLink :task="{ key: bug.key, type: 'bug' }" :project-key="project.key" />
                <BaseBadge :tone="getSeverityMeta(bug.severity).tone">{{ getSeverityMeta(bug.severity).label }}</BaseBadge>
                {{ bug.title }}
              </li>
            </ul>
          </div>
          <div v-if="review.blockers.delayed.length">
            <h5 class="sprint-review__risk-title">
              {{ review.sprint.ended ? 'Unfinished after the sprint' : 'Overdue' }}
            </h5>
            <ul class="sprint-review__chips">
              <li v-for="task in review.blockers.delayed" :key="task.taskId">
                <TaskKeyLink :task="{ key: task.key, type: task.type }" :project-key="project.key" />
                {{ task.title }}
              </li>
            </ul>
          </div>
          <div v-if="review.blockers.qaFailures.length">
            <h5 class="sprint-review__risk-title">Unresolved QA failures</h5>
            <ul class="sprint-review__chips">
              <li v-for="failure in review.blockers.qaFailures" :key="failure.testCaseId">
                <RouterLink :to="{ name: 'qa', params: { projectKey: project.key }, query: { case: failure.caseKey } }">
                  {{ failure.caseKey }}
                </RouterLink>
                <BaseBadge :tone="getResultMeta(failure.status).tone">{{ getResultMeta(failure.status).label }}</BaseBadge>
                {{ failure.title }}
                <span v-if="failure.taskKey" class="sprint-row__muted">({{ failure.taskKey }})</span>
              </li>
            </ul>
          </div>
        </div>
        <p class="sprint-review__note">Record discussion and follow-up actions in the release readiness notes, or link the follow-up tasks below.</p>
      </section>

      <ReleaseReadinessPanel
        :assessments="review.assessments"
        :can-assess="review.canAssess"
        :can-approve="review.canApprove"
        :users-by-id="workspace.usersById"
        :record="record"
        :approve="approve"
      />
    </template>
  </div>
</template>

<style scoped>
.sprint-review {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  font-size: var(--text-sm);
}

.sprint-review__loading {
  display: grid;
  gap: var(--space-2);
}

.sprint-review__name {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.sprint-review__goal,
.sprint-review__line {
  color: var(--color-text-secondary);
}

.sprint-review__part {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.sprint-review__subtitle {
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.sprint-review__empty,
.sprint-review__note {
  color: var(--color-text-muted);
}

.sprint-review__note {
  font-size: var(--text-xs);
}

.sprint-review__rows {
  display: grid;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}

.sprint-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.sprint-row__title {
  flex: 1 1 200px;
  min-width: 0;
  overflow-wrap: anywhere;
}

.sprint-row__person {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--color-text-secondary);
}

.sprint-row__muted {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.sprint-row__reason {
  flex-basis: 100%;
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  overflow-wrap: anywhere;
}

.sprint-review__risks {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: var(--space-3);
}

.sprint-review__risk-title {
  margin-bottom: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  text-transform: uppercase;
  letter-spacing: 0.02em;
}

.sprint-review__chips {
  display: grid;
  gap: 4px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.sprint-review__chips li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
  overflow-wrap: anywhere;
}
</style>
