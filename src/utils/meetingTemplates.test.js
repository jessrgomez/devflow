import { describe, expect, it } from 'vitest'
import {
  meetingFormFromTemplate,
  templateFormValues,
  templateFromMeeting,
  toTemplatePayload,
  validateTemplateForm,
} from './meetingTemplates.js'

const template = {
  id: 'mt-1',
  name: 'Weekly client sync',
  purpose: 'Show the client what shipped.',
  meetingType: 'general',
  title: 'Client sync',
  agenda: 'Demo and questions.',
  agendaItems: [{ title: 'Demo', description: 'What shipped', durationMinutes: 20 }],
  durationMinutes: 45,
  repeat: 'weekly',
  startTime: '15:30',
  timeZone: 'Europe/Berlin',
  allMembers: false,
  attendeeIds: ['u-4', 'u-1', 'u-9'],
  url: '',
}

describe('meeting templates', () => {
  it('fills a new meeting in from a template, without the date and people who left', () => {
    const form = meetingFormFromTemplate(template, { memberIds: ['u-1', 'u-4'], time: '10:00' })
    expect(form).toMatchObject({
      title: 'Client sync',
      time: '15:30',
      timeZone: 'Europe/Berlin',
      durationMinutes: 45,
      repeat: 'weekly',
      allMembers: false,
      attendeeIds: ['u-4', 'u-1'],
      meetingType: 'general',
    })
    expect(form).not.toHaveProperty('date')
    expect(form.agendaItems).toEqual([{ title: 'Demo', description: 'What shipped', minutes: '20' }])
    expect(meetingFormFromTemplate({ ...template, startTime: null }, { time: '10:00' }).time).toBe('10:00')
  })

  it('round-trips a template through the form', () => {
    const form = templateFormValues(template)
    expect(validateTemplateForm(form, { memberIds: ['u-1', 'u-4', 'u-9'] })).toEqual({})
    expect(toTemplatePayload(form)).toEqual({
      name: 'Weekly client sync',
      purpose: 'Show the client what shipped.',
      meetingType: 'general',
      title: 'Client sync',
      agenda: 'Demo and questions.',
      timeZone: 'Europe/Berlin',
      durationMinutes: 45,
      repeat: 'weekly',
      allMembers: false,
      attendeeIds: ['u-4', 'u-1', 'u-9'],
      url: null,
      agendaItems: [{ title: 'Demo', description: 'What shipped', durationMinutes: 20 }],
      startTime: '15:30',
    })
    expect(toTemplatePayload({ ...form, time: '' }).startTime).toBeNull()
  })

  it('checks the template’s own fields and the meeting rules, never a date', () => {
    const errors = validateTemplateForm(
      { ...templateFormValues(), name: '', title: 'x', time: '9am', durationMinutes: 2, repeat: 'weekdays' },
      { memberIds: [] },
    )
    expect(errors).toMatchObject({
      name: 'Enter a name for the template.',
      title: 'Use at least 3 characters.',
      startTime: 'Enter a time like 09:30, or leave it empty.',
      durationMinutes: 'Choose a length between 5 minutes and 8 hours.',
    })
    expect(errors).not.toHaveProperty('startsAt')
    expect(validateTemplateForm({ ...templateFormValues(), name: 'n', title: 'Sync', purpose: 'x'.repeat(501) }).purpose)
      .toBe('Keep it under 500 characters.')
  })

  it('starts a template from a meeting', () => {
    const meeting = {
      title: 'Sprint review prep',
      meetingType: 'sprint_review',
      agenda: '',
      agendaItems: [],
      durationMinutes: 45,
      repeat: 'weekly',
      startsAt: '2026-11-05T13:00:00Z',
      timeZone: 'Europe/Berlin',
      allMembers: true,
      attendeeIds: [],
      url: null,
    }
    expect(templateFromMeeting(meeting)).toMatchObject({
      name: 'Sprint review prep',
      meetingType: 'sprint_review',
      startTime: '14:00',
      timeZone: 'Europe/Berlin',
      url: '',
    })
  })
})
