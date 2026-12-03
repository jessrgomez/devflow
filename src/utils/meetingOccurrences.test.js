import { describe, expect, it } from 'vitest'
import table from '../../backend/src/test/resources/meeting-occurrences.json'
import { isWeekdayIn, MAX_OCCURRENCES, nextOccurrence, occurrencesBetween, wallClock, zonedTime } from './meetingOccurrences.js'

const iso = (text) => new Date(text).toISOString()

describe('meeting occurrences', () => {
  it('matches the shared table (backend MeetingOccurrencesTest)', () => {
    expect(table.cases.length).toBeGreaterThan(10)
    for (const row of table.cases) {
      const actual = occurrencesBetween(row.firstStart, row.zone, row.repeat, row.duration, row.from, row.to)
      expect(actual, row.note).toEqual(row.expected.map(iso))
    }
  })

  it('finds the next occurrence', () => {
    const first = '2026-11-02T01:30:00Z' // Monday, 9:30 in Manila
    expect(nextOccurrence(first, 'Asia/Manila', 'weekdays', '2026-12-05T03:00:00Z')).toBe(iso('2026-12-07T01:30:00Z'))
    expect(nextOccurrence(first, 'Asia/Manila', 'weekdays', '2026-12-07T01:30:00Z')).toBe(iso('2026-12-07T01:30:00Z'))
    expect(nextOccurrence(first, 'Asia/Manila', 'none', '2026-11-03T00:00:00Z')).toBeNull()
    expect(nextOccurrence(first, 'Asia/Manila', 'none', '2026-11-01T00:00:00Z')).toBe(iso(first))
  })

  it('stops long ranges at the limit', () => {
    const starts = occurrencesBetween('2020-01-06T09:00:00Z', 'UTC', 'weekdays', 15, '2020-01-06T00:00:00Z', '2030-01-01T00:00:00Z')
    expect(starts).toHaveLength(MAX_OCCURRENCES)
  })

  it('converts wall-clock times like java.time', () => {
    // 2:30 on the day Berlin skips 2:00-3:00 is 3:30 summer time.
    expect(new Date(zonedTime({ year: 2027, month: 3, day: 28, hour: 2, minute: 30 }, 'Europe/Berlin')).toISOString())
      .toBe(iso('2027-03-28T01:30:00Z'))
    // 2:30 on the night Berlin has it twice: the first one (summer time).
    expect(new Date(zonedTime({ year: 2027, month: 10, day: 31, hour: 2, minute: 30 }, 'Europe/Berlin')).toISOString())
      .toBe(iso('2027-10-31T00:30:00Z'))
    expect(wallClock('2026-12-07T01:30:00Z', 'Asia/Manila')).toMatchObject({ year: 2026, month: 12, day: 7, hour: 9, minute: 30 })
    expect(isWeekdayIn('2026-12-05T01:30:00Z', 'Asia/Manila')).toBe(false) // Saturday there
    expect(isWeekdayIn('2026-12-06T20:00:00Z', 'Asia/Manila')).toBe(true) // already Monday there
  })
})
