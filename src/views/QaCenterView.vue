<script setup>
/*
 * QA Center for one project: /qa/:projectKey (/qa opens the project selected in the top bar).
 * Test cases grouped by suite with their latest result, a details panel opened
 * from the URL (?case=TC-311), and forms to write test cases and record results.
 * Filters live in the URL too (?q=&suite=&result=).
 *
 * Android app (Step 7, useLocalQa): each project's QA data is kept on the phone when it loads.
 * Offline, it comes from the phone, and results (with the bug report a failure hands off to) are
 * saved on the phone only, marked Pending sync; writing test cases waits for a connection.
 */
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import ReadOnlyNotice from '@/components/base/ReadOnlyNotice.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import StatCard from '@/components/dashboard/StatCard.vue'
import TestCaseDetailsDrawer from '@/components/qa/TestCaseDetailsDrawer.vue'
import TestCaseFilters from '@/components/qa/TestCaseFilters.vue'
import TestCaseFormDialog from '@/components/qa/TestCaseFormDialog.vue'
import TestCaseTable from '@/components/qa/TestCaseTable.vue'
import TestResultFormDialog from '@/components/qa/TestResultFormDialog.vue'
import { useLocalQa } from '@/composables/useLocalQa.js'
import { useProjectQa } from '@/composables/useProjectQa.js'
import { useTaskFilters } from '@/composables/useTaskFilters.js'
import { RESULT_FILTERS, getResultMeta } from '@/constants/qaMeta.js'
import { getStatusMeta } from '@/constants/taskMeta.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { canBeGivenWork } from '@/utils/permissions.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { QA_MESSAGES } from '@/offline/qaChanges.js'
import { formatRelativeTime } from '@/utils/dates.js'
import { computeQaSummary } from '@/utils/dashboardMetrics.js'
import {
  buildTestCaseRows,
  filterTestCaseRows,
  groupRowsBySuite,
  listSuites,
  resultsForCase,
  summarizeFailures,
  summarizeTestResults,
} from '@/utils/qaMetrics.js'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()
const toast = useToastStore()
const local = useLocalQa()

// ---------- Project (from the URL) ----------
const project = computed(() => workspace.findProjectByKey(route.params.projectKey))

// Writing test cases and recording results needs work access to the project (the API checks the same).
// Writing test cases needs qa.create and recording results qa.execute in the project: QA Engineers,
// the Team Lead and Tech Lead, members without a project role, managers and admins (the API checks the same).
const perms = usePermissions(project)
// Offline (Android app): test cases are written online only; results follow the offline rules.
const canWrite = computed(() => !local.offline.value && perms.canIn(PROJECT_PERMISSIONS.CREATE_TESTS))
const canRun = computed(() => perms.canIn(PROJECT_PERMISSIONS.RUN_QA) && !local.runDenial(project.value?.id))
const readOnlyReason = computed(() => {
  if (!project.value) return ''
  if (local.offline.value) return local.runDenial(project.value.id)
  if (canWrite.value && canRun.value) return ''
  const fallback =
    'Your project role doesn’t include QA: you can follow the tests and results here, and QA Engineers or leads run them.'
  return (
    perms.whyNot(PROJECT_PERMISSIONS.RUN_QA, fallback) || perms.whyNot(PROJECT_PERMISSIONS.CREATE_TESTS, fallback)
  )
})
// Handing a failure to someone else needs bugs.assign; without it, a new bug goes to you or nobody.
const canAssignOthers = computed(() => perms.canIn(PROJECT_PERMISSIONS.ASSIGN_BUGS))
const isWorkspaceLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const hasNoProjects = computed(() => workspace.status === 'ready' && workspace.projects.length === 0)
const projectNotFound = computed(
  () => workspace.status === 'ready' && Boolean(route.params.projectKey) && !project.value,
)

// /qa has no project in the URL yet: open the selected project's QA Center.
watch(
  () => [workspace.status, route.params.projectKey],
  () => {
    if (workspace.status !== 'ready' || route.params.projectKey || !workspace.currentProject) return
    router.replace({ name: 'qa', params: { projectKey: workspace.currentProject.key }, query: route.query })
  },
  { immediate: true },
)

// Opening a project's QA Center also makes it the selected project in the top bar.
watch(
  project,
  (current) => {
    if (!current) return
    workspace.selectProject(current.id)
    document.title = `QA Center · ${current.name} · DevFlow`
  },
  { immediate: true },
)

// ---------- Data ----------
const qa = useProjectQa(() => project.value?.id, { local })

// ---------- On this phone (Android app) ----------
const pendingResults = computed(() => (project.value ? local.pendingCount(project.value.id) : 0))
const pendingText = computed(() => (pendingResults.value === 1 ? '1 test result' : `${pendingResults.value} test results`))
const cachedAt = computed(() => (project.value ? local.cachedAt(project.value.id) : null))
const cachedAtText = computed(() => (cachedAt.value ? formatRelativeTime(cachedAt.value) : ''))
// Offline, a failure can also name a bug report saved on the phone (e.g. a retest of its test).
const resultTasks = computed(() => (local.offline.value ? qa.tasks.value : serverTasks.value))
// Back online with the result form open on a test case whose results are still on the phone.
watch(local.offline, async (isOffline) => {
  if (isOffline || !resultForm.open) return
  await nextTick()
  const denial = local.caseDenial(resultForm.caseId)
  if (denial) toast.error(denial)
})

const isLoading = computed(
  () => isWorkspaceLoading.value || qa.status.value === 'idle' || qa.status.value === 'loading',
)
const tasksById = computed(() => Object.fromEntries(qa.tasks.value.map((task) => [task.id, task])))
// The tasks the forms can name: the server's (a bug report on the phone only shows as a result's bug).
const serverTasks = computed(() => qa.tasks.value.filter((task) => !task.localDraft))
const rows = computed(() => buildTestCaseRows(qa.testCases.value, qa.results.value, tasksById.value))
const suites = computed(() => listSuites(qa.testCases.value))
const members = computed(() =>
  workspace
    .activeMembersOf(project.value)
    .filter(canBeGivenWork)
    .filter((user) => canAssignOthers.value || user.id === workspace.currentUser?.id),
)

// ---------- Filters ----------
const { filters: urlFilters, setFilter, clearFilters } = useTaskFilters(['q', 'suite', 'result'])

// A suite or result in the URL that doesn't exist is ignored.
const filters = computed(() => ({
  q: urlFilters.value.q,
  suite: suites.value.includes(urlFilters.value.suite) ? urlFilters.value.suite : '',
  result: RESULT_FILTERS.some((option) => option.key === urlFilters.value.result) ? urlFilters.value.result : '',
}))
const activeFilterCount = computed(() => Object.values(filters.value).filter(Boolean).length)
const visibleRows = computed(() => filterTestCaseRows(rows.value, filters.value))
const groups = computed(() => groupRowsBySuite(visibleRows.value))

// ---------- Summary cards ----------
const statCards = computed(() => {
  const summary = computeQaSummary(summarizeTestResults(qa.testCases.value, qa.results.value))
  const failures = summarizeFailures(rows.value)
  const failedCount = summary?.failed ?? 0
  const notRunCount = summary?.notRun ?? rows.value.length
  const failedMeta =
    [
      failures.awaitingFixCount && `${failures.awaitingFixCount} awaiting a fix`,
      failures.withoutBugCount && `${failures.withoutBugCount} not handed off`,
    ]
      .filter(Boolean)
      .join(' · ') || 'All fixes are ready for retest'

  return [
    {
      id: 'pass-rate',
      label: 'Pass rate',
      icon: 'check-circle',
      tone: 'teal',
      value: summary?.passRate != null ? `${summary.passRate}%` : '—',
      meta: summary?.executed ? `${summary.passed} of ${summary.executed} cases run passed` : 'No results yet',
      metaTone: 'neutral',
    },
    {
      id: 'failed',
      label: 'Failed',
      icon: 'x-circle',
      tone: 'red',
      value: failedCount,
      meta: failedCount ? failedMeta : 'No failing tests',
      metaTone: failures.withoutBugCount ? 'danger' : failedCount ? 'warning' : 'success',
    },
    {
      id: 'retest',
      label: 'Ready for retest',
      icon: 'refresh',
      tone: 'violet',
      value: failures.readyForRetestCount,
      meta: failures.readyForRetestCount ? 'Fixed bugs waiting for QA' : 'Nothing waiting',
      metaTone: failures.readyForRetestCount ? 'warning' : 'neutral',
    },
    {
      id: 'blocked',
      label: 'Blocked',
      icon: 'ban',
      tone: 'amber',
      value: summary?.blocked ?? 0,
      meta: `${notRunCount} not run · ${rows.value.length} cases in total`,
      metaTone: 'neutral',
    },
  ]
})

// ---------- Test case details (driven by the URL) ----------
const openCaseKey = computed(() =>
  typeof route.query.case === 'string' ? route.query.case.toUpperCase() : '',
)
const openRow = computed(() => rows.value.find((row) => row.key === openCaseKey.value) ?? null)
const openRowResults = computed(() => (openRow.value ? resultsForCase(qa.results.value, openRow.value.id) : []))

function caseLink(row) {
  return { query: { ...route.query, case: row.key } }
}

async function closeCaseDetails() {
  const closedKey = openCaseKey.value
  const query = { ...route.query }
  delete query.case
  await router.replace({ query })
  await nextTick()

  // The dialog returns focus to the link that opened it. If that row was
  // re-rendered (e.g. it moved to another suite), focus its new copy instead.
  const active = document.activeElement
  const focusWasLost =
    !active || active === document.body || Boolean(active.closest('dialog:not([open])'))
  if (focusWasLost) document.querySelector(`[data-case-key="${closedKey}"]`)?.focus()
}

const detailsFeedback = ref(null)
watch(openCaseKey, () => {
  detailsFeedback.value = null
})

/** Inside the open details panel, show the message there (a toast would be hidden behind it). */
function notify(tone, message) {
  if (openCaseKey.value) detailsFeedback.value = { tone, message }
  else toast[tone](message)
}

// ---------- Create / edit test case ----------
const caseForm = reactive({ open: false, testCase: null })

function openCreateCase() {
  caseForm.testCase = null
  caseForm.open = true
}

function openEditCase(row) {
  caseForm.testCase = qa.testCases.value.find((testCase) => testCase.id === row.id) ?? null
  caseForm.open = true
}

/** Called by TestCaseFormDialog. Throws on failure so the form can show the error. */
async function submitTestCase(values) {
  if (caseForm.testCase) {
    const saved = await qa.editTestCase(caseForm.testCase.id, values)
    notify('success', `Saved changes to ${saved.key}.`)
    return
  }
  const created = await qa.addTestCase(project.value.id, values)
  const isVisible = visibleRows.value.some((row) => row.id === created.id)
  toast.success(isVisible ? `Created ${created.key}.` : `Created ${created.key}. Clear the filters to see it.`)
}

// ---------- Record a result ----------
const resultForm = reactive({ open: false, caseId: null })
const resultFormRow = computed(() => rows.value.find((row) => row.id === resultForm.caseId) ?? null)

function openRecordResult(row) {
  // Online, a case with results still on the phone takes no new one until they're sent (Step 8).
  const denial = local.caseDenial(row.id)
  if (denial) {
    notify('error', denial)
    return
  }
  resultForm.caseId = row.id
  resultForm.open = true
}

function describeSavedResult(row, payload, { result, bugTask }, bugStatusBefore) {
  const message = `${row.key} marked as ${getResultMeta(result.status).label.toLowerCase()}.`
  if (!bugTask) return message
  if (payload.handoff?.type === 'create') return `${message} Created bug ${bugTask.key}.`
  if (payload.handoff?.type === 'link') {
    return bugTask.status !== bugStatusBefore
      ? `${message} Linked ${bugTask.key} and sent it back to ${getStatusMeta(bugTask.status).label}.`
      : `${message} Linked to ${bugTask.key}.`
  }
  if (bugTask.status !== bugStatusBefore) return `${message} ${bugTask.key} is verified.`
  return message
}

/** Called by TestResultFormDialog. Throws on failure so the form can show the error. */
async function submitResult(payload) {
  const row = resultFormRow.value
  const bugId = payload.handoff?.taskId ?? row.bugTask?.id
  const bugStatusBefore = tasksById.value[bugId]?.status
  const offline = local.offline.value
  const saved = await qa.recordResult(row.id, payload)
  if (offline) {
    const status = getResultMeta(saved.result.status).label.toLowerCase()
    const bug = saved.bugTask ? ' and a bug report' : ''
    notify('success', `Saved ${row.key} as ${status}${bug} on this phone. It hasn’t been sent to the server yet.`)
    return
  }
  notify('success', describeSavedResult(row, payload, saved, bugStatusBefore))
}
</script>

<template>
  <div class="qa-page">
    <div v-if="isWorkspaceLoading || (!route.params.projectKey && !hasNoProjects)" class="qa-page__header-skeleton" aria-label="Loading QA Center">
      <span class="skeleton" style="width: 220px; height: 30px" />
      <span class="skeleton" style="width: 320px; height: 14px" />
    </div>

    <StateMessage
      v-else-if="hasNoProjects"
      icon="folder"
      title="No projects yet"
      description="Test cases belong to a project. Create one to start writing them."
      class="qa-page__state"
    >
      <RouterLink to="/projects" class="btn btn--secondary btn--sm">Go to Projects</RouterLink>
    </StateMessage>

    <StateMessage
      v-else-if="projectNotFound"
      icon="folder"
      title="Project not found"
      :description="`There's no project with the key “${route.params.projectKey}”.`"
      class="qa-page__state"
    >
      <RouterLink to="/qa" class="btn btn--secondary btn--sm">Open the QA Center</RouterLink>
    </StateMessage>

    <template v-else-if="project">
      <PageHeader title="QA Center">
        <template #subtitle>
          <span>Test cases and results for <strong>{{ project.name }}</strong>.</span>
        </template>
        <template #actions>
          <button
            v-if="canWrite"
            type="button"
            class="btn btn--primary"
            :disabled="isLoading || qa.status.value === 'error'"
            @click="openCreateCase"
          >
            <AppIcon name="plus" :size="16" />
            New test case
          </button>
        </template>
      </PageHeader>

      <ReadOnlyNotice v-if="readOnlyReason" :message="readOnlyReason" />

      <p v-if="local.offline.value" class="local-note" role="status">
        <AppIcon name="wifi-off" :size="14" />
        <span>
          Offline mode: you are viewing the QA records saved on this phone<template v-if="cachedAtText">, last updated
            {{ cachedAtText }}</template>. Some information may be outdated. {{ QA_MESSAGES.writeOffline }}
          <template v-if="pendingResults">
            {{ pendingText }} saved here {{ pendingResults === 1 ? 'hasn’t' : 'haven’t' }} been sent to the server yet.
          </template>
        </span>
      </p>
      <p v-else-if="pendingResults" class="local-note" role="status">
        <AppIcon name="clock" :size="14" />
        <span>
          {{ pendingText }} recorded offline {{ pendingResults === 1 ? 'hasn’t' : 'haven’t' }} been sent to the server
          yet. Those test cases take no new results until they’re sent.
        </span>
      </p>

      <StateMessage
        v-if="qa.status.value === 'error'"
        variant="error"
        title="We couldn't load the QA Center"
        :description="qa.error.value?.message"
        retryable
        class="qa-page__state"
        @retry="qa.reload"
      />

      <template v-else>
        <section class="stat-grid" aria-label="Test summary">
          <StatCard v-for="card in statCards" :key="card.id" v-bind="card" :loading="isLoading" />
        </section>

        <StateMessage
          v-if="!isLoading && rows.length === 0 && local.offline.value && !cachedAt"
          icon="wifi-off"
          title="No QA records saved on this phone yet"
          description="A project's test cases and results are kept here when its QA Center is opened while online."
          class="qa-page__state"
        />

        <StateMessage
          v-else-if="!isLoading && rows.length === 0"
          icon="qa"
          title="No test cases yet"
          description="Write the first test case: the steps to run and what should happen. Then record results as you test."
          class="qa-page__state"
        >
          <button v-if="canWrite" type="button" class="btn btn--primary btn--sm" @click="openCreateCase">
            <AppIcon name="plus" :size="14" />
            Create a test case
          </button>
        </StateMessage>

        <template v-else>
          <TestCaseFilters
            :filters="filters"
            :suites="suites"
            :active-filter-count="activeFilterCount"
            :result-count="visibleRows.length"
            :total-count="rows.length"
            :disabled="isLoading"
            @change="setFilter"
            @clear="clearFilters"
          />

          <StateMessage
            v-if="!isLoading && visibleRows.length === 0"
            icon="filter"
            title="No test cases match these filters"
            description="Try a different search or clear the filters."
            class="qa-page__state"
          >
            <button type="button" class="btn btn--secondary btn--sm" @click="clearFilters">Clear filters</button>
          </StateMessage>

          <BasePanel v-else flush>
            <TestCaseTable
              :groups="groups"
              :users-by-id="workspace.usersById"
              :project-key="project.key"
              :case-link="caseLink"
              :loading="isLoading"
              :can-run="canRun"
              @run="openRecordResult"
            />
          </BasePanel>
        </template>
      </template>

      <TestCaseDetailsDrawer
        :open="Boolean(openCaseKey) && !isLoading && qa.status.value === 'success'"
        :row="openRow"
        :case-key="openCaseKey"
        :results="openRowResults"
        :project-key="project.key"
        :users-by-id="workspace.usersById"
        :tasks-by-id="tasksById"
        :feedback="detailsFeedback"
        :read-only-reason="readOnlyReason"
        :can-edit="canWrite"
        :can-run="canRun"
        @close="closeCaseDetails"
        @edit="openEditCase"
        @record="openRecordResult"
      />

      <TestCaseFormDialog
        :open="caseForm.open"
        :test-case="caseForm.testCase"
        :tasks="serverTasks"
        :suites="suites"
        :submit="submitTestCase"
        @close="caseForm.open = false"
      />

      <TestResultFormDialog
        :open="resultForm.open"
        :row="resultFormRow"
        :members="members"
        :tasks="resultTasks"
        :can-report-bugs="perms.canIn(PROJECT_PERMISSIONS.CREATE_BUGS)"
        :sees-bugs="perms.canIn(PROJECT_PERMISSIONS.VIEW_BUGS)"
        :submit="submitResult"
        @close="resultForm.open = false"
      />
    </template>
  </div>
</template>

<style scoped>
/* Layout responds to the content width (the sidebar takes space on tablet/desktop). */
.qa-page {
  container-type: inline-size;
}

.qa-page__header-skeleton {
  display: grid;
  gap: var(--space-2);
  margin-bottom: var(--space-6);
}

.qa-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.local-note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin: 0 0 var(--space-4);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.local-note :deep(svg) {
  flex-shrink: 0;
  margin-top: 3px;
}

.stat-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: var(--space-4);
  margin-bottom: var(--space-6);
}

@container (min-width: 320px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: var(--space-3);
  }
}

@container (min-width: 600px) {
  .stat-grid {
    gap: var(--space-4);
  }
}

@container (min-width: 900px) {
  .stat-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
</style>
