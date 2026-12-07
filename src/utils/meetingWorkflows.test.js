import { describe, expect, it } from 'vitest'
import {
  agendaTemplate,
  decisionChangesText,
  defaultSprint,
  filterMeetings,
  filterReviewedBugs,
  invites,
  meetingTypeFields,
  meetingTypeOf,
  myUpdate,
  passRateText,
  replacesAgenda,
  sprintPercent,
  standupForm,
  standupTaskOptions,
  validateMeetingType,
} from './meetingWorkflows.js'

const standup = { id: 'm1', meetingType: 'standup', allMembers: true, attendeeIds: [] }
const review = { id: 'm2', meetingType: 'bug_review', allMembers: false, attendeeIds: ['u-2'] }
const plain = { id: 'm3', allMembers: false, attendeeIds: ['u-1'] }

describe('meeting kinds and views', () => {
  it('treats meetings without a kind as plain ones', () => {
    expect(meetingTypeOf(plain)).toBe('general')
    expect(meetingTypeOf(standup)).toBe('standup')
  })

  it('knows who is invited', () => {
    expect(invites(standup, 'u-1', ['u-1', 'u-2'])).toBe(true)
    expect(invites(standup, 'u-9', ['u-1'])).toBe(false)
    expect(invites(review, 'u-1', ['u-1', 'u-2'])).toBe(false)
    expect(invites(review, null, ['u-1'])).toBe(false)
  })

  it('filters the Meetings page by view', () => {
    const all = [standup, review, plain]
    expect(filterMeetings(all, 'all')).toEqual(all)
    expect(filterMeetings(all, 'mine', { userId: 'u-1', memberIds: ['u-1', 'u-2'] })).toEqual([standup, plain])
    expect(filterMeetings(all, 'bug_review')).toEqual([review])
    expect(filterMeetings(all, 'sprint_review')).toEqual([])
  })
})

describe('the meeting form', () => {
  it('starts a kind with its agenda and never overwrites one that was typed', () => {
    expect(agendaTemplate('standup').map((item) => item.title)).toEqual([
      'Yesterday’s accomplishments',
      'Today’s planned work',
      'Blockers and dependencies',
      'Assistance required',
    ])
    expect(agendaTemplate('general')).toEqual([])
    expect(replacesAgenda([], 'general')).toBe(true)
    expect(replacesAgenda(agendaTemplate('standup'), 'standup')).toBe(true)
    const edited = agendaTemplate('standup')
    edited[1].minutes = '5'
    expect(replacesAgenda(edited, 'standup')).toBe(false)
    expect(replacesAgenda([{ title: 'Mine', description: '', minutes: '' }], 'general')).toBe(false)
  })

  it('sends a sprint only for a Sprint Review and checks it', () => {
    expect(meetingTypeFields({ meetingType: 'standup', sprintId: 's-1' })).toEqual({ meetingType: 'standup', sprintId: null })
    expect(meetingTypeFields({ meetingType: 'sprint_review', sprintId: 's-1' })).toEqual({
      meetingType: 'sprint_review',
      sprintId: 's-1',
    })
    expect(meetingTypeFields({})).toEqual({ meetingType: 'general', sprintId: null })
    const sprints = [{ id: 's-1' }]
    expect(validateMeetingType({ meetingType: 'sprint_review', sprintId: '' }, sprints).sprintId).toBe('Choose the sprint to review.')
    expect(validateMeetingType({ meetingType: 'sprint_review', sprintId: 's-9' }, sprints).sprintId).toBe(
      'Choose a sprint of this project.',
    )
    expect(validateMeetingType({ meetingType: 'sprint_review', sprintId: '' }, []).sprintId).toContain('no sprints yet')
    expect(validateMeetingType({ meetingType: 'sprint_review', sprintId: 's-1' }, sprints)).toEqual({})
    expect(validateMeetingType({ meetingType: 'standup' }, [])).toEqual({})
  })

  it('suggests the running sprint, else the latest', () => {
    const sprints = [
      { id: 's-3', startDate: '2026-12-10', endDate: '2026-12-24' },
      { id: 's-2', startDate: '2026-11-26', endDate: '2026-12-09' },
    ]
    expect(defaultSprint(sprints, new Date(2026, 11, 4))).toBe('s-2')
    expect(defaultSprint(sprints, new Date(2027, 0, 4))).toBe('s-3')
    expect(defaultSprint([], new Date())).toBe('')
  })
})

describe('Daily Standup', () => {
  it('finds your update and fills the form from it', () => {
    const update = {
      userId: 'u-1',
      yesterday: 'Table',
      today: 'Sorting',
      notes: '',
      needsHelp: true,
      completedTasks: [{ taskId: 't-1' }],
      todayTasks: [{ taskId: 't-2' }],
    }
    expect(myUpdate({ updates: [update] }, 'u-1')).toBe(update)
    expect(myUpdate({ updates: [update] }, 'u-2')).toBeNull()
    expect(standupForm(update)).toEqual({
      yesterday: 'Table',
      today: 'Sorting',
      notes: '',
      needsHelp: true,
      completedTaskIds: ['t-1'],
      todayTaskIds: ['t-2'],
    })
    expect(standupForm(null).completedTaskIds).toEqual([])
  })

  it('offers your own tasks first and never a draft that is only on the phone', () => {
    const tasks = [
      { id: 'a', assigneeId: 'u-2' },
      { id: 'b', assigneeId: 'u-1' },
      { id: 'c', assigneeId: 'u-1', localDraft: true },
    ]
    expect(standupTaskOptions(tasks, 'u-1').map((task) => task.id)).toEqual(['b', 'a'])
  })
})

describe('Bug Review and Sprint Review', () => {
  it('filters the bugs under review', () => {
    const bugs = [
      { key: 'A', status: 'open', severity: 'critical', reopenCount: 0 },
      { key: 'B', status: 'in_progress', severity: 'minor', reopenCount: 2 },
    ]
    expect(filterReviewedBugs(bugs, { status: 'open' }).map((bug) => bug.key)).toEqual(['A'])
    expect(filterReviewedBugs(bugs, { status: 'reopened' }).map((bug) => bug.key)).toEqual(['B'])
    expect(filterReviewedBugs(bugs, { severity: 'critical' }).map((bug) => bug.key)).toEqual(['A'])
    expect(filterReviewedBugs(bugs, {})).toHaveLength(2)
  })

  it('says what applying a decision changes', () => {
    expect(decisionChangesText(['severity', 'priority', 'assignee'])).toBe('severity, priority and developer')
    expect(decisionChangesText(['triage'])).toBe('triage it')
    expect(decisionChangesText([])).toBe('')
  })

  it('never divides by nothing', () => {
    expect(sprintPercent({ total: 0, done: 0 })).toBeNull()
    expect(sprintPercent({ total: 8, done: 2 })).toBe(25)
    expect(passRateText({ passRate: null, passed: 0, executed: 0 })).toBe('No tests run yet')
    expect(passRateText({ passRate: 75, passed: 3, executed: 4 })).toBe('75% (3 of 4 executed)')
  })
})
