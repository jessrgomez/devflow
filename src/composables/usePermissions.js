/*
 * The one way components ask what the signed-in person may do, so no component carries its own
 * role logic. Workspace permissions come with the session; project permissions are what the API
 * calculated per project (workspace role, membership, project roles, restrictions) and are
 * loaded again when access changes or another project is chosen.
 *
 * Only decides what to show: hiding a button is not a security control, and the API checks
 * every request.
 *
 *   const perms = usePermissions(project)          // a ref/computed project, or the selected one
 *   perms.can(PERMISSIONS.CREATE_PROJECTS)         // workspace permission
 *   perms.canIn(PROJECT_PERMISSIONS.CREATE_TASKS)  // in that project (or perms.canIn(key, other))
 *   perms.whyNot(PROJECT_PERMISSIONS.DEPLOY, '…')  // '' when allowed, else the reason to show
 *   perms.canWork.value                            // may change anything there at all
 *   perms.readOnlyReason.value                     // why not, for a viewer or outsider
 *   perms.moveDenial(task, 'qa')                   // '' or why the task can't move there (TaskWorkflow)
 */
import { computed, unref } from 'vue'
import { offlineMoveDenial } from '@/offline/taskChanges.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { restrictionsOf } from '@/utils/permissions.js'
import { taskMoveDenial } from '@/utils/taskWorkflow.js'

export function usePermissions(project = null) {
  const auth = useAuthStore()
  const workspace = useWorkspaceStore()
  const target = computed(() => (project === null ? workspace.currentProject : (unref(project) ?? null)))

  const canWork = computed(() => auth.canWorkIn(target.value))

  return {
    project: target,
    can: (permission) => auth.can(permission),
    canIn: (permission, other = target.value) => auth.canIn(other, permission),
    whyNot: (permission, fallback, other = target.value) => (other ? auth.whyNotIn(other, permission, fallback) : ''),
    canWorkIn: (other) => auth.canWorkIn(other),
    canOpenModule: (module) => auth.canOpenModule(module),
    canWork,
    readOnlyReason: computed(() => (!target.value || canWork.value ? '' : auth.whyReadOnly())),
    /**
     * Why the task can't move to this status now ('' if it can), in its project; bugs have their
     * own flow. Offline (Android app), also the offline rules (offline/taskChanges.js).
     */
    moveDenial: (task, status, other = null) => {
      const inProject = other ?? workspace.projectsById[task?.projectId] ?? target.value
      if (!task || !inProject || task.type === 'bug') return ''
      const offline = auth.isOffline ? offlineMoveDenial(task, status) : ''
      if (offline) return offline
      const userId = auth.user?.id
      return taskMoveDenial(task, status, {
        userId,
        permissions: workspace.permissionsByProject[inProject.id] ?? [],
        restrictions: restrictionsOf(inProject, userId),
      })
    },
  }
}
