/*
 * Shared workspace state: the signed-in user, everyone in the workspace,
 * their projects, and which project is selected. The top bar, the dashboard,
 * the Projects page and the boards all read this, which is why it lives in
 * Pinia rather than in a single component. Projects and people that others
 * add or change arrive live.
 */
import { defineStore } from 'pinia'
import { computed, ref, watch } from 'vue'
import {
  createProject as apiCreateProject,
  updateProject as apiUpdateProject,
  updateProjectMembers as apiUpdateProjectMembers,
} from '@/services/projectService.js'
import { fetchProjectPermissions, fetchProjects, fetchUsers } from '@/services/workspaceService.js'
import { fetchWorkspace } from '@/services/settingsService.js'
import { fetchPermissionMatrix } from '@/services/permissionService.js'
import { PERMISSIONS, PROJECT_PERMISSIONS, VIEW_KEYS } from '@/constants/roles.js'
import { hasProjectPermission } from '@/utils/permissions.js'
import { useAuthStore } from './authStore.js'
import { useLiveStore } from './liveStore.js'

// Remembering the last project is a per-browser convenience, not saved data.
const SELECTED_PROJECT_KEY = 'devflow.selectedProjectId'

function readSavedProjectId() {
  try {
    return localStorage.getItem(SELECTED_PROJECT_KEY)
  } catch {
    return null // storage can be unavailable (private mode, blocked cookies)
  }
}

/** Adds or replaces by id. */
function upsertById(list, item) {
  return list.some((existing) => existing.id === item.id)
    ? list.map((existing) => (existing.id === item.id ? item : existing))
    : [...list, item]
}

function saveProjectId(projectId) {
  try {
    localStorage.setItem(SELECTED_PROJECT_KEY, projectId)
  } catch {
    // Not critical: the app just won't remember the choice.
  }
}

/** True when a project you could see, or a module's view in one, is gone from `after`. */
export function lostAView(before, after) {
  return Object.entries(before ?? {}).some(([projectId, keys]) => {
    const now = after?.[projectId]
    return !now || keys.some((key) => VIEW_KEYS.includes(key) && !now.includes(key))
  })
}

export const useWorkspaceStore = defineStore('workspace', () => {
  // The signed-in person comes from the session (authStore); the rest is workspace data.
  const auth = useAuthStore()
  const currentUser = computed(() => auth.user)
  const users = ref([])
  /** The projects you can see (the API leaves the others out). */
  const projects = ref([])
  /** Your permissions per project, from the API: { projectId: [keys] }. */
  const permissionsByProject = ref({})
  /**
   * The role permission matrix (what each role gives), for previews such as the Members & roles
   * dialog: loaded for those who may read it (permissions.view, or managing some project's
   * members); null for everyone else, who use the defaults.
   */
  const roleGrants = ref(null)
  /** { name, sessionTimeoutMinutes } of the workspace (Settings > Workspace), or null until loaded. */
  const settings = ref(null)
  const currentProjectId = ref(null)
  /** 'idle' | 'loading' | 'ready' | 'error' */
  const status = ref('idle')
  const error = ref(null)
  /**
   * Whose workspace this is (a user id), and when it last came from the server (ms; 0 for the
   * Android app's offline snapshot): offline access is only renewed with data the server just sent
   * for the person signed in (platform/offlineSnapshots.js).
   */
  const loadedFor = ref(null)
  const loadedAt = ref(0)
  // Bumped by reset(): a load that started for the previous session drops its answer.
  let generation = 0

  const currentProject = computed(
    () => projects.value.find((project) => project.id === currentProjectId.value) ?? null,
  )
  // usersById keeps everyone, so old tasks and messages still show a removed person's name.
  // Lists and pickers of people use `people` and membersOf(), which leave removed accounts out.
  const usersById = computed(() => Object.fromEntries(users.value.map((user) => [user.id, user])))
  const people = computed(() => users.value.filter((user) => !user.removed))
  /** People who can be added to projects and channels or given work: not deactivated or removed. */
  const activePeople = computed(() => people.value.filter((user) => user.active !== false))

  /** The project's members who haven't been removed, in the project's order. */
  function membersOf(project) {
    return (project?.memberIds ?? []).map((id) => usersById.value[id]).filter((user) => user && !user.removed)
  }

  /** The project's members who can be given work or mentioned now (deactivated accounts can't). */
  function activeMembersOf(project) {
    return membersOf(project).filter((user) => user.active !== false)
  }
  const projectsById = computed(() =>
    Object.fromEntries(projects.value.map((project) => [project.id, project])),
  )

  let pendingLoad = null

  function loadWorkspace() {
    pendingLoad = load()
    return pendingLoad
  }

  /** Waits for the workspace (e.g. the router, before a page that depends on project permissions). */
  function ensureLoaded() {
    if (status.value === 'ready') return Promise.resolve()
    if (status.value === 'loading' && pendingLoad) return pendingLoad
    return loadWorkspace()
  }

  async function load() {
    status.value = 'loading'
    error.value = null
    const started = generation
    const startedAt = Date.now()
    const forUser = auth.user?.id ?? null

    try {
      const [userList, projectList, permissions] = await Promise.all([
        fetchUsers(),
        fetchProjects(),
        fetchProjectPermissions(),
      ])
      if (started !== generation) return
      users.value = userList
      projects.value = projectList
      permissionsByProject.value = permissions
      loadRoleGrants()

      // Restore the last selection if that project still exists, else use the first one.
      const savedId = readSavedProjectId()
      const savedProjectExists = projectList.some((project) => project.id === savedId)
      currentProjectId.value = savedProjectExists ? savedId : (projectList[0]?.id ?? null)

      loadedFor.value = forUser
      loadedAt.value = startedAt
      status.value = 'ready'
    } catch (err) {
      if (started !== generation) return
      error.value = err
      status.value = 'error'
    }
  }

  /**
   * Android app, offline: the people, projects and permissions the server last sent
   * (platform/offlineAccess.js), instead of loading them. Never more than they were then.
   */
  function applySnapshot(snapshot) {
    users.value = snapshot.users
    projects.value = snapshot.projects
    permissionsByProject.value = snapshot.permissionsByProject
    roleGrants.value = null
    settings.value = snapshot.workspaceName ? { name: snapshot.workspaceName } : null
    const savedId = readSavedProjectId()
    currentProjectId.value = snapshot.projects.some((project) => project.id === savedId)
      ? savedId
      : (snapshot.projects[0]?.id ?? null)
    error.value = null
    loadedFor.value = snapshot.session.user.id
    loadedAt.value = 0 // not from the server just now
    status.value = 'ready'
  }

  /**
   * Forgets everything: the session ended, or someone else is signing in, without the page
   * reloading. The next signed-in page loads the workspace again (AppLayout).
   */
  function reset() {
    generation += 1
    pendingLoad = null
    users.value = []
    projects.value = []
    permissionsByProject.value = {}
    roleGrants.value = null
    settings.value = null
    currentProjectId.value = null
    error.value = null
    loadedFor.value = null
    loadedAt.value = 0
    status.value = 'idle'
  }

  /**
   * Reloads without the loading state: after the live connection was down, or when your access
   * changed (role, project role, added to or taken off a project).
   */
  async function refreshWorkspace() {
    const started = generation
    const startedAt = Date.now()
    const forUser = auth.user?.id ?? null
    try {
      const [userList, projectList, permissions] = await Promise.all([
        fetchUsers(),
        fetchProjects(),
        fetchProjectPermissions(),
      ])
      if (started !== generation) return
      users.value = userList
      projects.value = projectList
      permissionsByProject.value = permissions
      loadRoleGrants()
      if (!projectList.some((project) => project.id === currentProjectId.value)) {
        currentProjectId.value = projectList[0]?.id ?? null
      }
      loadedFor.value = forUser
      loadedAt.value = startedAt
    } catch {
      // Keep what we have; the next update or page load tries again.
    }
  }

  /**
   * Loads users, projects and permissions again, at most every few seconds: after the API refused
   * something (403) or when the tab comes back into view, as access may have changed meanwhile.
   */
  let lastAccessRefresh = 0
  function refreshAccess({ minIntervalMs = 2000 } = {}) {
    if (status.value !== 'ready') return Promise.resolve()
    const now = Date.now()
    if (now - lastAccessRefresh < minIntervalMs) return Promise.resolve()
    lastAccessRefresh = now
    return refreshWorkspace()
  }

  /** The workspace's name and session timeout; failures keep what we have (it's only shown). */
  async function loadSettings() {
    try {
      settings.value = await fetchWorkspace()
    } catch {
      // Keep the default name.
    }
  }

  let roleGrantsRequest = 0
  async function loadRoleGrants() {
    const request = ++roleGrantsRequest // a newer load wins over an older answer arriving last
    const mayRead =
      auth.can(PERMISSIONS.VIEW_PERMISSIONS) ||
      Object.values(permissionsByProject.value).some((keys) => keys.includes(PROJECT_PERMISSIONS.MANAGE_MEMBERS))
    if (!mayRead) {
      roleGrants.value = null
      return
    }
    try {
      const grants = await fetchPermissionMatrix()
      if (request === roleGrantsRequest) roleGrants.value = grants
    } catch {
      // Previews fall back to the defaults; the API decides anyway.
    }
  }

  /** Reloads your project permissions; true when you lost a module's view in some project. */
  async function refreshPermissions() {
    const before = permissionsByProject.value
    try {
      permissionsByProject.value = await fetchProjectPermissions()
    } catch {
      return false // keep what we have; the API checks every action anyway
    }
    return lostAView(before, permissionsByProject.value)
  }

  /**
   * Every page reloads its data, without what's hidden now (bug cards on a board, results...).
   * The workspace itself was just refreshed, so its own listener skips this resync.
   */
  let ownResync = false
  function resyncPages() {
    ownResync = true
    try {
      useLiveStore().resync()
    } finally {
      ownResync = false
    }
  }

  /** Reloads the workspace once your session (workspace permissions) is current; then pages if you lost access. */
  function refreshAfterAccessChange({ alwaysResync = false } = {}) {
    const before = permissionsByProject.value
    return useLiveStore()
      .sessionRefreshed()
      .then(() => refreshWorkspace())
      .then(() => {
        if (alwaysResync || lostAView(before, permissionsByProject.value)) resyncPages()
      })
  }

  useLiveStore().subscribe((event) => {
    if (status.value !== 'ready') return
    if (event.type === 'project.saved') {
      // Members, project roles and restrictions may have changed, yours included: if you lost a
      // module there, pages reload without its data.
      projects.value = upsertById(projects.value, event.data)
      selectIfNone(event.data)
      refreshPermissions().then((lost) => lost && resyncPages())
    } else if (event.type === 'workspace.saved') {
      settings.value = event.data
    } else if (event.type === 'user.saved') {
      // Live updates go to everyone, so they carry no email: keep the one we may already have; and
      // whether their role can be given work, while the role is the same.
      const known = users.value.find((user) => user.id === event.data.id)
      users.value = upsertById(users.value, {
        ...event.data,
        email: event.data.email ?? known?.email ?? null,
        canWork: event.data.canWork ?? (known?.role === event.data.role ? known?.canWork : undefined),
      })
    } else if (event.type === 'permissions.changed' || event.type === 'access.changed') {
      // What you may see changed (the role permissions, or a project you were taken off): the
      // sidebar, pages and buttons follow, then every page reloads its data without what's hidden now.
      refreshAfterAccessChange({ alwaysResync: true })
    } else if (event.type === 'session.changed') {
      // Your workspace role changed: the same, when it took a module away somewhere.
      refreshAfterAccessChange()
    } else if (event.type === 'resync' && !ownResync) {
      refreshWorkspace()
    }
  })

  /** Does the signed-in person have this permission (PROJECT_PERMISSIONS) in the project (or project id)? */
  function can(project, permission) {
    return hasProjectPermission(permissionsByProject.value, project, permission)
  }

  function selectProject(projectId) {
    if (projects.value.some((project) => project.id === projectId)) {
      currentProjectId.value = projectId
    }
  }

  /**
   * The first project to appear (the workspace's first, or the first you're added to) becomes the
   * selected one, as loading the workspace would have chosen it: the dashboard and the other
   * per-project pages otherwise wait for a selection that never comes.
   */
  function selectIfNone(project) {
    if (currentProjectId.value === null && project?.id != null) selectProject(project.id)
  }

  function findProjectByKey(key) {
    const normalizedKey = String(key ?? '').toUpperCase()
    return projects.value.find((project) => project.key === normalizedKey) ?? null
  }

  /** Throws if the save fails, so the form can show the error. */
  async function createProject(input) {
    const project = await apiCreateProject(input)
    projects.value = upsertById(projects.value, project) // the live update may have added it already
    selectIfNone(project)
    return project
  }

  async function updateProject(projectId, changes) {
    const project = await apiUpdateProject(projectId, changes)
    projects.value = upsertById(projects.value, project)
    return project
  }

  async function updateProjectMembers(projectId, members) {
    const project = await apiUpdateProjectMembers(projectId, members)
    projects.value = upsertById(projects.value, project)
    return project
  }

  // Choosing another project (selector or URL) loads the permissions again, so the screens show
  // what the person may do there now, even if a change didn't reach them live.
  watch(currentProjectId, (projectId, previousId) => {
    if (projectId) saveProjectId(projectId)
    if (projectId && previousId && status.value === 'ready') refreshPermissions()
  })

  return {
    currentUser,
    users,
    usersById,
    people,
    activePeople,
    activeMembersOf,
    membersOf,
    projects,
    projectsById,
    permissionsByProject,
    roleGrants,
    loadRoleGrants,
    settings,
    loadSettings,
    can,
    refreshWorkspace,
    refreshAccess,
    currentProjectId,
    currentProject,
    status,
    error,
    loadWorkspace,
    ensureLoaded,
    applySnapshot,
    reset,
    loadedFor,
    loadedAt,
    selectProject,
    findProjectByKey,
    createProject,
    updateProject,
    updateProjectMembers,
  }
})
