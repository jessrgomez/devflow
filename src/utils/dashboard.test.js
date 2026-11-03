import { describe, expect, it } from 'vitest'
import { DASHBOARD_FOCUS, dashboardFocus, showsTeamWorkload } from './dashboardFocus.js'
import { computeTaskSummary, computeTeamWorkload, selectMyInReview, selectQaQueue } from './dashboardMetrics.js'

const NOW = new Date(2026, 10, 3, 9, 0)

const task = (id, fields) => ({
  id,
  key: `WEB-${id}`,
  title: `Task ${id}`,
  type: 'task',
  status: 'todo',
  priority: 'medium',
  assigneeId: null,
  dueDate: null,
  storyPoints: null,
  updatedAt: `2026-11-0${id % 3 || 3}T08:00:00Z`,
  ...fields,
})

const TASKS = [
  task(1, { assigneeId: 'u-1', status: 'in_progress', dueDate: '2026-11-01', storyPoints: 3 }),
  task(2, { assigneeId: 'u-1', status: 'in_review', storyPoints: 2 }),
  task(3, { assigneeId: 'u-2', status: 'qa', type: 'bug', priority: 'low', updatedAt: '2026-11-01T08:00:00Z' }),
  task(4, { assigneeId: 'u-2', status: 'qa', priority: 'critical', updatedAt: '2026-11-02T08:00:00Z' }),
  task(5, { status: 'todo', type: 'bug', priority: 'high' }),
  task(6, { assigneeId: 'u-1', status: 'done' }),
]

describe('dashboard focus', () => {
  it('puts each role’s work first', () => {
    expect(dashboardFocus('admin', 'tech_lead')).toBe(DASHBOARD_FOCUS.ADMIN)
    expect(dashboardFocus('manager', null)).toBe(DASHBOARD_FOCUS.LEAD)
    expect(dashboardFocus('member', 'project_manager')).toBe(DASHBOARD_FOCUS.LEAD)
    expect(dashboardFocus('member', 'team_lead')).toBe(DASHBOARD_FOCUS.LEAD)
    expect(dashboardFocus('member', 'tech_lead')).toBe(DASHBOARD_FOCUS.LEAD)
    expect(dashboardFocus('member', 'frontend_developer')).toBe(DASHBOARD_FOCUS.DEVELOPER)
    expect(dashboardFocus('member', 'backend_developer')).toBe(DASHBOARD_FOCUS.DEVELOPER)
    expect(dashboardFocus('member', null)).toBe(DASHBOARD_FOCUS.DEVELOPER)
    expect(dashboardFocus('member', 'qa_engineer')).toBe(DASHBOARD_FOCUS.QA)
    expect(dashboardFocus('member', 'ui_ux_designer')).toBe(DASHBOARD_FOCUS.DESIGN)
  })

  it('keeps viewers read-only whatever their project role', () => {
    expect(dashboardFocus('viewer', 'tech_lead')).toBe(DASHBOARD_FOCUS.VIEWER)
    expect(showsTeamWorkload(DASHBOARD_FOCUS.VIEWER)).toBe(false)
    expect(showsTeamWorkload(DASHBOARD_FOCUS.LEAD)).toBe(true)
    expect(showsTeamWorkload(DASHBOARD_FOCUS.ADMIN)).toBe(true)
  })
})

describe('dashboard numbers', () => {
  it('counts the project’s and the person’s own work', () => {
    const summary = computeTaskSummary(TASKS, 'u-1', NOW)
    expect(summary).toMatchObject({
      openCount: 5,
      overdueCount: 1,
      unassignedCount: 1,
      awaitingQaCount: 2,
      bugsToVerifyCount: 1,
      myInProgressCount: 1,
      myInReviewCount: 1,
      myInQaCount: 0,
      myOpenBugCount: 0,
      myDoneCount: 1,
    })
  })

  it('shows open work per person, busiest first, and what nobody has', () => {
    const members = [
      { id: 'u-2', name: 'Priya' },
      { id: 'u-1', name: 'Alex' },
      { id: 'u-9', name: 'Zoe' },
    ]
    const workload = computeTeamWorkload(TASKS, members, NOW)
    expect(workload.unassignedCount).toBe(1)
    expect(workload.rows.map((row) => [row.user.name, row.openCount, row.share])).toEqual([
      ['Alex', 2, 100],
      ['Priya', 2, 100],
      ['Zoe', 0, 0],
    ])
    expect(workload.rows[0]).toMatchObject({ inProgressCount: 2, overdueCount: 1, openPoints: 5 })
    expect(workload.rows[1]).toMatchObject({ inQaCount: 2, overdueCount: 0 })
  })

  it('queues testing with bug fixes first, and lists someone’s work in review', () => {
    expect(selectQaQueue(TASKS).map((item) => item.id)).toEqual([3, 4])
    expect(selectMyInReview(TASKS, 'u-1').map((item) => item.id)).toEqual([2])
    expect(selectMyInReview(TASKS, 'u-2')).toEqual([])
  })
})
