import { describe, expect, it } from 'vitest'
import {
  agendaSummary,
  callStartedLabel,
  currentOrNext,
  flattenOccurrences,
  formatDuration,
  invitedLabel,
  isLive,
  repeatLabel,
  ticketMeetingTitle,
  zoneNote,
} from './meetings.js'
import { MEETING_TITLE_MAX } from './meetingValidation.js'

const standup = {
  id: 'mtg-1',
  title: 'Daily standup',
  startsAt: '2026-11-02T01:30:00Z',
  timeZone: 'Asia/Manila',
  durationMinutes: 15,
  repeat: 'weekdays',
  allMembers: true,
  attendeeIds: [],
  occurrences: ['2026-12-03T01:30:00.000Z', '2026-12-04T01:30:00.000Z'],
}
const review = {
  id: 'mtg-2',
  title: 'Review',
  startsAt: '2026-11-05T13:00:00Z',
  timeZone: 'Europe/Berlin',
  durationMinutes: 45,
  repeat: 'weekly',
  allMembers: false,
  attendeeIds: ['u-1', 'u-2'],
  occurrences: ['2026-12-03T13:00:00.000Z'],
}

describe('showing meetings', () => {
  it('lists every occurrence in time order, without cancelled meetings', () => {
    const list = flattenOccurrences([review, standup, { ...standup, id: 'gone', cancelledAt: '2026-12-01T00:00:00Z' }])
    expect(list.map((item) => item.key)).toEqual([
      'mtg-1@2026-12-03T01:30:00.000Z',
      'mtg-2@2026-12-03T13:00:00.000Z',
      'mtg-1@2026-12-04T01:30:00.000Z',
    ])
    expect(list[0].endsAt).toBe('2026-12-03T01:45:00.000Z')
  })

  it('finds what is on now, else next', () => {
    const list = flattenOccurrences([standup, review])
    expect(isLive(list[0], Date.parse('2026-12-03T01:40:00Z'))).toBe(true)
    expect(currentOrNext(list, Date.parse('2026-12-03T01:40:00Z')).key).toBe(list[0].key)
    expect(currentOrNext(list, Date.parse('2026-12-03T01:45:00Z')).key).toBe(list[1].key)
    expect(currentOrNext(list, Date.parse('2026-12-05T00:00:00Z'))).toBeNull()
  })

  it('describes repeats, lengths, zones and who is invited', () => {
    expect(repeatLabel(standup)).toBe('Every weekday')
    expect(repeatLabel(review)).toBe('Every Thursday')
    expect(repeatLabel({ ...review, repeat: 'none' })).toBe('Once')
    expect(formatDuration(15)).toBe('15 min')
    expect(formatDuration(90)).toBe('1 h 30 min')
    expect(formatDuration(120)).toBe('2 h')
    expect(zoneNote(review, review.occurrences[0], 'Asia/Manila')).toBe('2:00 PM in Europe/Berlin')
    expect(zoneNote(standup, standup.occurrences[0], 'Asia/Manila')).toBe('')
    expect(invitedLabel(standup)).toBe('Everyone on the project')
    expect(invitedLabel(review)).toBe('2 people')
  })

  it('says who started a call and when, for an hour', () => {
    const call = { startedBy: 'u-2', startedByName: 'Priya Natarajan', startedAt: '2026-12-03T01:30:00Z' }
    const at = (text) => ({ userId: 'u-1', now: Date.parse(text) })
    expect(callStartedLabel(call, at('2026-12-03T01:30:20Z'))).toBe('Priya Natarajan started a call just now')
    expect(callStartedLabel(call, at('2026-12-03T01:35:00Z'))).toBe('Priya Natarajan started a call 5 min ago')
    expect(callStartedLabel({ ...call, startedBy: 'u-1' }, at('2026-12-03T01:35:00Z'))).toBe('You started a call 5 min ago')
    expect(callStartedLabel(call, at('2026-12-03T02:30:00Z'))).toBe('')
    expect(callStartedLabel(null)).toBe('')
  })

  it('suggests a title for a meeting about a ticket, within the title limit', () => {
    expect(ticketMeetingTitle({ key: 'WEB-147', title: 'Billing address autocomplete returns duplicate entries' }))
      .toBe('WEB-147: Billing address autocomplete returns duplicate entries')
    expect(ticketMeetingTitle({ key: 'WEB-1', title: '  Fix\n the   login ' })).toBe('WEB-1: Fix the login')
    const long = ticketMeetingTitle({ key: 'WEB-142', title: 'Build a responsive invoice history page '.repeat(4) })
    expect(long).toHaveLength(MEETING_TITLE_MAX)
    expect(long.endsWith('…')).toBe(true)
    expect(long.startsWith('WEB-142: Build a responsive')).toBe(true)
  })

  it('sums up an agenda: how many items and the minutes they have', () => {
    expect(agendaSummary({ agendaItems: [] })).toBe('')
    expect(agendaSummary({})).toBe('')
    expect(agendaSummary({ agendaItems: [{ title: 'One', durationMinutes: null }] })).toBe('1 item')
    expect(
      agendaSummary({
        agendaItems: [
          { title: 'a', durationMinutes: 10 },
          { title: 'b', durationMinutes: 15 },
          { title: 'c', durationMinutes: null },
          { title: 'd', durationMinutes: 50 },
        ],
      }),
    ).toBe('4 items · 1 h 15 min')
  })
})
