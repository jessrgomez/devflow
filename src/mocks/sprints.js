/*
 * MOCK DATA (Phase 1 only). Replaced by GET /api/projects/{id}/sprints/current.
 * Sprint progress is calculated from the sprint's tasks, not stored here.
 */
import { dateFromToday } from './mockHelpers.js'

export const mockSprints = [
  {
    id: 's-web-14',
    projectId: 'p-web',
    name: 'Sprint 14',
    goal: 'Ship invoice history and stabilize checkout',
    startDate: dateFromToday(-6),
    endDate: dateFromToday(7),
  },
  {
    id: 's-pay-6',
    projectId: 'p-pay',
    name: 'Sprint 6',
    goal: 'Harden refunds and webhook reliability',
    startDate: dateFromToday(-3),
    endDate: dateFromToday(10),
  },
]
