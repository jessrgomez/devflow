/*
 * Creating and editing projects, plus per-project task counts for the Projects page.
 *
 * NOW: backed by the in-memory mock database (src/mocks). Changes last until
 * the page is reloaded; there is no backend yet.
 * PHASE 8: replace each body with a REST call, keeping names and return shapes:
 *   createProject(input)              -> POST  /api/projects
 *   updateProject(projectId, changes) -> PATCH /api/projects/{projectId}
 *   fetchProjectStats()               -> GET   /api/projects/stats
 *
 * Supports the dev-only ?mock=loading, ?mock=error and ?mock=save-error switches.
 */
import { mockResponse, mockWrite } from '@/mocks/mockHelpers.js'
import { insertProject, mockDb, patchProject } from '@/mocks/mockDatabase.js'

function buildProjectStats() {
  return mockDb.projects.map((project) => {
    const tasks = mockDb.tasks.filter((task) => task.projectId === project.id)
    const openTasks = tasks.filter((task) => task.status !== 'done')
    return {
      projectId: project.id,
      totalCount: tasks.length,
      openCount: openTasks.length,
      doneCount: tasks.length - openTasks.length,
      openBugCount: openTasks.filter((task) => task.type === 'bug').length,
    }
  })
}

export function fetchProjectStats() {
  return mockResponse(buildProjectStats, { scenarioAware: true })
}

/** input: { name, key, description, color, memberIds } */
export function createProject(input) {
  return mockWrite(() => insertProject(input))
}

/** changes: any of { name, description, color, memberIds } */
export function updateProject(projectId, changes) {
  return mockWrite(() => patchProject(projectId, changes))
}
