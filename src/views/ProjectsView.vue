<script setup>
import { computed, reactive } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ProjectCard from '@/components/projects/ProjectCard.vue'
import ProjectFormDialog from '@/components/projects/ProjectFormDialog.vue'
import ProjectMembersDialog from '@/components/projects/ProjectMembersDialog.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { PERMISSIONS, PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { fetchProjectStats } from '@/services/projectService.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

const workspace = useWorkspaceStore()
const toast = useToastStore()

// Creating and editing projects is for managers and admins (the API checks the same).
const perms = usePermissions()
const canCreateProjects = computed(() => perms.can(PERMISSIONS.CREATE_PROJECTS))
const seesEveryProject = computed(() => perms.can(PERMISSIONS.WORK_IN_ANY_PROJECT))

const { data: stats, status, error, reload, refresh, refreshSoon } = useAsyncData('all-projects', () =>
  fetchProjectStats(),
)

// Task counts change whenever anyone saves a task or a project is added.
useLiveEvents((event) => {
  if (event.type === 'resync') refresh()
  else if (event.type === 'task.saved' || event.type === 'project.saved') refreshSoon()
})

const isLoading = computed(
  () => workspace.status !== 'ready' || status.value === 'idle' || status.value === 'loading',
)
const statsByProjectId = computed(() =>
  Object.fromEntries((stats.value ?? []).map((item) => [item.projectId, item])),
)

const membersOf = (project) => workspace.membersOf(project)

const projectDialog = reactive({ open: false, project: null })

function openCreateDialog() {
  projectDialog.project = null
  projectDialog.open = true
}

function openEditDialog(project) {
  projectDialog.project = project
  projectDialog.open = true
}

// ---------- Members & roles (everyone can look; managers, admins and the project's PM or Team Lead can change) ----------
const membersDialog = reactive({ open: false, projectId: null })
const membersProject = computed(() => workspace.projectsById[membersDialog.projectId] ?? null)

function openMembersDialog(project) {
  membersDialog.projectId = project.id
  membersDialog.open = true
}

async function saveMembers(members) {
  const saved = await workspace.updateProjectMembers(membersDialog.projectId, members)
  toast.success(`Saved the members of ${saved.name}.`)
}

async function saveProject(values) {
  if (projectDialog.project) {
    const saved = await workspace.updateProject(projectDialog.project.id, values)
    toast.success(`Saved changes to ${saved.name}.`)
  } else {
    const created = await workspace.createProject(values)
    toast.success(`Created ${created.name}. Task IDs will start with ${created.key}-1.`)
    reload() // refresh task counts so the new project has its stats
  }
}
</script>

<template>
  <div class="projects-page">
    <PageHeader
      title="Projects"
      :subtitle="
        seesEveryProject
          ? 'Every project in the workspace, with its team and progress.'
          : 'The projects you’re a member of, with their team and progress.'
      "
    >
      <template #actions>
        <button v-if="canCreateProjects" type="button" class="btn btn--primary" :disabled="isLoading" @click="openCreateDialog">
          <AppIcon name="plus" :size="16" />
          New project
        </button>
      </template>
    </PageHeader>

    <StateMessage
      v-if="status === 'error'"
      variant="error"
      title="We couldn't load project details"
      :description="error?.message"
      retryable
      class="projects-page__state"
      @retry="reload"
    />

    <div v-else-if="isLoading" class="project-grid" aria-label="Loading projects">
      <div v-for="n in 3" :key="n" class="project-skeleton">
        <span class="skeleton" style="width: 40px; height: 40px; border-radius: 8px" />
        <span class="skeleton" style="width: 60%; height: 16px" />
        <span class="skeleton" style="width: 90%; height: 12px" />
        <span class="skeleton" style="width: 100%; height: 44px" />
      </div>
    </div>

    <StateMessage
      v-else-if="workspace.projects.length === 0"
      icon="folder"
      title="No projects yet"
      :description="canCreateProjects ? 'Create a project to start planning tasks with your team.' : 'A manager or admin can create the first project.'"
      class="projects-page__state"
    >
      <button v-if="canCreateProjects" type="button" class="btn btn--primary btn--sm" @click="openCreateDialog">
        <AppIcon name="plus" :size="14" />
        Create a project
      </button>
    </StateMessage>

    <div v-else class="project-grid">
      <ProjectCard
        v-for="project in workspace.projects"
        :key="project.id"
        :project="project"
        :stats="statsByProjectId[project.id] ?? null"
        :members="membersOf(project)"
        :editable="
          perms.canIn(PROJECT_PERMISSIONS.UPDATE_PROJECT, project) ||
            perms.canIn(PROJECT_PERMISSIONS.MANAGE_PROJECT_SETTINGS, project)
        "
        :can-manage-members="perms.canIn(PROJECT_PERMISSIONS.MANAGE_MEMBERS, project)"
        @edit="openEditDialog"
        @members="openMembersDialog"
      />
    </div>

    <ProjectMembersDialog
      :open="membersDialog.open"
      :project="membersProject"
      :users-by-id="workspace.usersById"
      :people="workspace.activePeople"
      :current-user-id="workspace.currentUser?.id"
      :can-manage="perms.canIn(PROJECT_PERMISSIONS.MANAGE_MEMBERS, membersProject)"
      :can-manage-project-manager="perms.can(PERMISSIONS.MANAGE_PROJECTS)"
      :submit="saveMembers"
      @close="membersDialog.open = false"
    />

    <ProjectFormDialog
      :open="projectDialog.open"
      :project="projectDialog.project"
      :existing-projects="workspace.projects"
      :users="workspace.people"
      :current-user-id="workspace.currentUser?.id"
      :submit="saveProject"
      @close="projectDialog.open = false"
    />
  </div>
</template>

<style scoped>
.project-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 300px), 1fr));
  gap: var(--space-5);
}

.project-skeleton {
  display: grid;
  gap: var(--space-3);
  padding: var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.projects-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}
</style>
