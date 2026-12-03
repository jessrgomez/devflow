import { describe, expect, it } from 'vitest'
import table from '../../backend/src/test/resources/meeting-links.json'
import { checkMeetingLink, isSafeMeetingLink, LINK_MESSAGES, MEETING_URL_MAX, meetingProvider } from './meetingLink.js'

const MESSAGES = {
  too_long: LINK_MESSAGES.tooLong,
  not_a_link: LINK_MESSAGES.notALink,
  unknown_service: LINK_MESSAGES.unknownService,
}

describe('call links', () => {
  it('matches the shared table (backend MeetingLinksTest)', () => {
    expect(table.cases.length).toBeGreaterThan(20)
    for (const row of table.cases) {
      expect(checkMeetingLink(row.url), row.url).toBe(row.error === null ? '' : MESSAGES[row.error])
    }
  })

  it('refuses links over 2048 characters', () => {
    const base = 'https://meet.google.com/'
    expect(checkMeetingLink(base + 'a'.repeat(MEETING_URL_MAX - base.length))).toBe('')
    expect(checkMeetingLink(base + 'a'.repeat(MEETING_URL_MAX - base.length + 1))).toBe(LINK_MESSAGES.tooLong)
  })

  it('only puts allowed links in an href', () => {
    expect(isSafeMeetingLink('https://meet.jit.si/standup')).toBe(true)
    expect(isSafeMeetingLink('javascript:alert(1)')).toBe(false)
    expect(isSafeMeetingLink(null)).toBe(false)
    expect(isSafeMeetingLink('')).toBe(false)
  })

  it('names the service', () => {
    expect(meetingProvider('https://meet.google.com/abc-defg-hij')).toBe('Google Meet')
    expect(meetingProvider('https://teams.live.com/meet/1')).toBe('Microsoft Teams')
    expect(meetingProvider('https://acme.zoom.us/j/1')).toBe('Zoom')
    expect(meetingProvider('https://meet.jit.si/x')).toBe('Jitsi')
    expect(meetingProvider('https://evil.example/')).toBe('')
  })
})
