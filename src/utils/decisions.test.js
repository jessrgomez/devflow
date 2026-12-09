import { describe, expect, it } from 'vitest'
import {
  DECISION_LIMITS,
  decisionForm,
  decisionOptionLabel,
  decisionQuery,
  hasFilters,
  meetingOptions,
  replacementOptions,
  sourceLabel,
  statusChoices,
  statusCounts,
  statusMeta,
  toDecisionPayload,
  toStatusPayload,
  todayIso,
  validateDecision,
  validateStatusChange,
} from './decisions.js'

const manual = {
  id: 'dec-1',
  number: 1,
  title: 'Use Stripe for card payments',
  rationale: 'Lower fees',
  decidedOn: '2026-11-26',
  deciderIds: ['u-4', 'u-1'],
  source: 'manual',
  meetingId: null,
  meetingTitle: null,
  status: 'active',
  statusReason: '',
  supersededBy: null,
  tasks: [{ id: 't-142', key: 'WEB-142', title: 'Invoice history', type: 'story', status: 'in_progress' }],
}
const fromMinutes = {
  ...manual,
  id: 'dec-2',
  number: 2,
  title: 'Ship 2.14 on Monday',
  source: 'minutes',
  meetingId: 'mtg-web-review',
  meetingTitle: 'Sprint review prep',
  occurrenceDate: '2026-11-26',
  minutesRevision: 2,
  tasks: [],
}
const withdrawn = { ...fromMinutes, id: 'dec-3', number: 3, status: 'withdrawn' }
const reversed = { ...manual, id: 'dec-4', number: 4, status: 'reversed', statusReason: 'Too often' }

describe('decision log', () => {
  it('names statuses with a tone, and survives an unknown one', () => {
    expect(statusMeta('superseded')).toMatchObject({ label: 'Superseded', tone: 'amber' })
    expect(statusMeta('later')).toEqual({ value: 'later', label: 'later', tone: 'neutral' })
  })

  it('formats today as a local date', () => {
    expect(todayIso(new Date(2026, 0, 5, 23, 30))).toBe('2026-01-05')
  })

  it('sends only the filters that are set', () => {
    expect(decisionQuery({ q: '  fees ', status: ['active', 'superseded'], source: '', from: '2026-11-01' })).toEqual({
      q: 'fees',
      status: 'active,superseded',
      from: '2026-11-01',
    })
    expect(decisionQuery({ status: 'reversed', meetingId: 'mtg-web-review', to: '2026-12-01' })).toEqual({
      status: 'reversed',
      meetingId: 'mtg-web-review',
      to: '2026-12-01',
    })
    expect(decisionQuery()).toEqual({})
    expect(hasFilters({ q: '   ' })).toBe(false)
    expect(hasFilters({ source: 'minutes' })).toBe(true)
  })

  it('lists the meetings decisions came from, once each, by title', () => {
    const other = { ...manual, meetingId: 'mtg-web-standup', meetingTitle: 'Daily standup' }
    expect(meetingOptions([fromMinutes, manual, other, withdrawn])).toEqual([
      { id: 'mtg-web-standup', title: 'Daily standup' },
      { id: 'mtg-web-review', title: 'Sprint review prep' },
    ])
  })

  it('says where a decision came from', () => {
    expect(sourceLabel(manual)).toBe('Recorded here')
    expect(sourceLabel({ ...manual, meetingTitle: 'Daily standup' })).toBe('Recorded here · decided in Daily standup')
    expect(sourceLabel(fromMinutes)).toBe('From the minutes of Sprint review prep (Thu, Nov 26, rev. 2)')
    expect(sourceLabel({ ...fromMinutes, minutesRevision: 1, meetingTitle: null, occurrenceDate: null })).toBe(
      'From meeting minutes',
    )
  })

  it('starts the form empty (dated today) or from the decision', () => {
    expect(decisionForm(null, '2026-12-09')).toEqual({
      title: '',
      rationale: '',
      decidedOn: '2026-12-09',
      deciderIds: [],
      taskIds: [],
      meetingId: '',
      supersedesId: '',
    })
    expect(decisionForm(manual)).toMatchObject({ title: manual.title, taskIds: ['t-142'], deciderIds: ['u-4', 'u-1'] })
  })

  it('checks the form as the API does', () => {
    const form = decisionForm(null, '2026-12-09')
    expect(validateDecision(form, { today: '2026-12-09' })).toEqual({ title: 'Say what was decided.' })
    expect(
      validateDecision(
        { ...form, title: 'x'.repeat(DECISION_LIMITS.title + 1), decidedOn: '2026-12-10', rationale: 'y'.repeat(4001) },
        { today: '2026-12-09' },
      ),
    ).toEqual({
      title: 'Keep the decision under 1000 characters.',
      decidedOn: 'A decision can’t be dated in the future.',
      rationale: 'Keep the rationale under 4000 characters.',
    })
    expect(validateDecision({ ...form, title: 'Ok', decidedOn: '' }).decidedOn).toBe('Choose the date it was decided.')
    expect(validateDecision({ ...form, title: 'Ok', decidedOn: '1999-12-31' }).decidedOn).toBe('Choose a date after 2000.')
    // A decision from the minutes: its title and date aren't the form's to check.
    expect(validateDecision({ ...decisionForm(fromMinutes), title: '' }, { fromMinutes: true })).toEqual({})
  })

  it('sends only what can change, and "replaces" only when recording', () => {
    const form = { ...decisionForm(manual), title: '  Use Stripe  ', meetingId: '', supersedesId: 'dec-9' }
    expect(toDecisionPayload(form)).toEqual({
      title: 'Use Stripe',
      rationale: 'Lower fees',
      decidedOn: '2026-11-26',
      deciderIds: ['u-4', 'u-1'],
      taskIds: ['t-142'],
      meetingId: null,
      supersedesId: 'dec-9',
    })
    expect(toDecisionPayload(form, { isNew: false })).not.toHaveProperty('supersedesId')
    expect(toDecisionPayload(decisionForm(fromMinutes), { fromMinutes: true, isNew: false })).toEqual({
      rationale: 'Lower fees',
      deciderIds: ['u-4', 'u-1'],
      taskIds: [],
    })
  })

  it('offers status changes, except for withdrawn decisions', () => {
    expect(statusChoices(manual).map((option) => option.value)).toEqual(['active', 'superseded', 'reversed'])
    expect(statusChoices(withdrawn)).toEqual([])
    expect(statusChoices(null)).toEqual([])
  })

  it('checks a status change as the API does', () => {
    expect(validateStatusChange({ status: 'reversed', reason: ' ' }, manual)).toEqual({
      reason: 'Say why the decision was reversed.',
    })
    expect(validateStatusChange({ status: 'superseded' }, manual)).toEqual({
      supersededById: 'Choose the decision that replaced it.',
    })
    expect(validateStatusChange({ status: 'active' }, manual)).toEqual({ status: '#1 is already active.' })
    expect(validateStatusChange({ status: 'reversed', reason: 'Too often' }, reversed)).toEqual({
      status: '#4 is already reversed.',
    })
    expect(validateStatusChange({ status: 'reversed', reason: 'Costs' }, reversed)).toEqual({})
    expect(validateStatusChange({ status: 'withdrawn' }, manual).status).toBe('Choose active, superseded or reversed.')
    expect(validateStatusChange({ status: 'superseded', supersededById: 'dec-2' }, manual)).toEqual({})
  })

  it('builds the status change body', () => {
    expect(toStatusPayload({ status: 'active', reason: 'left over', supersededById: 'dec-2' })).toEqual({
      status: 'active',
      reason: '',
      supersededById: null,
    })
    expect(toStatusPayload({ status: 'superseded', reason: ' Cheaper ', supersededById: 'dec-2' })).toEqual({
      status: 'superseded',
      reason: 'Cheaper',
      supersededById: 'dec-2',
    })
  })

  it('offers replacements: others not withdrawn, or active ones for a new decision, newest first', () => {
    const all = [manual, fromMinutes, withdrawn, reversed]
    expect(replacementOptions(all, manual).map((d) => d.number)).toEqual([4, 2])
    expect(replacementOptions(all).map((d) => d.number)).toEqual([2, 1])
  })

  it('labels options and counts statuses', () => {
    expect(decisionOptionLabel(manual)).toBe('#1 Use Stripe for card payments')
    expect(decisionOptionLabel({ number: 5, title: 'a '.repeat(60) }, 20)).toHaveLength(20)
    expect(statusCounts([manual, fromMinutes, withdrawn, reversed])).toEqual({
      active: 2,
      superseded: 0,
      reversed: 1,
      withdrawn: 1,
    })
  })
})
