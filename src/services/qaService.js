/*
 * QA Center: test cases, their results with evidence, and the bug handoff.
 *
 * NOW: backed by the in-memory mock database (src/mocks). Changes, including
 * attached files, last until the page is reloaded; there is no backend yet.
 * PHASE 8: replace each body with a REST call, keeping names and return shapes:
 *   fetchProjectQa(projectId)            -> GET  /api/projects/{projectId}/test-cases
 *                                           GET  /api/projects/{projectId}/test-results
 *                                           GET  /api/projects/{projectId}/tasks
 *   createTestCase(projectId, input)     -> POST  /api/projects/{projectId}/test-cases
 *   updateTestCase(testCaseId, changes)  -> PATCH /api/test-cases/{testCaseId}
 *   recordTestResult(testCaseId, input)  -> POST  /api/test-cases/{testCaseId}/results
 *                                           (multipart: the fields as JSON + one part per evidence file)
 *
 * Supports the dev-only ?mock=loading, ?mock=error and ?mock=save-error switches.
 */
import { mockResponse, mockWrite } from '@/mocks/mockHelpers.js'
import { insertTestCase, insertTestResult, mockDb, patchTestCase } from '@/mocks/mockDatabase.js'

/**
 * Everything the QA Center shows for one project. Tasks are included because
 * test cases link to them and failed results hand off to bug tasks.
 */
export function fetchProjectQa(projectId) {
  return mockResponse(
    () => ({
      testCases: mockDb.testCases.filter((testCase) => testCase.projectId === projectId),
      results: mockDb.testResults.filter((result) => result.projectId === projectId),
      tasks: mockDb.tasks.filter((task) => task.projectId === projectId),
    }),
    { scenarioAware: true },
  )
}

/** input: { title, suite, priority, taskId, preconditions, steps: [{ action, expected }] } */
export function createTestCase(projectId, input) {
  return mockWrite(() => insertTestCase(projectId, input))
}

/** changes: any subset of the create fields */
export function updateTestCase(testCaseId, changes) {
  return mockWrite(() => patchTestCase(testCaseId, changes))
}

/**
 * input: {
 *   status: 'passed' | 'failed' | 'blocked', notes,
 *   files: File[], links: [{ url, name }],
 *   handoff: null | { type: 'create', title, priority, assigneeId } | { type: 'link', taskId, reopen },
 *   closeBug: boolean   (passed retest: move the bug from the failed run to Done)
 * }
 * Resolves with { result, bugTask }; bugTask is the created, linked or updated bug, or null.
 */
export function recordTestResult(testCaseId, input) {
  return mockWrite(() => insertTestResult(testCaseId, input))
}
