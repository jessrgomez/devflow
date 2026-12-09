import { describe, expect, it } from 'vitest'
import { isAboutConversation, notificationLink } from './notifications.js'

const meeting = (subject) => ({ type: 'meeting_followup', subject })

describe('notification links', () => {
  it('opens a meeting, and the minutes of a date when the reminder is about an action item', () => {
    expect(notificationLink(meeting({ type: 'meeting', meetingId: 'mtg-web-standup' }), 'WEB')).toEqual({
      name: 'meetings',
      params: { projectKey: 'WEB' },
      query: { meeting: 'mtg-web-standup' },
    })
    expect(
      notificationLink(meeting({ type: 'meeting', meetingId: 'mtg-web-review', minutesDate: '2026-12-03' }), 'WEB'),
    ).toEqual({
      name: 'meetings',
      params: { projectKey: 'WEB' },
      query: { meeting: 'mtg-web-review', minutes: '2026-12-03' },
    })
  })

  it('opens tasks, bugs and test cases, and nothing without a subject or project', () => {
    expect(notificationLink({ subject: { type: 'task', taskKey: 'WEB-142' } }, 'WEB')).toEqual({
      name: 'project-board',
      params: { projectKey: 'WEB' },
      query: { task: 'WEB-142' },
    })
    expect(notificationLink({ subject: { type: 'bug', taskKey: 'WEB-147' } }, 'WEB')).toEqual({
      name: 'bug',
      params: { bugKey: 'WEB-147' },
    })
    expect(notificationLink({ subject: null }, 'WEB')).toBeNull()
    expect(notificationLink(meeting({ type: 'meeting', meetingId: 'mtg-web-review' }), null)).toBeNull()
  })

  it('knows when a notification is about a conversation', () => {
    const mention = { subject: { type: 'message', conversationType: 'channel', conversationId: 'c-web-general' } }
    expect(isAboutConversation(mention, { type: 'channel', id: 'c-web-general' })).toBe(true)
    expect(isAboutConversation(mention, { type: 'ticket', id: 'c-web-general' })).toBe(false)
  })
})
