/*
 * MOCK DATA (Phase 1 only). Replaced by GET /api/projects/{id}/qa/summary
 * once the QA Center exists (Phase 4). Counts are test cases in the
 * latest run. Projects without an entry have no test runs yet.
 */
import { hoursAgo } from './mockHelpers.js'

export const mockQaSummaries = [
  {
    projectId: 'p-web',
    passed: 182,
    failed: 9,
    blocked: 4,
    notRun: 21,
    lastRunAt: hoursAgo(2),
  },
  {
    projectId: 'p-pay',
    passed: 96,
    failed: 2,
    blocked: 0,
    notRun: 6,
    lastRunAt: hoursAgo(5),
  },
]
