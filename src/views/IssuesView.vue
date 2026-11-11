<script setup>
/*
 * Issues & Bugs: the bugs of the selected project (or of every project, when chosen
 * in the scope picker), with summary cards, search, filters, sorting and pages.
 * Everything is in the URL: /issues?project=WEB&q=&status=&severity=&priority=&assignee=&sort=&page=
 * The list is filtered, sorted and paged by the API. Bugs others report or move arrive live.
 *
 * Android app (Step 6, useLocalBugs): the bugs are kept on the phone as they arrive. Offline, the
 * list comes from the phone (searched, filtered and paged there), and a bug report is saved on the
 * phone only. Bugs with changes not sent yet show "Pending sync"; online, the reports saved on the
 * phone are listed above the server's.
 */
import { computed, reactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import ReadOnlyNotice from '@/components/base/ReadOnlyNotice.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import BugFilters from '@/components/bugs/BugFilters.vue'
import BugFormDialog from '@/components/bugs/BugFormDialog.vue'
import BugList from '@/components/bugs/BugList.vue'
import StatCard from '@/components/dashboard/StatCard.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { useLocalBugs } from '@/composables/useLocalBugs.js'
import { attachFiles, createBug } from '@/services/bugService.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { useAuthStore } from '@/stores/authStore.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import {
  ALL_PROJECTS,
  countBugFilters,
  describeBugPage,
  readBugQuery,
  toBugParams,
  toBugQuery,
} from '@/utils/bugList.js'
import { toBugPayload } from '@/utils/bugValidation.js'
import { formatRelativeTime } from '@/utils/dates.js'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()
const auth = useAuthStore()
const perms = usePermissions()
const toast = useToastStore()
const local = useLocalBugs()

// ---------- Scope and filters (from the URL) ----------
const state = computed(() => readBugQuery(route.query))
const isAllProjects = computed(() => state.value.project === ALL_PROJECTS)
const project = computed(() => (isAllProjects.value ? null : workspace.findProjectByKey(state.value.project)))
const isWorkspaceLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const hasNoProjects = computed(() => workspace.status === 'ready' && workspace.projects.length === 0)
const projectNotFound = computed(
  () => workspace.status === 'ready' && Boolean(state.value.project) && !isAllProjects.value && !project.value,
)

/** Changes the list state (back to page 1 unless a page is given) and keeps it in the URL. */
function setState(changes) {
  router.replace({ query: toBugQuery({ ...state.value, page: 0, ...changes }) })
}

function clearFilters() {
  setState({ q: '', status: '', severity: '', priority: '', assignee: '' })
}

// The projects whose bugs you can see (the role permission matrix may hide Issues & Bugs in some).
const bugProjects = computed(() => workspace.projects.filter((item) => auth.canOpenModuleIn('issues', item)))

// No project in the URL: open the project selected in the top bar, or else one whose bugs you see.
watch(
  () => [workspace.status, state.value.project],
  () => {
    if (workspace.status !== 'ready' || state.value.project) return
    const target = bugProjects.value.find((item) => item.id === workspace.currentProjectId) ?? bugProjects.value[0]
    if (!target) return
    router.replace({ query: toBugQuery({ ...state.value, project: target.key }) })
  },
  { immediate: true },
)

// A project's list also makes it the selected project in the top bar.
watch(
  [project, isAllProjects],
  ([current, all]) => {
    if (current) workspace.selectProject(current.id)
    document.title = `Issues & Bugs · ${all ? 'All projects' : (current?.name ?? 'DevFlow')} · DevFlow`
  },
  { immediate: true },
)

function changeScope(event) {
  // The assignee filter belongs to the old project's people; the rest still applies.
  setState({ project: event.target.value, assignee: '' })
}

// ---------- Data ----------
const scopeId = computed(() => (isAllProjects.value ? ALL_PROJECTS : (project.value?.id ?? null)))
// Online and offline lists are different sources (the server, the phone): switching reloads.
const { data, status, error, reload, refresh, refreshSoon } = useAsyncData(
  () =>
    scopeId.value
      ? JSON.stringify({ params: toBugParams(state.value, scopeId.value), offline: local.offline.value })
      : null,
  () => local.listPage(state.value, scopeId.value),
)
const bugs = computed(() => data.value?.items ?? [])
const counts = computed(() => data.value?.counts ?? null)
const pageInfo = computed(() => describeBugPage(data.value))
const isLoading = computed(() => isWorkspaceLoading.value || status.value === 'idle' || status.value === 'loading')
const activeFilterCount = computed(() => countBugFilters(state.value))

// ---------- On this phone (Android app) ----------
// Online: the bug reports saved on the phone, not sent yet (offline they are in the list itself).
const phoneDrafts = computed(() => (local.offline.value || !scopeId.value ? [] : local.draftsIn(scopeId.value)))
const scopeProjectIds = computed(() => (isAllProjects.value ? bugProjects.value.map((item) => item.id) : [scopeId.value]))
// When the list shown was last kept whole: the oldest of its projects, or '' if one never was.
const keptAtText = computed(() => {
  const times = scopeProjectIds.value.map((id) => local.syncedAt.value[id])
  if (!times.length || times.some((time) => !time)) return ''
  return formatRelativeTime(times.reduce((oldest, time) => (time < oldest ? time : oldest)))
})
const pendingText = computed(() => {
  const count = local.pendingCount.value
  return count === 1 ? '1 change to bugs' : `${count} changes to bugs`
})

// A page that emptied (its last bugs moved out of the filter) shows the last page that still has some.
watch(data, (page) => {
  if (page && page.items.length === 0 && page.page > 0 && page.totalPages > 0) setState({ page: page.totalPages - 1 })
})

// Bugs reported, edited or moved by anyone (including from the board or the QA Center).
useLiveEvents((event) => {
  if (event.type === 'resync') refresh()
  else if (event.type === 'bug.saved' || (event.type === 'task.saved' && event.data?.type === 'bug')) {
    if (isAllProjects.value || event.projectId === project.value?.id) refreshSoon()
  }
})

const people = computed(() => (project.value ? workspace.membersOf(project.value) : workspace.people))

const statCards = computed(() => {
  const value = (key) => counts.value?.[key] ?? 0
  const scopeLabel = isAllProjects.value ? 'in all projects' : 'in this project'
  return [
    { id: 'total', label: 'Total bugs', icon: 'bug', tone: 'blue', value: value('total'), meta: `Reported ${scopeLabel}` },
    { id: 'open', label: 'Open', icon: 'flag', tone: 'red', value: value('open'), meta: 'Open or triaged, not started' },
    {
      id: 'in-progress',
      label: 'In progress',
      icon: 'play',
      tone: 'amber',
      value: value('inProgress'),
      meta: 'Being fixed or tested',
    },
    {
      id: 'resolved',
      label: 'Resolved',
      icon: 'check-circle',
      tone: 'teal',
      value: value('resolved'),
      meta: 'Verified or closed',
    },
  ]
})

// ---------- Reporting a bug ----------
const workableProjects = computed(() =>
  workspace.projects.filter((item) => perms.canIn(PROJECT_PERMISSIONS.CREATE_BUGS, item)),
)
const canReport = computed(() => workableProjects.value.length > 0)
const readOnlyReason = computed(() => {
  if (isWorkspaceLoading.value || canReport.value) return ''
  if (workspace.projects.some((item) => perms.canWorkIn(item))) {
    return 'Reporting bugs is turned off for you in your projects. Ask a Project Manager or Team Lead if you need it.'
  }
  return auth.whyReadOnly()
})
const bugForm = reactive({ open: false })

/** Called by BugFormDialog. Throws on failure so the form can show the error. */
async function submitBug({ projectId, values, files }) {
  if (local.offline.value) {
    // The form keeps files back offline; saved on the phone only.
    if (files.length) throw new Error('Reconnect to upload attachments.')
    await local.reportBug(projectId, values)
    toast.success('Saved your bug report on this phone. It hasn’t been sent to the server yet.')
    refresh()
    return
  }
  const created = await createBug(projectId, toBugPayload(values))
  if (files.length) {
    try {
      await attachFiles(created.key, files)
    } catch (err) {
      toast.error(`Reported ${created.key}, but the files weren’t attached: ${err.message} Add them on the bug’s page.`)
      refresh()
      return
    }
  }
  toast.success(`Reported ${created.key}.`)
  refresh()
}
</script>

<template>
  <div class="issues-page">
    <div v-if="isWorkspaceLoading" class="issues-page__header-skeleton" aria-label="Loading Issues & Bugs">
      <span class="skeleton" style="width: 220px; height: 30px" />
      <span class="skeleton" style="width: 320px; height: 14px" />
    </div>

    <StateMessage
      v-else-if="hasNoProjects"
      icon="folder"
      title="No projects yet"
      description="Bugs belong to a project. Create one to start tracking bugs."
      class="issues-page__state"
    >
      <RouterLink to="/projects" class="btn btn--secondary btn--sm">Go to Projects</RouterLink>
    </StateMessage>

    <StateMessage
      v-else-if="projectNotFound"
      icon="folder"
      title="Project not found"
      :description="`There's no project with the key “${state.project}”.`"
      class="issues-page__state"
    >
      <RouterLink :to="{ name: 'issues' }" class="btn btn--secondary btn--sm">Open Issues & Bugs</RouterLink>
    </StateMessage>

    <template v-else>
      <PageHeader title="Issues & Bugs">
        <template #subtitle>
          <span v-if="isAllProjects">Bugs in <strong>all projects</strong>.</span>
          <span v-else-if="project">Bugs in <strong>{{ project.name }}</strong>.</span>
        </template>
        <template #actions>
          <label class="issues-page__scope">
            <span class="visually-hidden">Show bugs from</span>
            <select class="form-control" :value="state.project" @change="changeScope">
              <option v-for="item in bugProjects" :key="item.id" :value="item.key">
                {{ item.name }} ({{ item.key }})
              </option>
              <option :value="ALL_PROJECTS">All projects</option>
            </select>
          </label>
          <button
            v-if="canReport"
            type="button"
            class="btn btn--primary"
            :disabled="isLoading"
            @click="bugForm.open = true"
          >
            <AppIcon name="plus" :size="16" />
            Report bug
          </button>
        </template>
      </PageHeader>

      <ReadOnlyNotice v-if="readOnlyReason" :message="readOnlyReason" />

      <p v-if="local.offline.value" class="local-note" role="status">
        <AppIcon name="wifi-off" :size="14" />
        <span>
          Offline mode: you are viewing the issues and bug reports saved on this phone<template v-if="keptAtText">,
            last updated {{ keptAtText }}</template>. They may be out of date.
          <template v-if="local.pendingCount.value">
            {{ pendingText }} saved here {{ local.pendingCount.value === 1 ? 'hasn’t' : 'haven’t' }} been sent to the server yet.
          </template>
        </span>
      </p>
      <p v-else-if="local.pendingCount.value" class="local-note" role="status">
        <AppIcon name="clock" :size="14" />
        <span>
          {{ pendingText }} made offline {{ local.pendingCount.value === 1 ? 'hasn’t' : 'haven’t' }} been sent to the
          server yet. Those bugs can’t be changed until they’re sent.
        </span>
      </p>

      <BasePanel v-if="phoneDrafts.length" title="Saved on this phone" flush class="issues-page__drafts">
        <BugList
          :bugs="phoneDrafts"
          :users-by-id="workspace.usersById"
          :projects-by-id="workspace.projectsById"
          :show-project="isAllProjects"
        />
      </BasePanel>

      <StateMessage
        v-if="status === 'error'"
        variant="error"
        title="We couldn't load the bugs"
        :description="error?.message"
        retryable
        class="issues-page__state"
        @retry="reload"
      />

      <template v-else>
        <section class="stat-grid" aria-label="Bug summary">
          <StatCard v-for="card in statCards" :key="card.id" v-bind="card" :loading="isLoading && !counts" />
        </section>

        <StateMessage
          v-if="!isLoading && counts?.total === 0 && local.offline.value && !keptAtText"
          icon="wifi-off"
          title="No bugs saved on this phone yet"
          description="Bugs are kept here when you open Issues & Bugs while online. You can still report a bug: it’s saved on this phone."
          class="issues-page__state"
        >
          <button v-if="canReport" type="button" class="btn btn--primary btn--sm" @click="bugForm.open = true">
            <AppIcon name="plus" :size="14" />
            Report a bug
          </button>
        </StateMessage>

        <StateMessage
          v-else-if="!isLoading && counts?.total === 0"
          icon="bug"
          title="No bugs reported yet"
          :description="
            isAllProjects
              ? 'No project has any bugs. When someone finds one, report it here.'
              : 'Nothing has been reported in this project. When you find a bug, report it here.'
          "
          class="issues-page__state"
        >
          <button v-if="canReport" type="button" class="btn btn--primary btn--sm" @click="bugForm.open = true">
            <AppIcon name="plus" :size="14" />
            Report a bug
          </button>
        </StateMessage>

        <template v-else>
          <BugFilters
            :filters="state"
            :people="people"
            :active-filter-count="activeFilterCount"
            :disabled="isWorkspaceLoading"
            @change="setState"
            @clear="clearFilters"
          />

          <StateMessage
            v-if="!isLoading && bugs.length === 0"
            icon="filter"
            title="No bugs match these filters"
            description="Try a different search or clear the filters."
            class="issues-page__state"
          >
            <button type="button" class="btn btn--secondary btn--sm" @click="clearFilters">Clear filters</button>
          </StateMessage>

          <BasePanel v-else flush>
            <BugList
              :bugs="bugs"
              :users-by-id="workspace.usersById"
              :projects-by-id="workspace.projectsById"
              :show-project="isAllProjects"
              :loading="isLoading && !data"
            />
          </BasePanel>

          <nav v-if="pageInfo && status === 'success'" class="issues-page__pages" aria-label="Pages">
            <p class="issues-page__page-info" aria-live="polite">
              {{ pageInfo.first }}–{{ pageInfo.last }} of {{ pageInfo.total }} bugs
            </p>
            <div v-if="pageInfo.totalPages > 1" class="issues-page__page-buttons">
              <button
                type="button"
                class="btn btn--secondary btn--sm"
                :disabled="pageInfo.page === 0"
                @click="setState({ page: pageInfo.page - 1 })"
              >
                Previous
              </button>
              <span class="issues-page__page-number">Page {{ pageInfo.page + 1 }} of {{ pageInfo.totalPages }}</span>
              <button
                type="button"
                class="btn btn--secondary btn--sm"
                :disabled="pageInfo.page >= pageInfo.totalPages - 1"
                @click="setState({ page: pageInfo.page + 1 })"
              >
                Next
              </button>
            </div>
          </nav>
        </template>
      </template>

      <BugFormDialog
        :open="bugForm.open"
        :projects="workableProjects"
        :default-project-id="project && perms.canIn(PROJECT_PERMISSIONS.CREATE_BUGS, project) ? project.id : null"
        :users-by-id="workspace.usersById"
        :submit="submitBug"
        :fetch-tasks="local.relatedTasks"
        @close="bugForm.open = false"
      />
    </template>
  </div>
</template>

<style scoped>
/* Layout responds to the content width (the sidebar takes space on tablet/desktop). */
.issues-page {
  container-type: inline-size;
}

.issues-page__header-skeleton {
  display: grid;
  gap: var(--space-2);
  margin-bottom: var(--space-6);
}

.issues-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.issues-page__drafts {
  margin-bottom: var(--space-6);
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

.issues-page__scope .form-control {
  min-width: 200px;
}

.stat-grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: var(--space-4);
  margin-bottom: var(--space-6);
}

.issues-page__pages {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-top: var(--space-4);
}

.issues-page__page-info,
.issues-page__page-number {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.issues-page__page-buttons {
  display: flex;
  align-items: center;
  gap: var(--space-2);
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
