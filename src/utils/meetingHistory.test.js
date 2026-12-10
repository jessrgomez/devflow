import { describe, expect, it } from 'vitest'
import { actionItemsLabel, appendPage, decisionsLabel, historyIcon, minutesLabel, pastKey } from './meetingHistory.js'

describe('meeting history', () => {
  it('picks an icon from what an entry says', () => {
    expect(historyIcon('scheduled meeting')).toBe('calendar')
    expect(historyIcon('cancelled meeting')).toBe('ban')
    expect(historyIcon('updated meeting')).toBe('pencil')
    expect(historyIcon('revised the minutes of')).toBe('file')
    expect(historyIcon('updated an action item in')).toBe('check-circle')
    expect(historyIcon('logged 2 decisions from the minutes of')).toBe('flag')
    expect(historyIcon('recorded a review decision on')).toBe('flag')
    expect(historyIcon('attached 2 files to')).toBe('paperclip')
    expect(historyIcon('unlinked from meeting')).toBe('link')
    expect(historyIcon('posted a standup update in')).toBe('message')
    expect(historyIcon('approved the release readiness assessment in')).toBe('rocket')
    expect(historyIcon('something new')).toBe('activity')
    expect(historyIcon()).toBe('activity')
  })

  it('adds a later page once, by id or by meeting and day', () => {
    expect(appendPage([{ id: 'a' }, { id: 'b' }], [{ id: 'b' }, { id: 'c' }]).map((entry) => entry.id)).toEqual([
      'a',
      'b',
      'c',
    ])
    const shown = [{ meetingId: 'm1', date: '2026-11-19' }]
    const page = [
      { meetingId: 'm1', date: '2026-11-19' },
      { meetingId: 'm1', date: '2026-11-18' },
    ]
    expect(appendPage(shown, page, pastKey)).toHaveLength(2)
  })

  it('describes a past meeting’s minutes, decisions and action items', () => {
    expect(minutesLabel(null)).toEqual({ label: 'No minutes', tone: 'neutral' })
    expect(minutesLabel({ status: 'draft', revision: 0 }).label).toBe('Draft minutes')
    expect(minutesLabel({ status: 'published', revision: 1 }).label).toBe('Minutes')
    expect(minutesLabel({ status: 'published', revision: 3 }).label).toBe('Minutes · rev 3')
    expect(minutesLabel({ status: 'archived', revision: 2 }).label).toBe('Minutes archived')
    expect(decisionsLabel(0)).toBe('')
    expect(decisionsLabel(1)).toBe('1 decision')
    expect(decisionsLabel(4)).toBe('4 decisions')
    expect(actionItemsLabel(0, 0)).toBe('')
    expect(actionItemsLabel(1, 2)).toBe('1 of 2 action items open')
    expect(actionItemsLabel(0, 3)).toBe('All 3 action items done')
    expect(actionItemsLabel(0, 1)).toBe('1 action item done')
  })
})
