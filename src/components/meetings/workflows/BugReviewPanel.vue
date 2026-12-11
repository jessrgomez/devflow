<script setup>
/*
 * Bug Review section of an opened meeting: the bugs under review (the bugs linked to the meeting;
 * whoever may schedule meetings adds open ones with "Add bugs to review"), each with its own details
 * as the bug has them now, and the review's decision. Participants record decisions; someone who may
 * triage bugs approves them; "Apply to bug" then makes the proposed changes through the bug's own
 * rules and the applier's permissions. Nothing is closed or resolved from here. Filters use the bug
 * statuses and severities DevFlow has. Updates live ("meeting.workflow", links, and the bugs' own).
 *
 * Android app (Step 1A): kept on the phone; offline it's shown read-only with when it was saved on this
 * phone (a local copy, never synced back): no bugs added, no decisions proposed, approved or applied.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import LinkWorkDialog from '@/components/meetings/LinkWorkDialog.vue'
import BugDecisionForm from '@/components/meetings/workflows/BugDecisionForm.vue'
import WorkflowStats from '@/components/meetings/workflows/WorkflowStats.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import OfflineNote from '@/components/meetings/OfflineNote.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { offlineProblemOf, syncNoteOf, useMeetingsPageData, useSavedAsyncData } from '@/composables/useMeetingsPageData.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { BUG_SEVERITIES, BUG_STATUSES, getBugStatusMeta, getSeverityMeta } from '@/constants/bugMeta.js'
import { getDecisionMeta } from '@/constants/meetingTypes.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { getPriorityMeta } from '@/constants/taskMeta.js'
import { applyBugDecision, approveBugDecision, saveBugDecision } from '@/services/meetingWorkflowService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { decisionChangesText, filterReviewedBugs } from '@/utils/meetingWorkflows.js'
import { canBeGivenWork } from '@/utils/permissions.js'

const props = defineProps({
  meeting: { type: Object, required: true },
  project: { type: Object, required: true },
})

const workspace = useWorkspaceStore()
const toast = useToastStore()
const confirm = useConfirmStore()
const perms = usePermissions(computed(() => props.project))

const auth = useAuthStore()
const pageData = useMeetingsPageData()
const data = useSavedAsyncData(
  () => props.meeting.id,
  () => pageData.loadBugReview(props.meeting),
)
const review = computed(() => data.data.value)

// ---------- The phone's copy (Android app): read-only, every change flag false ----------
const OFFLINE_CHANGE = 'Adding bugs and recording, approving or applying decisions need a connection.'
const syncNote = computed(() => syncNoteOf(data.saved.value, `Offline, read-only. ${OFFLINE_CHANGE}`))
const offlineProblem = computed(() =>
  data.status.value === 'error'
    ? offlineProblemOf(data.error.value, 'This bug review hasn’t been saved on this phone yet. Open the meeting once while online.')
    : null,
)
// Back online (or offline again): read again, from the server or the phone.
watch(
  () => auth.isOffline,
  () => data.refresh(),
)
const isLoading = computed(() => data.status.value === 'idle' || data.status.value === 'loading')
const bugIds = computed(() => (review.value?.bugs ?? []).map((bug) => bug.taskId))

useLiveEvents((event) => {
  if (event.type === 'resync') data.refreshSoon()
  if ((event.type === 'meeting.workflow' || event.type === 'meeting.work_items') && event.data?.meetingId === props.meeting.id) {
    data.refreshSoon()
  }
  if ((event.type === 'bug.saved' || event.type === 'task.saved') && bugIds.value.includes(event.data?.id)) data.refreshSoon()
})

const filters = reactive({ status: '', severity: '' })
const shown = computed(() => filterReviewedBugs(review.value?.bugs ?? [], filters))
const members = computed(() => workspace.membersOf(props.project).filter(canBeGivenWork))
const nameOf = (id) => (id ? workspace.usersById[id]?.name ?? 'Someone' : 'Unassigned')
const formatDate = (iso) => (iso ? new Date(iso).toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' }) : '')
/** "Reported by Priya, Dec 4, 2026"; bugs from before reporters were kept have none. */
const reportedText = (bug) =>
  [bug.reporterId ? `Reported by ${nameOf(bug.reporterId)}` : 'Reported', formatDate(bug.reportedAt)].filter(Boolean).join(bug.reporterId ? ', ' : ' ')

const stats = computed(() => {
  const summary = review.value?.summary
  if (!summary) return []
  return [
    { label: 'Bugs reviewed', value: summary.total },
    { label: 'Critical', value: summary.critical, tone: summary.critical ? 'red' : undefined },
    { label: 'High priority', value: summary.highPriority, tone: summary.highPriority ? 'amber' : undefined },
    { label: 'Assigned', value: summary.assigned },
    { label: 'Deferred', value: summary.deferred },
    { label: 'Duplicates', value: summary.duplicates },
    { label: 'Need investigation', value: summary.needsInvestigation },
    { label: 'Pending decisions', value: summary.pending, tone: summary.pending ? 'amber' : undefined },
  ]
})

// ---------- Details and decisions ----------
const expanded = ref([])
const editing = ref('')
const busy = ref('')
const toggle = (taskId) => {
  expanded.value = expanded.value.includes(taskId) ? expanded.value.filter((id) => id !== taskId) : [...expanded.value, taskId]
}

/** Back to the bug after its form closes or an action ends: its decision button, else its title. */
async function focusBug(taskId) {
  await nextTick()
  ;(document.getElementById(`decide-${taskId}`) ?? document.getElementById(`reviewed-bug-title-${taskId}`))?.focus()
}

function closeForm(bug) {
  editing.value = ''
  focusBug(bug.taskId)
}

async function saveDecision(bug, input) {
  if (auth.isOffline) throw new Error(OFFLINE_CHANGE)
  try {
    data.data.value = await saveBugDecision(props.meeting.id, bug.taskId, input, bug.decision?.version)
    toast.success(`Recorded the decision on ${bug.key}. It’s waiting for approval.`)
    closeForm(bug)
  } catch (err) {
    if (err?.status === 409) data.refresh()
    throw err
  }
}

async function approve(bug) {
  if (auth.isOffline) return
  const ok = await confirm.ask({
    title: `Approve the decision on ${bug.key}?`,
    message: `“${getDecisionMeta(bug.decision.decision)?.label}”. ${bug.key} itself doesn’t change until the decision is applied.`,
    confirmLabel: 'Approve',
    cancelLabel: 'Not yet',
  })
  if (!ok) return
  await run(bug, () => approveBugDecision(props.meeting.id, bug.taskId, bug.decision.version), `Approved the decision on ${bug.key}.`)
}

async function apply(bug) {
  if (auth.isOffline) return
  const changes = decisionChangesText(bug.decision.changes)
  const ok = await confirm.ask({
    title: `Apply the decision to ${bug.key}?`,
    message: `This changes the bug’s ${changes}, with your own permissions, as if you edited it yourself. It’s recorded in the bug’s history.`,
    confirmLabel: 'Apply to bug',
    cancelLabel: 'Not now',
  })
  if (!ok) return
  await run(bug, () => applyBugDecision(props.meeting.id, bug.taskId), `Applied the decision to ${bug.key}.`)
}

async function run(bug, action, message) {
  busy.value = bug.taskId
  try {
    data.data.value = await action()
    toast.success(message)
  } catch (err) {
    toast.error(err.message)
    data.refresh()
  } finally {
    busy.value = ''
    focusBug(bug.taskId)
  }
}

// ---------- Adding bugs (meeting links) ----------
const picker = ref(false)
function onLinked({ count }) {
  toast.success(`Added ${count} ${count === 1 ? 'bug' : 'bugs'} to the review.`)
  data.refresh()
}
</script>

<template>
  <div class="bug-review">
    <div v-if="isLoading" class="bug-review__loading" aria-busy="true" aria-label="Loading the bug review">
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
      title="Couldn’t load the bug review"
      :description="data.error.value?.message"
      retryable
      @retry="data.reload()"
    />
    <template v-else-if="review">
      <OfflineNote v-if="syncNote" :text="syncNote" />
      <WorkflowStats :items="stats" label="Bug review summary" />

      <div class="bug-review__toolbar">
        <div class="bug-review__filters">
          <label class="visually-hidden" for="bug-review-status">Status</label>
          <select id="bug-review-status" v-model="filters.status" class="form-control">
            <option value="">All statuses</option>
            <option v-for="status in BUG_STATUSES" :key="status.key" :value="status.key">{{ status.label }}</option>
            <option value="reopened">Reopened</option>
          </select>
          <label class="visually-hidden" for="bug-review-severity">Severity</label>
          <select id="bug-review-severity" v-model="filters.severity" class="form-control">
            <option value="">All severities</option>
            <option v-for="severity in BUG_SEVERITIES" :key="severity.key" :value="severity.key">{{ severity.label }}</option>
          </select>
        </div>
        <button v-if="review.canAddBugs" type="button" class="btn btn--secondary btn--sm" @click="picker = true">
          <AppIcon name="plus" :size="14" />
          Add bugs to review
        </button>
      </div>

      <p v-if="!review.bugs.length" class="bug-review__empty">
        No bugs under review yet.
        <template v-if="review.canAddBugs">Add the bugs the team should look at.</template>
      </p>
      <p v-else-if="!shown.length" class="bug-review__empty">No bug under review matches these filters.</p>
      <p class="visually-hidden" aria-live="polite">{{ shown.length }} of {{ review.bugs.length }} bugs shown</p>

      <ul v-if="shown.length" class="bug-review__list">
        <li v-for="bug in shown" :key="bug.taskId" class="reviewed-bug">
          <div class="reviewed-bug__header">
            <p :id="`reviewed-bug-title-${bug.taskId}`" class="reviewed-bug__title" tabindex="-1">
              <TaskKeyLink :task="{ key: bug.key, type: 'bug' }" :project-key="project.key" />
              <span>{{ bug.title }}</span>
            </p>
            <button
              type="button"
              class="btn btn--ghost btn--sm"
              :aria-expanded="expanded.includes(bug.taskId)"
              :aria-controls="`reviewed-bug-${bug.taskId}`"
              @click="toggle(bug.taskId)"
            >
              <AppIcon :name="expanded.includes(bug.taskId) ? 'chevron-up' : 'chevron-down'" :size="16" />
              {{ expanded.includes(bug.taskId) ? 'Hide details' : 'Details' }}
            </button>
          </div>
          <p class="reviewed-bug__meta">
            <BaseBadge :tone="getSeverityMeta(bug.severity).tone">{{ getSeverityMeta(bug.severity).label }}</BaseBadge>
            <TaskPriority :priority="bug.priority" />
            <BaseBadge :tone="getBugStatusMeta(bug.status).tone" dot>{{ getBugStatusMeta(bug.status).label }}</BaseBadge>
            <BaseBadge v-if="bug.reopenCount" tone="orange">Reopened {{ bug.reopenCount }}×</BaseBadge>
            <BaseBadge v-if="!bug.inReview" tone="neutral">No longer in this review</BaseBadge>
            <span>Developer: {{ nameOf(bug.assigneeId) }}</span>
            <span>{{ reportedText(bug) }}</span>
          </p>

          <div v-if="expanded.includes(bug.taskId)" :id="`reviewed-bug-${bug.taskId}`" class="reviewed-bug__details">
            <p v-if="bug.description" class="reviewed-bug__text">{{ bug.description }}</p>
            <dl class="reviewed-bug__repro">
              <template v-if="bug.stepsToReproduce">
                <dt>Steps to reproduce</dt>
                <dd class="reviewed-bug__text">{{ bug.stepsToReproduce }}</dd>
              </template>
              <template v-if="bug.expectedResult">
                <dt>Expected</dt>
                <dd class="reviewed-bug__text">{{ bug.expectedResult }}</dd>
              </template>
              <template v-if="bug.actualResult">
                <dt>Actual</dt>
                <dd class="reviewed-bug__text">{{ bug.actualResult }}</dd>
              </template>
              <template v-if="bug.environment || bug.browserDevice">
                <dt>Environment</dt>
                <dd>{{ [bug.environment, bug.browserDevice].filter(Boolean).join(' · ') }}</dd>
              </template>
            </dl>
            <p v-if="!bug.stepsToReproduce && !bug.expectedResult && !bug.actualResult" class="bug-review__empty">
              No reproduction details on the bug.
            </p>
          </div>

          <div class="reviewed-bug__decision">
            <template v-if="bug.decision && editing !== bug.taskId">
              <p class="reviewed-bug__decision-line">
                <strong>Decision:</strong>
                <BaseBadge :tone="getDecisionMeta(bug.decision.decision)?.tone ?? 'neutral'">
                  {{ getDecisionMeta(bug.decision.decision)?.label }}
                </BaseBadge>
                <BaseBadge v-if="bug.decision.appliedAt" tone="teal" dot>Applied</BaseBadge>
                <BaseBadge v-else-if="bug.decision.status === 'approved'" tone="blue" dot>Approved</BaseBadge>
                <BaseBadge v-else tone="amber" dot>Waiting for approval</BaseBadge>
              </p>
              <p v-if="bug.decision.discussion" class="reviewed-bug__text">{{ bug.decision.discussion }}</p>
              <ul
                v-if="bug.decision.proposedSeverity || bug.decision.proposedPriority || bug.decision.proposedAssigneeId || bug.decision.targetDate"
                class="reviewed-bug__proposals"
                aria-label="Proposed for the bug"
              >
                <li v-if="bug.decision.proposedSeverity">Severity → {{ getSeverityMeta(bug.decision.proposedSeverity).label }}</li>
                <li v-if="bug.decision.proposedPriority">Priority → {{ getPriorityMeta(bug.decision.proposedPriority).label }}</li>
                <li v-if="bug.decision.proposedAssigneeId">Developer → {{ nameOf(bug.decision.proposedAssigneeId) }}</li>
                <li v-if="bug.decision.targetDate">Target date: {{ bug.decision.targetDate }}</li>
              </ul>
              <p v-if="bug.decision.followUp" class="reviewed-bug__text"><strong>Follow-up:</strong> {{ bug.decision.followUp }}</p>
              <p class="reviewed-bug__by">
                Proposed by {{ nameOf(bug.decision.proposedBy) }}
                <template v-if="bug.decision.approvedBy"> · approved by {{ nameOf(bug.decision.approvedBy) }}</template>
                <template v-if="bug.decision.appliedBy"> · applied by {{ nameOf(bug.decision.appliedBy) }}</template>
              </p>
            </template>
            <BugDecisionForm
              v-else-if="editing === bug.taskId"
              :bug="bug"
              :members="members"
              :can-reject="perms.canIn(PROJECT_PERMISSIONS.TRIAGE_BUGS)"
              :submit="(input) => saveDecision(bug, input)"
              @cancel="closeForm(bug)"
            />
            <p v-else class="bug-review__empty">No decision yet.</p>

            <div v-if="editing !== bug.taskId" class="reviewed-bug__actions">
              <button
                v-if="review.canPropose && bug.inReview && bug.decision?.status !== 'approved'"
                :id="`decide-${bug.taskId}`"
                type="button"
                class="btn btn--secondary btn--sm"
                @click="editing = bug.taskId"
              >
                {{ bug.decision ? 'Change decision' : 'Record decision' }}
              </button>
              <button
                v-if="review.canApprove && bug.decision?.status === 'proposed'"
                type="button"
                class="btn btn--primary btn--sm"
                :disabled="busy === bug.taskId"
                @click="approve(bug)"
              >
                Approve
              </button>
              <button
                v-if="review.canApply && bug.decision?.status === 'approved' && !bug.decision.appliedAt && bug.decision.changes.length"
                type="button"
                class="btn btn--primary btn--sm"
                :disabled="busy === bug.taskId"
                @click="apply(bug)"
              >
                Apply to bug: {{ decisionChangesText(bug.decision.changes) }}
              </button>
            </div>
          </div>
        </li>
      </ul>

      <LinkWorkDialog
        v-if="review.canAddBugs"
        :open="picker"
        mode="bugs"
        :meeting-id="meeting.id"
        :project="project"
        :linked-ids="bugIds"
        :members="workspace.membersOf(project)"
        :users-by-id="workspace.usersById"
        @linked="onLinked"
        @close="picker = false"
      />
    </template>
  </div>
</template>

<style scoped>
.bug-review {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
}

.bug-review__loading {
  display: grid;
  gap: var(--space-2);
}

.bug-review__toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.bug-review__filters {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.bug-review__filters .form-control {
  width: auto;
  min-width: 150px;
}

.bug-review__empty {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.bug-review__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.reviewed-bug {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  font-size: var(--text-sm);
}

.reviewed-bug__header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
}

.reviewed-bug__title {
  display: flex;
  flex: 1 1 220px;
  flex-wrap: wrap;
  gap: 0 var(--space-2);
  min-width: 0;
  font-weight: var(--weight-medium);
  overflow-wrap: anywhere;
}

.reviewed-bug__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  color: var(--color-text-secondary);
}

.reviewed-bug__details {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-left: 3px solid var(--color-border);
}

.reviewed-bug__repro {
  display: grid;
  grid-template-columns: minmax(110px, max-content) 1fr;
  gap: var(--space-1) var(--space-3);
  margin: 0;
}

.reviewed-bug__repro dt {
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
}

.reviewed-bug__repro dd {
  min-width: 0;
  margin: 0;
}

.reviewed-bug__text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.reviewed-bug__decision {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-border);
}

.reviewed-bug__decision-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.reviewed-bug__proposals {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-3);
  margin: 0;
  padding: 0;
  color: var(--color-text-secondary);
  list-style: none;
}

.reviewed-bug__by {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.reviewed-bug__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin-top: var(--space-1);
}

@media (max-width: 559px) {
  .reviewed-bug__repro {
    grid-template-columns: 1fr;
  }
}
</style>
