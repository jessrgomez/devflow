<script setup>
/*
 * Team & roles > Project members: the projects whose members and project roles this person
 * may change (projects.manage_members: managers, admins and each project's Project Manager or
 * Team Lead). Kept apart from global user management (accounts, workspace roles), which stays
 * with admins. The API checks every change (PUT /api/projects/{id}/members).
 */
import { computed, reactive } from 'vue'
import AvatarStack from '@/components/base/AvatarStack.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ProjectMembersDialog from '@/components/projects/ProjectMembersDialog.vue'
import { PERMISSIONS, PROJECT_ROLES } from '@/constants/roles.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { projectRoleOf } from '@/utils/permissions.js'

const workspace = useWorkspaceStore()
const auth = useAuthStore()
const toast = useToastStore()

const projects = computed(() => workspace.projects.filter((project) => auth.canManageMembersOf(project)))
const isLoading = computed(() => workspace.status !== 'ready')

/** "PM: Daniel Okafor · QA Engineer: Priya Shah, ..." for the roles that are filled. */
function roleSummary(project) {
  const members = workspace.membersOf(project)
  const parts = PROJECT_ROLES.map((role) => {
    const names = members.filter((user) => projectRoleOf(project, user.id) === role.key).map((user) => user.name)
    return names.length ? `${role.short}: ${names.join(', ')}` : null
  }).filter(Boolean)
  const withoutRole = members.filter((user) => !projectRoleOf(project, user.id)).length
  if (withoutRole) parts.push(`${withoutRole} without a role`)
  return parts.join(' · ') || 'No members yet'
}

const dialog = reactive({ open: false, projectId: null })
const dialogProject = computed(() => workspace.projectsById[dialog.projectId] ?? null)

function openDialog(project) {
  dialog.projectId = project.id
  dialog.open = true
}

async function saveMembers(members) {
  const saved = await workspace.updateProjectMembers(dialog.projectId, members)
  toast.success(`Saved the members of ${saved.name}.`)
}
</script>

<template>
  <BasePanel
    title="Project members"
    subtitle="Who is on each project you manage, and their project role. Workspace accounts and roles are managed by admins."
    flush
  >
    <ul v-if="isLoading" class="memberships" aria-busy="true">
      <li v-for="n in 3" :key="n" class="memberships__row">
        <span class="skeleton" style="width: 40%; height: 16px" />
      </li>
    </ul>

    <StateMessage
      v-else-if="projects.length === 0"
      compact
      title="No projects to manage"
      description="Managers, admins and a project's Project Manager or Team Lead can change its members."
    />

    <ul v-else class="memberships">
      <li v-for="project in projects" :key="project.id" class="memberships__row">
        <span class="memberships__mark" :style="{ backgroundColor: project.color }" aria-hidden="true" />
        <div class="memberships__main">
          <h3 class="memberships__name">
            {{ project.name }} <span class="memberships__key">{{ project.key }}</span>
          </h3>
          <p class="memberships__roles">{{ roleSummary(project) }}</p>
        </div>
        <AvatarStack :users="workspace.membersOf(project)" :max="5" :size="26" />
        <button type="button" class="btn btn--secondary btn--sm" @click="openDialog(project)">
          Members &amp; roles
        </button>
      </li>
    </ul>
  </BasePanel>

  <ProjectMembersDialog
    :open="dialog.open"
    :project="dialogProject"
    :users-by-id="workspace.usersById"
    :people="workspace.activePeople"
    :current-user-id="workspace.currentUser?.id"
    :can-manage="auth.canManageMembersOf(dialogProject)"
    :can-manage-project-manager="auth.can(PERMISSIONS.MANAGE_ALL_PROJECTS)"
    :submit="saveMembers"
    @close="dialog.open = false"
  />
</template>

<style scoped>
.memberships {
  margin: 0;
  padding: 0;
  list-style: none;
}

.memberships__row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3) var(--space-4);
  padding: var(--space-3) var(--space-5);
  border-bottom: 1px solid var(--color-gray-100);
}

.memberships__row:last-child {
  border-bottom: 0;
}

.memberships__mark {
  flex-shrink: 0;
  width: 12px;
  height: 12px;
  border-radius: 3px;
}

.memberships__main {
  flex: 1 1 260px;
  min-width: 0;
}

.memberships__name {
  margin: 0;
  color: var(--color-text);
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.memberships__key {
  margin-left: var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

.memberships__roles {
  margin: var(--space-1) 0 0;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
