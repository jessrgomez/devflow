import { describe, expect, it } from 'vitest'
import {
  agendaFormItems,
  agendaTotal,
  dateAndTimeIn,
  isValidTimeZone,
  moveAgendaItem,
  parseAgendaMinutes,
  startInstant,
  toMeetingPayload,
  validateCallLink,
  validateMeetingForm,
} from './meetingValidation.js'

const NOW = Date.parse('2026-12-02T08:00:00Z')

const valid = (overrides = {}) => ({
  title: 'Daily standup',
  agenda: '',
  date: '2026-12-07',
  time: '09:30',
  timeZone: 'Asia/Manila',
  durationMinutes: 15,
  repeat: 'weekdays',
  allMembers: true,
  attendeeIds: [],
  url: '',
  agendaItems: [],
  ...overrides,
})

describe('meeting form', () => {
  it('accepts a complete form', () => {
    expect(validateMeetingForm(valid(), { now: NOW })).toEqual({})
  })

  it('uses the API’s messages for each field', () => {
    const errors = validateMeetingForm(
      valid({ title: ' ', date: '', timeZone: '+08:00', durationMinutes: 600, repeat: 'daily', allMembers: false }),
      { now: NOW },
    )
    expect(errors).toEqual({
      title: 'Enter a title.',
      startsAt: 'Choose a date and time.',
      timeZone: 'Choose a time zone.',
      durationMinutes: 'Choose a length between 5 minutes and 8 hours.',
      repeat: 'Choose how often it repeats.',
      attendeeIds: 'Choose who’s invited.',
    })
    expect(validateMeetingForm(valid({ title: 'Hi' }), { now: NOW }).title).toBe('Use at least 3 characters.')
    expect(validateMeetingForm(valid({ title: 'x'.repeat(81) }), { now: NOW }).title).toBe(
      'Keep the title under 80 characters.',
    )
    expect(validateMeetingForm(valid({ agenda: 'x'.repeat(2001) }), { now: NOW }).agenda).toBe(
      'Keep the description under 2000 characters.',
    )
    expect(validateMeetingForm(valid({ date: '2026-02-30' }), { now: NOW }).startsAt).toBe('Enter a valid date and time.')
  })

  it('checks the time, the weekday and who is invited', () => {
    expect(validateMeetingForm(valid({ date: '2026-12-01' }), { now: NOW }).startsAt).toBe(
      'Choose a time that hasn’t passed.',
    )
    // An old repeating meeting keeps its first start when only its title changes.
    expect(validateMeetingForm(valid({ date: '2026-11-02' }), { now: NOW, timeChanged: false })).toEqual({})
    // Saturday 5 December in Manila.
    expect(validateMeetingForm(valid({ date: '2026-12-05' }), { now: NOW }).startsAt).toBe(
      'A weekday meeting starts on a weekday.',
    )
    expect(validateMeetingForm(valid({ date: '2026-12-05', repeat: 'weekly' }), { now: NOW })).toEqual({})
    expect(
      validateMeetingForm(valid({ allMembers: false, attendeeIds: ['u-1', 'u-7'] }), { now: NOW, memberIds: ['u-1'] })
        .attendeeIds,
    ).toBe('Choose people from this project.')
    expect(validateMeetingForm(valid({ url: 'https://evil.example/x' }), { now: NOW }).url).toBe(
      'Use a Google Meet, Microsoft Teams, Zoom or Jitsi link.',
    )
  })

  it('sends the start as an instant with the zone', () => {
    const payload = toMeetingPayload(valid({ title: ' Standup ', url: ' https://meet.jit.si/standup ' }))
    expect(payload).toEqual({
      title: 'Standup',
      agenda: '',
      startsAt: '2026-12-07T01:30:00.000Z',
      timeZone: 'Asia/Manila',
      durationMinutes: 15,
      repeat: 'weekdays',
      allMembers: true,
      attendeeIds: [],
      url: 'https://meet.jit.si/standup',
      agendaItems: [],
    })
    expect(toMeetingPayload(valid({ allMembers: false, attendeeIds: ['u-1'] })).attendeeIds).toEqual(['u-1'])
    expect(toMeetingPayload(valid()).url).toBeNull()
  })

  it('reads and writes the date and time fields in the meeting’s zone', () => {
    expect(startInstant({ date: '2026-12-07', time: '14:00', timeZone: 'Europe/Berlin' })).toBe(
      Date.parse('2026-12-07T13:00:00Z'),
    )
    expect(startInstant({ date: '2026-12-07', time: '25:00', timeZone: 'UTC' })).toBeNull()
    expect(dateAndTimeIn('2026-12-07T01:30:00Z', 'Asia/Manila')).toEqual({ date: '2026-12-07', time: '09:30' })
    expect(isValidTimeZone('America/Argentina/Buenos_Aires')).toBe(true)
    expect(isValidTimeZone('Mars/Olympus')).toBe(false)
  })

  it('checks the project’s call link field', () => {
    expect(validateCallLink('')).toBe('')
    expect(validateCallLink(' https://zoom.us/j/1 ')).toBe('')
    expect(validateCallLink('http://zoom.us/j/1')).toBe('Enter a full link, starting with https://')
  })
})

describe('meeting agenda', () => {
  const item = (title, minutes = '', description = '') => ({ title, description, minutes })

  it('is optional, and each item needs only a title', () => {
    expect(validateMeetingForm(valid({ agendaItems: [] }), { now: NOW })).toEqual({})
    expect(validateMeetingForm(valid({ agendaItems: [item('Review blockers')] }), { now: NOW })).toEqual({})
    expect(validateMeetingForm(valid({ agendaItems: [item('  Plan  ', ' 15 ', '  Who takes what ')] }), { now: NOW })).toEqual({})
  })

  it('uses the API’s messages for each item, by its position', () => {
    const errors = validateMeetingForm(
      valid({
        agendaItems: [
          item('   ', '0'),
          item('t'.repeat(121), '-5', 'd'.repeat(1001)),
          item('Fine', '481'),
          item('Half', '12.5'),
          item('Text', 'ten'),
        ],
      }),
      { now: NOW },
    )
    expect(errors).toEqual({
      'agendaItems.0.title': 'Enter a title for this item.',
      'agendaItems.0.durationMinutes': 'Use between 1 and 480 minutes.',
      'agendaItems.1.title': 'Keep the title under 120 characters.',
      'agendaItems.1.description': 'Keep the details under 1000 characters.',
      'agendaItems.1.durationMinutes': 'Use between 1 and 480 minutes.',
      'agendaItems.2.durationMinutes': 'Use between 1 and 480 minutes.',
      'agendaItems.3.durationMinutes': 'Enter whole minutes, like 10.',
      'agendaItems.4.durationMinutes': 'Enter whole minutes, like 10.',
    })
    const many = Array.from({ length: 21 }, (_, i) => item(`Item ${i}`))
    expect(validateMeetingForm(valid({ agendaItems: many }), { now: NOW }).agendaItems).toBe(
      'An agenda can have up to 20 items.',
    )
  })

  it('accepts items right at the limits', () => {
    const twenty = Array.from({ length: 20 }, (_, i) => item(`Item ${i}`))
    expect(validateMeetingForm(valid({ agendaItems: twenty }), { now: NOW })).toEqual({})
    const edges = [item('t'.repeat(120), '1', 'd'.repeat(1000)), item('Last', '480')]
    expect(validateMeetingForm(valid({ agendaItems: edges }), { now: NOW })).toEqual({})
    expect(validateMeetingForm(valid({ agendaItems: [item('Big', '3000000000')] }), { now: NOW })).toEqual({
      'agendaItems.0.durationMinutes': 'Use between 1 and 480 minutes.',
    })
  })

  it('reads minutes as typed', () => {
    expect(parseAgendaMinutes('')).toEqual({ valid: true, value: null })
    expect(parseAgendaMinutes('  ')).toEqual({ valid: true, value: null })
    expect(parseAgendaMinutes(' 10 ')).toEqual({ valid: true, value: 10 })
    expect(parseAgendaMinutes('-5')).toEqual({ valid: true, value: -5 })
    expect(parseAgendaMinutes('1e2')).toEqual({ valid: false, value: null })
    expect(parseAgendaMinutes('10 min')).toEqual({ valid: false, value: null })
  })

  it('sends the items trimmed, in order, with minutes as numbers or null', () => {
    const payload = toMeetingPayload(
      valid({ agendaItems: [item(' Review the previous sprint ', ' 10 ', ' What shipped '), item('Review blockers')] }),
    )
    expect(payload.agendaItems).toEqual([
      { title: 'Review the previous sprint', description: 'What shipped', durationMinutes: 10 },
      { title: 'Review blockers', description: '', durationMinutes: null },
    ])
  })

  it('turns a meeting’s items into form items and back', () => {
    const fromApi = [
      { title: 'Refund queue', description: 'Older than two days', durationMinutes: null },
      { title: 'On-call handover', description: '', durationMinutes: 5 },
    ]
    const formItems = agendaFormItems(fromApi)
    expect(formItems).toEqual([
      { title: 'Refund queue', description: 'Older than two days', minutes: '' },
      { title: 'On-call handover', description: '', minutes: '5' },
    ])
    expect(toMeetingPayload(valid({ agendaItems: formItems })).agendaItems).toEqual(fromApi)
    expect(agendaFormItems()).toEqual([])
    expect(agendaFormItems(null)).toEqual([])
  })

  it('moves an item up or down, and not past either end', () => {
    const list = ['a', 'b', 'c', 'd']
    expect(moveAgendaItem(list, 2, -1)).toEqual(['a', 'c', 'b', 'd'])
    expect(moveAgendaItem(list, 0, 1)).toEqual(['b', 'a', 'c', 'd'])
    expect(moveAgendaItem(list, 0, -1)).toEqual(list)
    expect(moveAgendaItem(list, 3, 1)).toEqual(list)
    expect(list).toEqual(['a', 'b', 'c', 'd']) // a copy: the list itself doesn't change
  })

  it('adds up the minutes and says when the agenda is longer than the meeting', () => {
    expect(agendaTotal([item('a', '10'), item('b', ''), item('c', 'x'), item('d', '20')], 45)).toEqual({ total: 30, over: false })
    expect(agendaTotal([item('a', '30'), item('b', '20')], 45)).toEqual({ total: 50, over: true })
    expect(agendaTotal([], 30)).toEqual({ total: 0, over: false })
  })
})
