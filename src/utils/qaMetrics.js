/*
 * Pure functions for the QA Center: a test case's current state, summary
 * counts, filtering and grouping. No Vue, no API calls (like dashboardMetrics.js).
 *
 * Filter values come from the URL query, so they are plain strings:
 *   q       text search on title and key
 *   suite   a suite name
 *   result  'passed' | 'failed' | 'blocked' | 'not_run' | 'retest'
 * An empty string means "no filter".
 */
import { FIX_READY_STATUSES, NOT_RUN } from '@/constants/qaMeta.js'

// ISO timestamps sort correctly as text.
const newestFirst = (a, b) => b.executedAt.localeCompare(a.executedAt)
const byKey = (a, b) => a.key.localeCompare(b.key, undefined, { numeric: true })

/** A test case's results, newest first. */
export function resultsForCase(results, testCaseId) {
  return results.filter((result) => result.testCaseId === testCaseId).sort(newestFirst)
}

/** testCaseId -> its newest result. */
export function latestResultByCase(results) {
  const latest = {}
  for (const result of results) {
    const current = latest[result.testCaseId]
    if (!current || result.executedAt > current.executedAt) latest[result.testCaseId] = result
  }
  return latest
}

/** The newest result failed, and the bug it was handed off as is now In QA or Done. */
export function isReadyForRetest(latestResult, bugTask) {
  return latestResult?.status === 'failed' && Boolean(bugTask) && FIX_READY_STATUSES.includes(bugTask.status)
}

/**
 * Test cases joined with their newest result and the tasks they point to:
 *   status          newest result's status, or 'not_run'
 *   bugTask         the bug on the newest result (failed: handed off; passed: fix confirmed)
 *   linkedTask      the task or story the case tests
 *   readyForRetest  see isReadyForRetest()
 */
export function buildTestCaseRows(testCases, results, tasksById) {
  const latest = latestResultByCase(results)

  return testCases.map((testCase) => {
    const latestResult = latest[testCase.id] ?? null
    const bugTask = latestResult?.bugTaskId ? (tasksById[latestResult.bugTaskId] ?? null) : null
    return {
      ...testCase,
      latestResult,
      status: latestResult?.status ?? NOT_RUN.key,
      bugTask,
      linkedTask: testCase.taskId ? (tasksById[testCase.taskId] ?? null) : null,
      readyForRetest: isReadyForRetest(latestResult, bugTask),
    }
  })
}

/**
 * Counts by each case's newest result, in the shape of GET /api/projects/{id}/qa/summary.
 * Null when nothing has been run yet. Use dashboardMetrics.computeQaSummary() for the pass rate.
 */
export function summarizeTestResults(testCases, results) {
  if (results.length === 0) return null

  const latest = latestResultByCase(results)
  const counts = { passed: 0, failed: 0, blocked: 0, notRun: 0 }
  for (const testCase of testCases) {
    const status = latest[testCase.id]?.status
    if (status) counts[status] += 1
    else counts.notRun += 1
  }
  const lastRunAt = results.reduce((newest, result) => (result.executedAt > newest ? result.executedAt : newest), '')

  return { ...counts, lastRunAt }
}

/** What happened to the failed cases: fixed and waiting for QA, still being fixed, or not handed off. */
export function summarizeFailures(rows) {
  const failed = rows.filter((row) => row.status === 'failed')
  return {
    readyForRetestCount: failed.filter((row) => row.readyForRetest).length,
    awaitingFixCount: failed.filter((row) => row.bugTask && !row.readyForRetest).length,
    withoutBugCount: failed.filter((row) => !row.bugTask).length,
  }
}

/** Suite names in alphabetical order. */
export function listSuites(testCases) {
  return [...new Set(testCases.map((testCase) => testCase.suite))].sort((a, b) => a.localeCompare(b))
}

function matchesResult(row, result) {
  if (!result) return true
  if (result === 'retest') return row.readyForRetest
  return row.status === result
}

export function filterTestCaseRows(rows, filters) {
  const needle = (filters.q ?? '').trim().toLowerCase()
  return rows.filter(
    (row) =>
      (!needle || row.title.toLowerCase().includes(needle) || row.key.toLowerCase().includes(needle)) &&
      (!filters.suite || row.suite === filters.suite) &&
      matchesResult(row, filters.result),
  )
}

/** [{ suite, rows }] with suites in alphabetical order and cases by key (TC-9 before TC-10). */
export function groupRowsBySuite(rows) {
  return listSuites(rows).map((suite) => ({
    suite,
    rows: rows.filter((row) => row.suite === suite).sort(byKey),
  }))
}
