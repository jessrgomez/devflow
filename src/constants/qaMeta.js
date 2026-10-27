/*
 * Display metadata for QA Center results, kept in one place like taskMeta.js
 * so every screen labels a result the same way.
 */

/** Results a tester can record. Each has an icon, so color is never the only signal. */
export const TEST_RESULT_STATUSES = [
  { key: 'passed', label: 'Passed', tone: 'teal', icon: 'check-circle' },
  { key: 'failed', label: 'Failed', tone: 'red', icon: 'x-circle' },
  { key: 'blocked', label: 'Blocked', tone: 'amber', icon: 'ban' },
]

/** A test case with no results yet. */
export const NOT_RUN = { key: 'not_run', label: 'Not run', tone: 'neutral', icon: 'circle-dashed' }

/** Task statuses that mean "the fix is ready for QA" for a bug linked to a failed test. */
export const FIX_READY_STATUSES = ['qa', 'done']

/** Options for the result filter. "Ready for retest" is a subset of failed. */
export const RESULT_FILTERS = [
  { key: 'retest', label: 'Ready for retest' },
  { key: 'failed', label: 'Failed' },
  { key: 'blocked', label: 'Blocked' },
  { key: 'not_run', label: 'Not run' },
  { key: 'passed', label: 'Passed' },
]

export function getResultMeta(key) {
  return TEST_RESULT_STATUSES.find((item) => item.key === key) ?? NOT_RUN
}
