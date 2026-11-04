import { describe, expect, it } from 'vitest'
import { channelLabel, groupMessagesByDay, sortChannels } from './chatMessages.js'

const group = { id: 'c-1', name: 'general', isProjectGroup: true }
const qa = { id: 'c-2', name: 'qa', isProjectGroup: false }
const api = { id: 'c-3', name: 'api-design', isProjectGroup: false }

describe('project groups', () => {
  it('names the project group after the project, other channels #name', () => {
    expect(channelLabel(group, 'Customer Portal')).toBe('Customer Portal')
    expect(channelLabel(qa, 'Customer Portal')).toBe('#qa')
    expect(channelLabel(group, '')).toBe('#general') // the project isn't loaded yet
  })

  it('lists the project group first, then the channels by name', () => {
    expect(sortChannels([qa, group, api]).map((channel) => channel.id)).toEqual(['c-1', 'c-3', 'c-2'])
    expect(sortChannels([qa, api]).map((channel) => channel.id)).toEqual(['c-3', 'c-2']) // no group (not backfilled)
  })
})

describe('DevFlow Bot messages', () => {
  const at = (minute) => `2026-11-04T08:${String(minute).padStart(2, '0')}:00Z`
  const message = (id, minute, extra = {}) => ({ id, authorId: 'u-4', kind: 'user', createdAt: at(minute), ...extra })

  it('always get their own header, and so does the next message by the same person', () => {
    const [day] = groupMessagesByDay([
      message('m-1', 0, { kind: 'system' }),
      message('m-2', 1),
      message('m-3', 2),
    ])
    expect(day.items.map((item) => item.startsGroup)).toEqual([true, true, false])
  })
})
