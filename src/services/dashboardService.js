/*
 * Everything the dashboard needs for one project, in one call.
 *
 * NOW: backed by the in-memory mock database (src/mocks). There is no backend yet.
 * PHASE 8: replace the body with REST calls and keep the return shape:
 *   tasks     -> GET /api/projects/{id}/tasks
 *   sprint    -> GET /api/projects/{id}/sprints/current   (null if none)
 *   qaSummary -> GET /api/projects/{id}/qa/summary        (null if no runs)
 *   activity  -> GET /api/projects/{id}/activity?limit=20
 *   members   -> GET /api/projects/{id}/members
 *
 * Supports the dev-only ?mock=loading and ?mock=error URL switches.
 */
import { mockResponse } from '@/mocks/mockHelpers.js'
import { mockDb } from '@/mocks/mockDatabase.js'
import { summarizeTestResults } from '@/utils/qaMetrics.js'

const ACTIVITY_LIMIT = 20

function buildProjectDashboard(projectId) {
  const project = mockDb.projects.find((item) => item.id === projectId)
  if (!project) {
    throw new Error(`Project "${projectId}" was not found`)
  }

  return {
    tasks: mockDb.tasks.filter((task) => task.projectId === projectId),
    sprint: mockDb.sprints.find((sprint) => sprint.projectId === projectId) ?? null,
    // Counted from each test case's newest result, as the summary endpoint will do.
    qaSummary: summarizeTestResults(
      mockDb.testCases.filter((testCase) => testCase.projectId === projectId),
      mockDb.testResults.filter((result) => result.projectId === projectId),
    ),
    activity: mockDb.activity
      .filter((item) => item.projectId === projectId)
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
      .slice(0, ACTIVITY_LIMIT),
    members: mockDb.users.filter((user) => project.memberIds.includes(user.id)),
  }
}

export function fetchProjectDashboard(projectId) {
  return mockResponse(() => buildProjectDashboard(projectId), { scenarioAware: true })
}
