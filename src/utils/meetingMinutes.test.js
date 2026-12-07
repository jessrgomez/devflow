import { describe, expect, it } from 'vitest'
import {
  contentForSave,
  dateOptionLabel,
  editableContent,
  emptyItem,
  initialMinutesDate,
  itemProgress,
  minutesStatusMeta,
  validateMinutes,
} from './meetingMinutes.js'
import { isMinutesLink } from './meetingLink.js'

const template = {
  title: 'Sprint review prep',
  date: '2026-12-03',
  startTime: '14:00',
  endTime: '14:45',
  timeZone: 'Europe/Berlin',
  organizerId: 'u-4',
  meetingType: 'bug_review',
  attendeeIds: ['u-4', 'u-1'],
  objectives: '',
  agenda: [{ title: 'Review the previous sprint', notes: 'What shipped' }],
  discussion: [],
  observations: [],
  decisions: [],
  actionItems: [],
  nextMeetingDate: '2026-12-10',
  nextMeetingTime: '14:00',
  nextMeetingNote: '',
}

describe('editing minutes', () => {
  it('copies content so the form can change it freely', () => {
    const form = editableContent(template)
    form.attendeeIds.push('u-2')
    form.agenda[0].title = 'Changed'
    expect(template.attendeeIds).toEqual(['u-4', 'u-1'])
    expect(template.agenda[0].title).toBe('Review the previous sprint')
    expect(editableContent({}).actionItems).toEqual([])
  })

  it('sends trimmed content, blanks included (the API drops them, keeping its error positions the form’s)', () => {
    const form = editableContent(template)
    form.title = '  Sprint review prep  '
    form.decisions = [' Ship on Monday ', '', '   ']
    form.agenda.push({ title: ' ', notes: '' })
    form.actionItems = [
      { ...emptyItem(), title: ' Fix Safari ', ownerId: 'u-3', dueDate: '' },
      emptyItem(),
    ]
    form.attendeeIds = ['u-1', 'u-1']
    const content = contentForSave(form)
    expect(content.title).toBe('Sprint review prep')
    expect(content.decisions).toEqual(['Ship on Monday', '', ''])
    expect(content.agenda).toHaveLength(2)
    expect(content.actionItems[0]).toEqual({
      id: null, title: 'Fix Safari', description: '', ownerId: 'u-3', priority: 'medium', dueDate: null, status: 'open', taskId: null,
    })
    expect(content.actionItems[1].title).toBe('')
    expect(content.attendeeIds).toEqual(['u-1'])
    expect(content).not.toHaveProperty('date') // the meeting's own, set by the server
  })

  it('explains problems by field, as the API does', () => {
    const form = editableContent(template)
    form.title = ''
    form.startTime = '15:00'
    form.endTime = '14:00'
    form.agenda = [{ title: '', notes: 'Notes without a topic' }]
    form.actionItems = [{ ...emptyItem(), ownerId: 'u-3' }]
    form.nextMeetingDate = '2026-12-01'
    expect(Object.keys(validateMinutes(form)).sort()).toEqual([
      'actionItems.0.title',
      'agenda.0.title',
      'endTime',
      'nextMeetingDate',
      'title',
    ])
    expect(validateMinutes(editableContent(template))).toEqual({})
  })
})

describe('the minutes list', () => {
  const dates = [
    { date: '2026-12-10', minutes: null, files: [] },
    { date: '2026-12-03', minutes: null, files: [] },
    { date: '2026-11-26', minutes: { status: 'revised', revision: 2 }, files: [] },
    { date: '2026-11-19', minutes: null, files: [{ name: 'minutes.pdf' }] },
  ]

  it('labels each date with what it has', () => {
    expect(dateOptionLabel(dates[0], '2026-12-07')).toBe('Thu, Dec 10 · next')
    expect(dateOptionLabel(dates[2], '2026-12-07')).toBe('Thu, Nov 26 · Revised (rev. 2)')
    expect(dateOptionLabel(dates[3], '2026-12-07')).toBe('Thu, Nov 19 · Document')
    expect(minutesStatusMeta('published').label).toBe('Published')
  })

  it('opens the date asked for, else the latest with minutes, else the latest it met', () => {
    expect(initialMinutesDate(dates, '2026-11-19', '2026-12-07')).toBe('2026-11-19')
    expect(initialMinutesDate(dates, '2026-01-01', '2026-12-07')).toBe('2026-11-26')
    expect(initialMinutesDate(dates.slice(0, 2), null, '2026-12-07')).toBe('2026-12-03')
    expect(initialMinutesDate([], null, '2026-12-07')).toBeNull()
  })

  it('shows a linked task’s own status', () => {
    const tasks = { 't-142': { key: 'WEB-142', status: 'in_review' } }
    expect(itemProgress({ id: 'a', taskId: 't-142', status: 'open' }, {}, tasks)).toEqual({
      status: 'in_review',
      followsTask: true,
      label: 'In review',
    })
    expect(itemProgress({ id: 'a', taskId: null, status: 'open' }, { a: { status: 'done' } }, tasks).label).toBe('Done')
    // A linked task the viewer can't see: the item's own status.
    expect(itemProgress({ id: 'b', taskId: 't-999', status: 'open' }, {}, tasks).followsTask).toBe(false)
  })
})

describe('DevFlow Bot’s minutes link in Team Chat', () => {
  it('accepts only a link to a meeting’s minutes inside DevFlow', () => {
    expect(isMinutesLink('/meetings/WEB?meeting=mtg-web-review&minutes=2026-12-03')).toBe(true)
    for (const url of [
      'https://evil.example/meetings/WEB?meeting=x&minutes=2026-12-03',
      '//evil.example/meetings/WEB?meeting=x&minutes=2026-12-03',
      '/meetings/WEB?meeting=x&minutes=2026-12-03&next=https://evil.example',
      'javascript:alert(1)',
      '/settings',
      null,
    ]) {
      expect(isMinutesLink(url)).toBe(false)
    }
  })
})
