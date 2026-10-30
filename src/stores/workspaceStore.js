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
import { fetchProjects, fetchUsers } from '@/services/workspaceService.js'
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

export const useWorkspaceStore = defineStore('workspace', () => {
  // The signed-in person comes from the session (authStore); the rest is workspace data.
  const auth = useAuthStore()
  const currentUser = computed(() => auth.user)
  const users = ref([])
  const projects = ref([])
  const currentProjectId = ref(null)
  /** 'idle' | 'loading' | 'ready' | 'error' */
  const status = ref('idle')
  const error = ref(null)

  const currentProject = computed(
    () => projects.value.find((project) => project.id === currentProjectId.value) ?? null,
  )
  // usersById keeps everyone, so old tasks and messages still show a removed person's name.
  // Lists and pickers of people use `people` and membersOf(), which leave removed accounts out.
  const usersById = computed(() => Object.fromEntries(users.value.map((user) => [user.id, user])))
  const people = computed(() => users.value.filter((user) => !user.removed))

  /** The project's members who haven't been removed, in the project's order. */
  function membersOf(project) {
    return (project?.memberIds ?? []).map((id) => usersById.value[id]).filter((user) => user && !user.removed)
  }
  const projectsById = computed(() =>
    Object.fromEntries(projects.value.map((project) => [project.id, project])),
  )

  async function loadWorkspace() {
    status.value = 'loading'
    error.value = null

    try {
      const [userList, projectList] = await Promise.all([fetchUsers(), fetchProjects()])
      users.value = userList
      projects.value = projectList

      // Restore the last selection if that project still exists, else use the first one.
      const savedId = readSavedProjectId()
      const savedProjectExists = projectList.some((project) => project.id === savedId)
      currentProjectId.value = savedProjectExists ? savedId : (projectList[0]?.id ?? null)

      status.value = 'ready'
    } catch (err) {
      error.value = err
      status.value = 'error'
    }
  }

  /** Reloads without the loading state (after the live connection was down). */
  async function refreshWorkspace() {
    try {
      const [userList, projectList] = await Promise.all([fetchUsers(), fetchProjects()])
      users.value = userList
      projects.value = projectList
      if (!projectList.some((project) => project.id === currentProjectId.value)) {
        currentProjectId.value = projectList[0]?.id ?? null
      }
    } catch {
      // Keep what we have; the next update or page load tries again.
    }
  }

  useLiveStore().subscribe((event) => {
    if (status.value !== 'ready') return
    if (event.type === 'project.saved') projects.value = upsertById(projects.value, event.data)
    else if (event.type === 'user.saved') users.value = upsertById(users.value, event.data)
    else if (event.type === 'resync') refreshWorkspace()
  })

  function selectProject(projectId) {
    if (projects.value.some((project) => project.id === projectId)) {
      currentProjectId.value = projectId
    }
  }

  function findProjectByKey(key) {
    const normalizedKey = String(key ?? '').toUpperCase()
    return projects.value.find((project) => project.key === normalizedKey) ?? null
  }

  /** Throws if the save fails, so the form can show the error. */
  async function createProject(input) {
    const project = await apiCreateProject(input)
    projects.value = upsertById(projects.value, project) // the live update may have added it already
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

  watch(currentProjectId, (projectId) => {
    if (projectId) saveProjectId(projectId)
  })

  return {
    currentUser,
    users,
    usersById,
    people,
    membersOf,
    projects,
    projectsById,
    currentProjectId,
    currentProject,
    status,
    error,
    loadWorkspace,
    selectProject,
    findProjectByKey,
    createProject,
    updateProject,
    updateProjectMembers,
  }
})
