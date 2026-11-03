<script setup>
/*
 * Releases for one project: /releases/:projectKey (/releases opens the project
 * selected in the top bar), the open release from the URL (?release=2.14.0).
 * Left: the releases, upcoming first. Right: the open release's readiness,
 * tasks (with their pull requests and commits), deployments and release notes.
 * Managers and admins create releases and record deployments; anyone who can
 * work in the project plans tasks into planned releases. Everything updates live.
 */
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import ReadOnlyNotice from '@/components/base/ReadOnlyNotice.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import AddTasksDialog from '@/components/releases/AddTasksDialog.vue'
import DeploymentFormDialog from '@/components/releases/DeploymentFormDialog.vue'
import DeploymentHistory from '@/components/releases/DeploymentHistory.vue'
import ReleaseFormDialog from '@/components/releases/ReleaseFormDialog.vue'
import ReleaseList from '@/components/releases/ReleaseList.vue'
import ReleaseNotes from '@/components/releases/ReleaseNotes.vue'
import ReleaseReadiness from '@/components/releases/ReleaseReadiness.vue'
import ReleaseTaskList from '@/components/releases/ReleaseTaskList.vue'
import { useProjectReleases } from '@/composables/useProjectReleases.js'
import { getReleaseStatusMeta } from '@/constants/releaseMeta.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { formatDateTime, formatShortDate } from '@/utils/dates.js'
import {
  deploymentsOf,
  releaseLabel,
  releaseNotes,
  releaseProgress,
  releaseReadiness,
  sortReleases,
  tasksInRelease,
} from '@/utils/releaseMetrics.js'
import { normalizeVersion } from '@/utils/releaseValidation.js'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()
const toast = useToastStore()
const auth = useAuthStore()

// ---------- Project (from the URL) ----------
const project = computed(() => workspace.findProjectByKey(route.params.projectKey))
const isWorkspaceLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const hasNoProjects = computed(() => workspace.status === 'ready' && workspace.projects.length === 0)
const projectNotFound = computed(
  () => workspace.status === 'ready' && Boolean(route.params.projectKey) && !project.value,
)

// The API checks the same: managers and admins manage releases, members plan their project's tasks.
// Planning releases: the project's Project Manager or Tech Lead, managers and admins (releases.manage).
// Recording deployments: the Tech Lead, managers and admins (releases.deploy).
const canManage = computed(() => auth.canIn(project.value, PROJECT_PERMISSIONS.MANAGE_RELEASES))
const canDeploy = computed(() => auth.canIn(project.value, PROJECT_PERMISSIONS.DEPLOY))
const canWork = computed(() => auth.canWorkIn(project.value))
const readOnlyMessage = computed(() => {
  if (canManage.value || canDeploy.value) return ''
  if (canWork.value) {
    return 'Only the Project Manager, the Tech Lead, managers and admins create releases, and the Tech Lead, managers and admins record deployments. You can plan tasks into planned releases.'
  }
  return auth.whyReadOnly()
})

// /releases has no project in the URL yet: open the selected project's releases.
watch(
  () => [workspace.status, route.params.projectKey],
  () => {
    if (workspace.status !== 'ready' || route.params.projectKey || !workspace.currentProject) return
    router.replace({ name: 'releases', params: { projectKey: workspace.currentProject.key }, query: route.query })
  },
  { immediate: true },
)

watch(
  project,
  (current) => {
    if (!current) return
    workspace.selectProject(current.id)
    document.title = `Releases · ${current.name} · DevFlow`
  },
  { immediate: true },
)

// ---------- Data ----------
const data = useProjectReleases(() => project.value?.id)
const isLoading = computed(
  () => isWorkspaceLoading.value || data.status.value === 'idle' || data.status.value === 'loading',
)
const releases = computed(() => sortReleases(data.releases.value))
const versions = computed(() => data.releases.value.map((release) => release.version))

// ---------- The open release (from the URL) ----------
const requestedVersion = computed(() => (typeof route.query.release === 'string' ? route.query.release : ''))
const selected = computed(
  () =>
    releases.value.find((release) => normalizeVersion(release.version) === normalizeVersion(requestedVersion.value)) ??
    null,
)
const releaseNotFound = computed(
  () => data.status.value === 'success' && Boolean(requestedVersion.value) && !selected.value,
)

// No release in the URL: open the first one (the next planned release).
watch(
  () => [data.status.value, requestedVersion.value, releases.value[0]?.version],
  () => {
    if (data.status.value !== 'success' || requestedVersion.value || !releases.value.length) return
    router.replace({ query: { ...route.query, release: releases.value[0].version } })
  },
  { immediate: true },
)

const selectedTasks = computed(() => (selected.value ? tasksInRelease(selected.value, data.tasks.value) : []))
const selectedDeployments = computed(() =>
  selected.value ? deploymentsOf(selected.value, data.deployments.value) : [],
)
const readiness = computed(() =>
  selected.value
    ? releaseReadiness(selected.value, {
        tasks: data.tasks.value,
        testCases: data.testCases.value,
        results: data.results.value,
        deployments: data.deployments.value,
      })
    : null,
)
const notes = computed(() => (selected.value ? releaseNotes(selected.value, data.tasks.value) : ''))
const progress = computed(() => (selected.value ? releaseProgress(selected.value, data.tasks.value) : null))
const isReleased = computed(() => selected.value?.status === 'released')
const canPlanTasks = computed(() => canWork.value && Boolean(selected.value) && !isReleased.value)

const releaseMeta = computed(() => {
  const release = selected.value
  if (!release) return ''
  if (release.status === 'released') {
    const by = release.releasedById ? workspace.usersById[release.releasedById]?.name : 'CI'
    return `Released ${formatDateTime(release.releasedAt)}${by ? ` by ${by}` : ''}`
  }
  return release.targetDate ? `Target ${formatShortDate(release.targetDate)}` : 'No target date'
})

// ---------- Release form ----------
const releaseForm = reactive({ open: false, release: null })

function openCreateRelease() {
  releaseForm.release = null
  releaseForm.open = true
}

function openEditRelease() {
  releaseForm.release = selected.value
  releaseForm.open = true
}

/** Called by ReleaseFormDialog. Throws on failure so the form can show the error. */
async function saveRelease(values) {
  if (releaseForm.release) {
    const saved = await data.editRelease(releaseForm.release.id, values)
    if (saved.version !== requestedVersion.value) router.replace({ query: { ...route.query, release: saved.version } })
    toast.success(`Saved ${releaseLabel(saved)}.`)
    return
  }
  const created = await data.addRelease(project.value.id, values)
  router.push({ query: { ...route.query, release: created.version } })
  toast.success(`Created ${releaseLabel(created)}. Add the tasks that should ship in it.`)
}

// ---------- Deployments ----------
const deployForm = reactive({ open: false, environment: 'staging' })

function openDeployment(environment) {
  deployForm.environment = environment
  deployForm.open = true
}

async function saveDeployment(values) {
  const release = selected.value
  const wasReleased = release.status === 'released'
  await data.addDeployment(release.id, values)
  const shipped = !wasReleased && values.environment === 'production' && values.status === 'succeeded'
  if (shipped) toast.success(`${releaseLabel(release)} is released.`)
  else toast.success(`Recorded the ${values.environment} deployment of ${releaseLabel(release)}.`)
}

// ---------- Tasks ----------
const addTasksOpen = ref(false)
const busyTaskIds = ref([])

/** Called by AddTasksDialog. One request per task; stops and reports at the first failure. */
async function addTasks(tasks) {
  const release = selected.value
  let added = 0
  try {
    for (const task of tasks) {
      await data.setTaskRelease(task.id, release.id)
      added++
    }
  } catch (err) {
    throw new Error(added ? `Added ${added} of ${tasks.length}, then: ${err.message}` : err.message, { cause: err })
  }
  toast.success(`Added ${added} ${added === 1 ? 'task' : 'tasks'} to ${releaseLabel(release)}.`)
}

async function removeTask(task) {
  busyTaskIds.value = [...busyTaskIds.value, task.id]
  try {
    await data.setTaskRelease(task.id, null)
    toast.success(`Took ${task.key} out of ${releaseLabel(selected.value)}.`)
  } catch (err) {
    toast.error(`Couldn't take ${task.key} out of the release. ${err.message}`)
  } finally {
    busyTaskIds.value = busyTaskIds.value.filter((id) => id !== task.id)
  }
}
</script>

<template>
  <div class="releases-page">
    <div v-if="isWorkspaceLoading || (!route.params.projectKey && !hasNoProjects)" class="releases-page__header-skeleton" aria-label="Loading releases">
      <span class="skeleton" style="width: 200px; height: 30px" />
      <span class="skeleton" style="width: 320px; height: 14px" />
    </div>

    <StateMessage
      v-else-if="hasNoProjects"
      icon="folder"
      title="No projects yet"
      description="Releases belong to a project. Create one to start planning releases."
      class="releases-page__state"
    >
      <RouterLink to="/projects" class="btn btn--secondary btn--sm">Go to Projects</RouterLink>
    </StateMessage>

    <StateMessage
      v-else-if="projectNotFound"
      icon="folder"
      title="Project not found"
      :description="`There's no project with the key “${route.params.projectKey}”.`"
      class="releases-page__state"
    >
      <RouterLink to="/releases" class="btn btn--secondary btn--sm">Open Releases</RouterLink>
    </StateMessage>

    <template v-else-if="project">
      <PageHeader title="Releases">
        <template #subtitle>
          <span>Plan, check and ship versions of <strong>{{ project.name }}</strong>.</span>
        </template>
        <template v-if="canManage" #actions>
          <button type="button" class="btn btn--primary" @click="openCreateRelease">
            <AppIcon name="plus" :size="18" />
            New release
          </button>
        </template>
      </PageHeader>

      <ReadOnlyNotice v-if="readOnlyMessage" :message="readOnlyMessage" class="releases-page__notice" />

      <StateMessage
        v-if="data.status.value === 'error'"
        variant="error"
        title="Couldn't load releases"
        :description="data.error.value?.message"
        retryable
        @retry="data.reload()"
      />

      <div v-else-if="isLoading" class="releases-layout" aria-busy="true" aria-label="Loading releases">
        <div class="releases-layout__list">
          <span v-for="n in 3" :key="n" class="skeleton" style="height: 92px; border-radius: 8px" />
        </div>
        <div class="releases-layout__detail">
          <span class="skeleton" style="width: 40%; height: 28px" />
          <span class="skeleton" style="height: 180px; border-radius: 8px" />
        </div>
      </div>

      <StateMessage
        v-else-if="releases.length === 0"
        icon="rocket"
        title="No releases yet"
        :description="
          canManage
            ? 'Create a release, plan tasks into it, and check it is ready before you ship.'
            : 'The Project Manager, the Tech Lead, managers and admins create releases. They will be listed here.'
        "
        class="releases-page__state"
      >
        <button v-if="canManage" type="button" class="btn btn--primary btn--sm" @click="openCreateRelease">
          New release
        </button>
      </StateMessage>

      <div v-else class="releases-layout">
        <nav class="releases-layout__list" aria-label="Releases">
          <ReleaseList :releases="releases" :tasks="data.tasks.value" :selected-id="selected?.id ?? null" />
        </nav>

        <StateMessage
          v-if="releaseNotFound"
          icon="rocket"
          title="Release not found"
          :description="`${project.key} has no release “${requestedVersion}”.`"
          class="releases-layout__detail"
        />

        <section v-else-if="selected" class="releases-layout__detail" aria-labelledby="release-title">
          <header class="release-head">
            <div>
              <h2 id="release-title" class="release-head__title">
                {{ releaseLabel(selected) }}
                <span v-if="selected.name" class="release-head__name">{{ selected.name }}</span>
              </h2>
              <p class="release-head__meta">
                <BaseBadge :tone="getReleaseStatusMeta(selected.status).tone" dot>
                  {{ getReleaseStatusMeta(selected.status).label }}
                </BaseBadge>
                <span>{{ releaseMeta }}</span>
                <span v-if="progress.total">· {{ progress.done }} of {{ progress.total }} tasks done</span>
              </p>
              <p v-if="selected.description" class="release-head__description">{{ selected.description }}</p>
            </div>
            <div v-if="canManage || canDeploy" class="release-head__actions">
              <button v-if="canManage" type="button" class="btn btn--secondary btn--sm" @click="openEditRelease">
                <AppIcon name="pencil" :size="16" />
                Edit
              </button>
              <button v-if="canDeploy" type="button" class="btn btn--secondary btn--sm" @click="openDeployment('staging')">
                <AppIcon name="rocket" :size="16" />
                Record deployment
              </button>
              <button
                v-if="canDeploy && !isReleased"
                type="button"
                class="btn btn--primary btn--sm"
                :title="readiness.ready ? '' : 'The checklist isn’t complete yet, but you can still release.'"
                @click="openDeployment('production')"
              >
                Mark as released
              </button>
            </div>
          </header>

          <ReleaseReadiness :readiness="readiness" :released="isReleased" />
          <ReleaseTaskList
            :tasks="selectedTasks"
            :git-links="data.gitLinks.value"
            :users-by-id="workspace.usersById"
            :project-key="project.key"
            :editable="canPlanTasks"
            :busy-ids="busyTaskIds"
            @add="addTasksOpen = true"
            @remove="removeTask"
          />
          <DeploymentHistory :deployments="selectedDeployments" :users-by-id="workspace.usersById" />
          <ReleaseNotes :notes="notes" />
        </section>
      </div>

      <ReleaseFormDialog
        :open="releaseForm.open"
        :release="releaseForm.release"
        :project-name="project.name"
        :versions="versions"
        :submit="saveRelease"
        @close="releaseForm.open = false"
      />
      <DeploymentFormDialog
        v-if="selected"
        :open="deployForm.open"
        :release-label="releaseLabel(selected)"
        :released="isReleased"
        :default-environment="deployForm.environment"
        :submit="saveDeployment"
        @close="deployForm.open = false"
      />
      <AddTasksDialog
        v-if="selected"
        :open="addTasksOpen"
        :release="selected"
        :tasks="data.tasks.value"
        :releases="data.releases.value"
        :submit="addTasks"
        @close="addTasksOpen = false"
      />
    </template>
  </div>
</template>

<style scoped>
.releases-page {
  container-type: inline-size;
}

.releases-page__header-skeleton {
  display: grid;
  gap: var(--space-2);
  margin-bottom: var(--space-6);
}

.releases-page__notice {
  margin-bottom: var(--space-4);
}

.releases-page__state {
  margin-top: var(--space-8);
}

.releases-layout {
  display: grid;
  gap: var(--space-5);
  align-items: start;
}

.releases-layout__list,
.releases-layout__detail {
  display: grid;
  gap: var(--space-4);
  min-width: 0;
}

/* Wide enough: the list on the left, the open release on the right. */
@container (min-width: 880px) {
  .releases-layout {
    grid-template-columns: 300px minmax(0, 1fr);
  }

  .releases-layout__list {
    position: sticky;
    top: calc(var(--topbar-height) + var(--space-4));
  }
}

.release-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.release-head__title {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
  font-family: var(--font-mono);
  font-size: var(--text-2xl);
  font-weight: var(--weight-bold);
}

.release-head__name {
  font-family: var(--font-sans);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  color: var(--color-text-secondary);
}

.release-head__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-top: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.release-head__description {
  max-width: 70ch;
  margin-top: var(--space-2);
  color: var(--color-text-secondary);
}

.release-head__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}
</style>
