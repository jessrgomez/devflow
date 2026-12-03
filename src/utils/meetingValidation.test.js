import { describe, expect, it } from 'vitest'
import {
  dateAndTimeIn,
  isValidTimeZone,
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
      'Keep the agenda under 2000 characters.',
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
