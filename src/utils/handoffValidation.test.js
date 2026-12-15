import { describe, expect, it } from 'vitest'
import { draftWhatChanged, toHandoffPayload, validateHandoffForm } from './handoffValidation.js'

const form = (extra = {}) => ({ whatChanged: 'Invoice table', howToTest: 'Open Invoices', environment: '', notes: '', ...extra })

describe('validateHandoffForm', () => {
  it('accepts a complete handoff, with or without an environment', () => {
    expect(validateHandoffForm(form())).toEqual({})
    expect(validateHandoffForm(form({ environment: 'uat' }))).toEqual({})
  })

  it('asks for what changed and how to test it, with the API’s messages', () => {
    expect(validateHandoffForm(form({ whatChanged: '  ', howToTest: '', environment: 'production' }))).toEqual({
      whatChanged: 'Say what changed, so QA knows what to look at.',
      howToTest: 'Say how to test it: the steps, or the screen to open.',
      environment: 'Choose development, staging or uat, or leave it empty.',
    })
    expect(validateHandoffForm(form({ notes: 'n'.repeat(1001) })).notes).toBe('Keep the notes under 1000 characters.')
  })

  it('sends trimmed text and null for no environment', () => {
    expect(toHandoffPayload(form({ whatChanged: ' x ', notes: ' ' }))).toEqual({
      whatChanged: 'x', howToTest: 'Open Invoices', environment: null, notes: '',
    })
  })
})

describe('draftWhatChanged', () => {
  it('lists the open and merged pull requests, newest first', () => {
    const links = [
      { kind: 'pull_request', state: 'merged', externalId: '41', title: 'Table layout', updatedAt: '2026-11-01T00:00:00Z' },
      { kind: 'pull_request', state: 'closed', externalId: '40', title: 'Abandoned', updatedAt: '2026-11-03T00:00:00Z' },
      { kind: 'pull_request', state: 'open', externalId: '42', title: 'Sorting', updatedAt: '2026-11-02T00:00:00Z' },
      { kind: 'commit', externalId: 'abc1234', title: 'wip', updatedAt: '2026-11-04T00:00:00Z' },
    ]
    expect(draftWhatChanged(links)).toBe('- #42 Sorting\n- #41 Table layout')
    expect(draftWhatChanged([])).toBe('')
  })
})
