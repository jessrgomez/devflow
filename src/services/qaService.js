/*
 * QA Center: test cases, their results with evidence, and the bug handoff.
 *   fetchProjectQa(projectId)            -> GET   /api/projects/{projectId}/test-cases
 *                                           GET   /api/projects/{projectId}/test-results
 *                                           GET   /api/projects/{projectId}/tasks
 *   createTestCase(projectId, input)     -> POST  /api/projects/{projectId}/test-cases
 *   updateTestCase(testCaseId, changes)  -> PATCH /api/test-cases/{testCaseId}
 *   recordTestResult(testCaseId, input)  -> POST  /api/test-cases/{testCaseId}/results
 *                                           (multipart when files are attached: a "result" JSON
 *                                           part and one "files" part per file; JSON otherwise)
 * The API stores evidence files; each file's `url` downloads it.
 */
import { api } from './http.js'

/**
 * Everything the QA Center shows for one project. Tasks are included because
 * test cases link to them and failed results hand off to bug tasks.
 */
export async function fetchProjectQa(projectId) {
  const base = `/projects/${encodeURIComponent(projectId)}`
  const options = { simulatable: true }
  const [testCases, results, tasks] = await Promise.all([
    api.get(`${base}/test-cases`, options),
    api.get(`${base}/test-results`, options),
    api.get(`${base}/tasks`, options),
  ])
  return { testCases, results, tasks }
}

/** input: { title, suite, priority, taskId, preconditions, steps: [{ action, expected }] } */
export function createTestCase(projectId, input) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/test-cases`, { body: input })
}

/** changes: any subset of the create fields */
export function updateTestCase(testCaseId, changes) {
  return api.patch(`/test-cases/${encodeURIComponent(testCaseId)}`, { body: changes })
}

/**
 * input: {
 *   status: 'passed' | 'failed' | 'blocked', notes,
 *   files: File[], links: [{ url, name }],
 *   handoff: null | { type: 'create', title, priority, assigneeId } | { type: 'link', taskId, reopen },
 *   closeBug: boolean   (passed retest: verify the fix of the bug from the failed run, if it's in QA)
 * }
 * Resolves with { result, bugTask }; bugTask is the created, linked or updated bug, or null.
 * `options`: request options for http.js. A result recorded offline sends an Idempotency-Key, and
 * may carry expectedTestCaseUpdatedAt (409 version_conflict if the test case changed since).
 */
export function recordTestResult(testCaseId, { files = [], ...fields }, options = {}) {
  const path = `/test-cases/${encodeURIComponent(testCaseId)}/results`
  if (files.length === 0) return api.post(path, { ...options, body: fields })

  const form = new FormData()
  form.append('result', new Blob([JSON.stringify(fields)], { type: 'application/json' }))
  for (const file of files) form.append('files', file, file.name)
  return api.post(path, { body: form })
}
