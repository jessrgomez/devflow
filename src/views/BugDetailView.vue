<script setup>
/*
 * One bug: /issues/:bugKey (e.g. /issues/WEB-145). Its details, reproduction,
 * attachments and QA evidence, comments, history and QA results, with the
 * workflow steps the signed-in user can take now (the API lists them and checks
 * them again when one is taken). Changes by others arrive live.
 *
 * Android app (Step 6, useLocalBugs): each bug opened online is kept on the phone. Offline, it opens
 * from the phone; edits and the steps allowed offline (triage, start work, send to QA) are saved on
 * the phone only, marked Pending sync, and the comments, history, QA results and files wait for a
 * connection. A bug report saved offline (DRAFT-…) opens from the phone too. Online, a bug with
 * changes not sent yet can't be changed until they're sent (Step 8).
 */
import { computed, reactive, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import SyncBadge from '@/components/base/SyncBadge.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import ReadOnlyNotice from '@/components/base/ReadOnlyNotice.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import BugAttachments from '@/components/bugs/BugAttachments.vue'
import BugComments from '@/components/bugs/BugComments.vue'
import BugFormDialog from '@/components/bugs/BugFormDialog.vue'
import BugHistory from '@/components/bugs/BugHistory.vue'
import BugQaResults from '@/components/bugs/BugQaResults.vue'
import BugTransitionDialog from '@/components/bugs/BugTransitionDialog.vue'
import TaskPriority from '@/components/tasks/TaskPriority.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { DRAFT_KEY, useLocalBugs } from '@/composables/useLocalBugs.js'
import {
  BUG_ACTIONS,
  BUG_STATUSES,
  getBugStatusMeta,
  getEnvironmentMeta,
  getSeverityMeta,
} from '@/constants/bugMeta.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { getStatusMeta, getTypeMeta } from '@/constants/taskMeta.js'
import { BUG_MESSAGES } from '@/offline/bugChanges.js'
import {
  attachFiles,
  fetchBugHistory,
  fetchBugTestResults,
  transitionBug,
  updateBug,
} from '@/services/bugService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { changedBugFields } from '@/utils/bugValidation.js'
import { formatDateTime } from '@/utils/dates.js'
import RelatedMeetings from '@/components/meetings/RelatedMeetings.vue'
import { IS_DEMO } from '@/demo/demoMode.js'

const route = useRoute()
const workspace = useWorkspaceStore()
const auth = useAuthStore()
const toast = useToastStore()
const local = useLocalBugs()

const bugKey = computed(() => String(route.params.bugKey ?? '').toUpperCase())

// ---------- Data ----------
// From the server, or from the phone (offline, or a report saved on it).
const { data: bug, status, error, reload, refresh, refreshSoon } = useAsyncData(bugKey, (key) => local.loadBug(key))
// Going offline or back online: loaded again in the background, so the page (and a dialog with
// what was typed in it) stays open meanwhile.
watch(local.offline, () => refresh())
// What only the server has (history, QA results, comments, files): not offline, nor for a report
// saved on the phone (before it loads: a key like one, in the app).
const onServer = computed(() => {
  if (local.offline.value) return false
  if (bug.value) return !bug.value.localDraft
  return !(local.enabled && DRAFT_KEY.test(bugKey.value))
})
const history = useAsyncData(() => (onServer.value ? bugKey.value : null), fetchBugHistory)
// The QA Center's runs of this fix: only for those who can see the QA Center in this project.
const seesQa = computed(() => onServer.value && Boolean(bug.value) && auth.canIn(bug.value.projectId, 'qa.view'))
const qaRuns = useAsyncData(() => (seesQa.value ? bug.value.id : null), fetchBugTestResults)

const isLoading = computed(() => status.value === 'idle' || status.value === 'loading')
// A bug in a project you're not on reads as not found, like every other page of such a project.
const isNotFound = computed(() => status.value === 'error' && [403, 404].includes(error.value?.status))
const project = computed(() => (bug.value ? workspace.projectsById[bug.value.projectId] : null))

watch(
  bug,
  (current) => {
    if (current) document.title = `${current.localDraft ? 'Draft' : current.key} ${current.title} · Issues & Bugs · DevFlow`
  },
  { immediate: true },
)

/** After a change: the bug as the API returned it, then its history. */
function showSaved(saved) {
  bug.value = saved
  history.refresh()
}

useLiveEvents((event) => {
  if (!bug.value) return
  if (event.type === 'resync') {
    refresh()
    history.refresh()
    qaRuns.refresh()
    return
  }
  const isThisBug =
    (event.type === 'bug.saved' || event.type === 'task.saved') && event.data?.id === bug.value.id
  if (isThisBug) {
    refreshSoon()
    history.refreshSoon()
  } else if (event.type === 'testResult.saved' && event.data?.bugTaskId === bug.value.id) {
    qaRuns.refreshSoon()
  }
})

// ---------- Permissions (from the API: what this person can do now) ----------
const perms = usePermissions(project)
const canWork = perms.canWork
// Android app: locked online while changes wait to be sent; offline, the offline rules.
const localDenial = computed(() => local.editDenial(bug.value))
const readOnlyReason = computed(() => {
  if (!bug.value) return ''
  if (!canWork.value) return perms.readOnlyReason.value
  if (localDenial.value || local.offline.value) return localDenial.value
  const cantEdit = perms.whyNot(PROJECT_PERMISSIONS.UPDATE_BUGS)
  if (cantEdit) return cantEdit
  if (!bug.value.canEdit) return `${bug.value.key} is closed. Reopen it to change it or add files.`
  return ''
})
const canComment = computed(() => perms.canIn(PROJECT_PERMISSIONS.CHAT))
const canEditNow = computed(() => Boolean(bug.value) && !localDenial.value && (local.offline.value || bug.value.canEdit))
/** The steps offered: the API's list online; offline, the ones the offline rules allow. */
const actionKeys = computed(() => {
  if (!bug.value) return []
  if (local.offline.value) return local.steps(bug.value)
  return localDenial.value ? [] : bug.value.availableActions
})
const availableActions = computed(() => BUG_ACTIONS.filter((action) => actionKeys.value.includes(action.key)))

/** The step that moves a bug forward from each status. */
const NEXT_STEP = {
  open: 'triage',
  triaged: 'start',
  in_progress: 'submit_for_qa',
  ready_for_qa: 'start_qa',
  qa_testing: 'pass_qa',
  verified: 'close',
}

/**
 * Who the bug is waiting for, shown when this person can't take its next step themselves
 * (other steps, like Fail QA, may still be offered). Mirrors the rules in BugWorkflow.java.
 */
const waitingFor = computed(() => {
  const current = bug.value
  if (!current || !canWork.value) return ''
  if (current.localDraft) return BUG_MESSAGES.draftSteps
  if (!local.offline.value && localDenial.value) return '' // the notice above says why
  const next = NEXT_STEP[current.status]
  if (next && actionKeys.value.includes(next)) return ''
  if (local.offline.value && ['start_qa', 'pass_qa', 'close'].includes(next)) return BUG_MESSAGES.actionNeedsServer
  const name = (id) => workspace.usersById[id]?.name
  const canAssign = perms.canIn(PROJECT_PERMISSIONS.ASSIGN_BUGS)
  return {
    open: 'Waiting for the Project Manager, Team Lead or Tech Lead to triage it.',
    triaged: current.assigneeId
      ? `Waiting for ${name(current.assigneeId) ?? 'the assignee'} to start work.`
      : local.offline.value
        ? 'Someone has to be assigned before work starts: assigning needs a connection.'
        : canAssign
          ? 'Assign someone (Edit) so work can start.'
          : 'Waiting for the Project Manager or a lead to assign it.',
    in_progress: `Being fixed by ${name(current.assigneeId) ?? 'the assignee'}.`,
    ready_for_qa: 'Waiting for a QA Engineer, Team Lead or Tech Lead who didn’t work on the fix to test it.',
    qa_testing: `Being tested by ${name(current.qaTesterId) ?? 'QA'}. Only a QA Engineer, Team Lead or Tech Lead who didn’t work on the fix can verify it.`,
    verified: 'Waiting for the reporter, the Project Manager, Team Lead or Tech Lead to close it.',
    closed: 'This bug is closed.',
  }[current.status]
})

// ---------- Workflow steps ----------
const step = reactive({ open: false, action: '' })

function openStep(action) {
  step.action = action
  step.open = true
}

async function takeStep(note) {
  if (local.offline.value) {
    bug.value = await local.takeStep(bug.value, step.action, note)
    toast.success(
      `Saved on this phone: ${bug.value.key} is ${getBugStatusMeta(bug.value.status).label.toLowerCase()} here. It hasn’t been sent to the server yet.`,
    )
    return
  }
  await local.assertEditable(bug.value)
  try {
    const saved = await transitionBug(bug.value.key, { action: step.action, expectedStatus: bug.value.status, note })
    showSaved(saved)
    toast.success(`${saved.key} is now ${getBugStatusMeta(saved.status).label.toLowerCase()}.`)
  } catch (err) {
    // Someone moved it meanwhile: show them the bug as it is now.
    if (err?.status === 409) refresh()
    throw err
  }
}

// ---------- Editing and files ----------
const editForm = reactive({ open: false })

async function saveEdit({ values }) {
  if (local.offline.value) {
    const saved = await local.editBug(bug.value, values)
    if (!saved) return
    bug.value = saved
    const name = saved.localDraft ? 'your bug report' : saved.key
    toast.success(
      saved.revertedLocally
        ? `${saved.key} is back as it is on the server: nothing to send.`
        : `Saved the changes to ${name} on this phone. They haven’t been sent to the server yet.`,
    )
    return
  }
  await local.assertEditable(bug.value)
  const changes = changedBugFields(bug.value, values)
  if (Object.keys(changes).length === 0) return
  const saved = await updateBug(bug.value.key, changes)
  showSaved(saved)
  toast.success(`Saved changes to ${saved.key}.`)
}

async function upload(files) {
  if (local.offline.value) throw new Error(BUG_MESSAGES.attachmentsOffline)
  await local.assertEditable(bug.value)
  const saved = await attachFiles(bug.value.key, files)
  showSaved(saved)
  toast.success(files.length === 1 ? `Attached ${files[0].name}.` : `Attached ${files.length} files.`)
}

// ---------- Display ----------
const statusIndex = computed(() => BUG_STATUSES.findIndex((item) => item.key === bug.value?.status))
const person = (id) => workspace.usersById[id] ?? null
// Offline: a bug only listed (never opened online) has no description or steps on the phone.
const summaryOnly = computed(() => local.offline.value && !local.hasDetails(bug.value))
const detailsAsOf = computed(() =>
  local.offline.value && local.detailsOutdated(bug.value) ? formatDateTime(bug.value.detailUpdatedAt) : '',
)
const notKept = 'Not saved on this phone. Open this bug once while online to keep its details.'
const qaEvidence = computed(() =>
  (qaRuns.data.value ?? []).flatMap((run) => run.result.evidence ?? []).filter((item) => item.type === 'file'),
)
</script>

<template>
  <div class="bug-page">
    <RouterLink
      :to="{ name: 'issues', query: project ? { project: project.key } : {} }"
      class="bug-page__back"
    >
      <AppIcon name="arrow-left" :size="14" />
      Issues & Bugs
    </RouterLink>

    <div v-if="isLoading" class="bug-page__skeleton" aria-label="Loading bug">
      <span class="skeleton" style="width: 120px; height: 14px" />
      <span class="skeleton" style="width: min(480px, 100%); height: 30px" />
      <span class="skeleton" style="height: 160px" />
    </div>

    <StateMessage
      v-else-if="isNotFound"
      icon="bug"
      title="Bug not found"
      :description="
        error?.offline
          ? error.message
          : `There's no bug with the ID “${bugKey}” in your projects. It may be a task, belong to a project you're not on, or the ID may be mistyped.`
      "
      class="bug-page__state"
    >
      <RouterLink :to="{ name: 'issues' }" class="btn btn--secondary btn--sm">Back to Issues & Bugs</RouterLink>
    </StateMessage>

    <StateMessage
      v-else-if="status === 'error'"
      variant="error"
      title="We couldn't load this bug"
      :description="error?.message"
      retryable
      class="bug-page__state"
      @retry="reload"
    />

    <template v-else-if="bug">
      <header class="bug-header">
        <div class="bug-header__text">
          <p class="bug-header__eyebrow">
            <span class="task-key">{{ bug.localDraft ? 'Draft' : bug.key }}</span>
            <span v-if="project">· {{ project.name }}</span>
          </p>
          <h1 class="bug-header__title">{{ bug.title }}</h1>
          <div class="bug-header__badges">
            <BaseBadge :tone="getBugStatusMeta(bug.status).tone" dot>{{ getBugStatusMeta(bug.status).label }}</BaseBadge>
            <BaseBadge :tone="getSeverityMeta(bug.severity).tone">{{ getSeverityMeta(bug.severity).label }} severity</BaseBadge>
            <TaskPriority :priority="bug.priority" />
            <BaseBadge v-if="bug.reopenCount" tone="orange" icon="refresh">
              Reopened {{ bug.reopenCount === 1 ? 'once' : `${bug.reopenCount} times` }}
            </BaseBadge>
          </div>
        </div>
        <div class="bug-header__actions">
          <button
            v-for="action in availableActions"
            :key="action.key"
            type="button"
            class="btn"
            :class="action.primary ? 'btn--primary' : 'btn--secondary'"
            @click="openStep(action.key)"
          >
            <AppIcon :name="action.icon" :size="16" />
            {{ action.label }}
          </button>
          <button v-if="canEditNow" type="button" class="btn btn--secondary" @click="editForm.open = true">
            <AppIcon name="pencil" :size="16" />
            Edit
          </button>
        </div>
      </header>

      <p v-if="bug.pendingSync" class="form-alert form-alert--info bug-page__pending" role="status">
        <AppIcon name="clock" :size="16" />
        <span v-if="bug.localDraft">
          <strong>Saved on this phone.</strong> This bug report hasn’t been sent to the server yet, so it has no ID.
        </span>
        <span v-else>Changes to this bug are saved on this device and haven’t been sent to the server yet.</span>
        <SyncBadge :entity-id="bug.id" pending />
      </p>
      <p v-if="detailsAsOf" class="bug-page__waiting" role="note">
        <AppIcon name="clock" :size="14" />
        The description, steps and results are as of {{ detailsAsOf }}; the rest is more recent.
      </p>

      <ReadOnlyNotice v-if="readOnlyReason" :message="readOnlyReason" />

      <ol role="list" class="bug-progress" aria-label="Workflow">
        <li
          v-for="(item, index) in BUG_STATUSES"
          :key="item.key"
          class="bug-progress__step"
          :class="{ 'is-done': index < statusIndex, 'is-current': index === statusIndex }"
          :aria-current="index === statusIndex ? 'step' : undefined"
        >
          {{ item.label }}
        </li>
      </ol>
      <p v-if="waitingFor" class="bug-page__waiting" role="note">
        <AppIcon name="clock" :size="14" />
        {{ waitingFor }}
      </p>

      <div class="bug-layout">
        <div class="bug-layout__main">
          <BasePanel title="Description">
            <p v-if="summaryOnly" class="bug-text bug-text--empty">{{ notKept }}</p>
            <p v-else-if="bug.description" class="bug-text">{{ bug.description }}</p>
            <p v-else class="bug-text bug-text--empty">No description.</p>
          </BasePanel>

          <BasePanel v-if="summaryOnly" title="Steps to reproduce">
            <p class="bug-text bug-text--empty">{{ notKept }}</p>
          </BasePanel>
          <BasePanel v-else title="Steps to reproduce">
            <p v-if="bug.stepsToReproduce" class="bug-text">{{ bug.stepsToReproduce }}</p>
            <p v-else class="bug-text bug-text--empty">Not written yet.</p>
            <div class="bug-results">
              <section class="bug-results__item bug-results__item--expected">
                <h3 class="bug-results__title">Expected result</h3>
                <p class="bug-text" :class="{ 'bug-text--empty': !bug.expectedResult }">
                  {{ bug.expectedResult || 'Not written yet.' }}
                </p>
              </section>
              <section class="bug-results__item bug-results__item--actual">
                <h3 class="bug-results__title">Actual result</h3>
                <p class="bug-text" :class="{ 'bug-text--empty': !bug.actualResult }">
                  {{ bug.actualResult || 'Not written yet.' }}
                </p>
              </section>
            </div>
          </BasePanel>

          <BasePanel title="Attachments & evidence">
            <p v-if="bug.localDraft" class="bug-text bug-text--empty">
              Files can be added once this report is on the server. {{ BUG_MESSAGES.attachmentsOffline }}
            </p>
            <p v-else-if="summaryOnly" class="bug-text bug-text--empty">
              {{ notKept }} {{ BUG_MESSAGES.attachmentsOffline }}
            </p>
            <BugAttachments
              v-else
              :attachments="bug.attachments ?? []"
              :users-by-id="workspace.usersById"
              :can-add="canEditNow && onServer"
              :read-only-reason="local.offline.value ? BUG_MESSAGES.attachmentsOffline : readOnlyReason"
              :upload="upload"
            />
            <p v-if="qaEvidence.length" class="bug-page__evidence-note">
              {{ qaEvidence.length }} more {{ qaEvidence.length === 1 ? 'file is' : 'files are' }} attached to the
              QA results below.
            </p>
          </BasePanel>

          <BasePanel v-if="auth.canIn(bug.projectId, 'chat.view') && !onServer" title="Comments">
            <p class="bug-text bug-text--empty">
              {{ bug.localDraft ? 'Comments open once this report is on the server.' : 'Comments need a connection.' }}
            </p>
          </BasePanel>
          <BasePanel v-else-if="auth.canIn(bug.projectId, 'chat.view')" title="Comments">
            <BugComments
              :bug="bug"
              :project-key="project?.key ?? ''"
              :members="workspace.membersOf(project)"
              :users-by-id="workspace.usersById"
              :current-user-id="auth.user?.id"
              :can-comment="canComment"
              :read-only-reason="perms.whyNot(PROJECT_PERMISSIONS.CHAT)"
            />
          </BasePanel>

          <BasePanel v-if="!onServer" title="History">
            <p class="bug-text bug-text--empty">
              {{ bug.localDraft ? 'The history starts once this report is on the server.' : 'The history needs a connection.' }}
            </p>
          </BasePanel>
          <BasePanel v-else title="History">
            <BugHistory
              :events="history.data.value ?? []"
              :users-by-id="workspace.usersById"
              :status="history.status.value === 'idle' ? 'loading' : history.status.value"
              :error-message="history.error.value?.message"
              @retry="history.reload"
            />
          </BasePanel>
        </div>

        <aside class="bug-layout__side">
          <BasePanel title="Details">
            <dl class="bug-details">
              <div>
                <dt>Assignee</dt>
                <dd class="bug-details__person">
                  <BaseAvatar :user="person(bug.assigneeId)" :size="22" decorative />
                  {{ person(bug.assigneeId)?.name ?? 'Unassigned' }}
                </dd>
              </div>
              <div>
                <dt>Reporter</dt>
                <dd class="bug-details__person">
                  <BaseAvatar :user="person(bug.reporterId)" :size="22" decorative />
                  {{ person(bug.reporterId)?.name ?? 'Unknown' }}
                </dd>
              </div>
              <div v-if="bug.qaTesterId">
                <dt>QA tester</dt>
                <dd class="bug-details__person">
                  <BaseAvatar :user="person(bug.qaTesterId)" :size="22" decorative />
                  {{ person(bug.qaTesterId)?.name ?? 'Unknown' }}
                </dd>
              </div>
              <div>
                <dt>Environment</dt>
                <dd>{{ bug.environment ? getEnvironmentMeta(bug.environment).label : 'Not specified' }}</dd>
              </div>
              <div>
                <dt>Browser / device</dt>
                <dd>{{ bug.browserDevice || 'Not specified' }}</dd>
              </div>
              <div>
                <dt>Related task</dt>
                <dd>
                  <span v-if="bug.relatedTask && (bug.relatedTask.localDraft || !onServer)">
                    <span class="task-key">{{ bug.relatedTask.localDraft ? 'Draft' : bug.relatedTask.key }}</span>
                    {{ bug.relatedTask.title }}
                  </span>
                  <RouterLink
                    v-else-if="bug.relatedTask && project"
                    :to="{ name: 'project-board', params: { projectKey: project.key }, query: { task: bug.relatedTask.key } }"
                    class="task-link"
                  >
                    <span class="task-key">{{ bug.relatedTask.key }}</span> {{ bug.relatedTask.title }}
                  </RouterLink>
                  <span v-if="bug.relatedTask" class="bug-details__sub">
                    {{ getTypeMeta(bug.relatedTask.type).label }} · {{ getStatusMeta(bug.relatedTask.status).label }}
                  </span>
                  <template v-else-if="summaryOnly">Not saved on this phone</template>
                  <template v-else>None</template>
                </dd>
              </div>
              <div>
                <dt>On the board</dt>
                <dd>
                  <RouterLink
                    v-if="project && onServer"
                    :to="{ name: 'project-board', params: { projectKey: project.key }, query: { task: bug.key } }"
                    class="task-link"
                  >
                    {{ getStatusMeta(bug.boardStatus).label }}
                  </RouterLink>
                  <template v-else>{{ getStatusMeta(bug.boardStatus).label }}</template>
                </dd>
              </div>
              <div>
                <dt>Reported</dt>
                <dd>{{ formatDateTime(bug.createdAt) }}</dd>
              </div>
              <div>
                <dt>{{ bug.localDraft ? 'Saved on this phone' : 'Last updated' }}</dt>
                <dd>{{ formatDateTime(bug.updatedAt) }}</dd>
              </div>
              <div v-if="bug.closedAt">
                <dt>Closed</dt>
                <dd>{{ formatDateTime(bug.closedAt) }}</dd>
              </div>
            </dl>
          </BasePanel>

          <BasePanel v-if="seesQa" title="QA verification">
            <BugQaResults
              :runs="qaRuns.data.value ?? []"
              :users-by-id="workspace.usersById"
              :project-key="project?.key ?? ''"
              :status="qaRuns.status.value === 'idle' ? 'loading' : qaRuns.status.value"
              :error-message="qaRuns.error.value?.message"
              @retry="qaRuns.reload"
            />
          </BasePanel>

          <BasePanel v-if="onServer && !IS_DEMO && project && auth.canIn(bug.projectId, 'meetings.view')" title="Related meetings">
            <RelatedMeetings :task-id="bug.id" :project-key="project.key" />
          </BasePanel>
        </aside>
      </div>

      <BugTransitionDialog
        :open="step.open"
        :action="step.action"
        :bug-key="bug.key"
        :submit="takeStep"
        @close="step.open = false"
      />

      <BugFormDialog
        :open="editForm.open"
        :bug="bug"
        :projects="workspace.projects"
        :users-by-id="workspace.usersById"
        :submit="saveEdit"
        :fetch-tasks="local.relatedTasks"
        @close="editForm.open = false"
      />
    </template>
  </div>
</template>

<style scoped>
.bug-page {
  container-type: inline-size;
}

.bug-page__back {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  margin-bottom: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  text-decoration: none;
}

.bug-page__back:hover {
  color: var(--color-link);
}

.bug-page__pending {
  margin-bottom: var(--space-4);
}

.bug-page__skeleton {
  display: grid;
  gap: var(--space-3);
}

.bug-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.bug-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}

.bug-header__text {
  display: grid;
  gap: var(--space-2);
  min-width: 0;
}

.bug-header__eyebrow {
  display: flex;
  gap: var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.bug-header__title {
  color: var(--color-text);
  font-size: var(--text-2xl);
  font-weight: var(--weight-bold);
  letter-spacing: -0.02em;
  overflow-wrap: anywhere;
}

.bug-header__badges,
.bug-header__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.bug-progress {
  display: flex;
  overflow-x: auto;
  gap: var(--space-1);
  margin-bottom: var(--space-2);
  padding-bottom: var(--space-1);
}

.bug-progress__step {
  flex: 1 0 auto;
  padding: var(--space-1) var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--color-gray-100);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  text-align: center;
  white-space: nowrap;
}

.bug-progress__step.is-done {
  background: var(--color-primary-50);
  color: var(--color-primary-600);
}

.bug-progress__step.is-current {
  background: var(--color-primary-600);
  color: #fff;
}

.bug-page__waiting {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-4);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.bug-layout,
.bug-layout__main,
.bug-layout__side {
  display: grid;
  gap: var(--space-4);
  align-content: start;
  min-width: 0;
}

.bug-text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.bug-text--empty {
  color: var(--color-text-muted);
}

.bug-results {
  display: grid;
  gap: var(--space-3);
  margin-top: var(--space-4);
}

.bug-results__item {
  padding: var(--space-3);
  border-left: 3px solid var(--color-border);
  border-radius: var(--radius-sm);
  background: var(--color-gray-50, var(--color-bg-app));
}

.bug-results__item--expected {
  border-left-color: var(--tone-teal-fg, var(--color-teal-700));
}

.bug-results__item--actual {
  border-left-color: var(--tone-red-fg);
}

.bug-results__title {
  margin-bottom: var(--space-1);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.bug-page__evidence-note {
  margin-top: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.bug-details {
  display: grid;
  gap: var(--space-3);
}

.bug-details dt {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.bug-details dd {
  margin: 0;
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.bug-details__person {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.bug-details__sub {
  display: block;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

@container (min-width: 640px) {
  .bug-results {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .bug-header__title {
    font-size: var(--text-3xl);
  }
}

@container (min-width: 960px) {
  .bug-layout {
    grid-template-columns: minmax(0, 2fr) minmax(280px, 1fr);
    align-items: start;
  }
}
</style>
