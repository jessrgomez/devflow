import { describe, expect, it } from 'vitest'
import { countBugFilters, describeBugPage, readBugQuery, toBugParams, toBugQuery } from './bugList.js'
import {
  bugFormValues,
  changedBugFields,
  toBugPayload,
  validateBugForm,
  validateTransitionNote,
} from './bugValidation.js'

const valid = {
  ...bugFormValues(),
  title: 'Export does nothing',
  stepsToReproduce: '1. Open Invoices\n2. Click Export',
  expectedResult: 'A CSV downloads.',
  actualResult: 'Nothing happens.',
  severity: 'major',
}

describe('validateBugForm', () => {
  it('accepts a complete report', () => {
    expect(validateBugForm(valid, { allowedAssigneeIds: ['u-1'] })).toEqual({})
  })

  it('requires the reproduction details of a new bug', () => {
    const errors = validateBugForm({ ...bugFormValues(), title: 'No' })
    expect(errors).toEqual({
      title: 'Use at least 3 characters.',
      stepsToReproduce: 'List the steps that make the bug happen.',
      expectedResult: 'Describe what should happen.',
      actualResult: 'Describe what happens instead.',
      severity: 'Choose a severity.',
    })
  })

  it('lets an old bug without steps stay that way, but not lose its text', () => {
    const before = { ...valid, stepsToReproduce: '', expectedResult: '' }
    expect(validateBugForm({ ...valid, stepsToReproduce: '', expectedResult: '' }, { before })).toEqual({})
    expect(validateBugForm({ ...valid, actualResult: ' ' }, { before }).actualResult).toBe(
      'Describe what happens instead.',
    )
  })

  it('checks lengths, choices and the assignee', () => {
    const errors = validateBugForm(
      { ...valid, stepsToReproduce: 'x'.repeat(4001), environment: 'moon', assigneeId: 'u-9' },
      { allowedAssigneeIds: ['u-1'] },
    )
    expect(errors.stepsToReproduce).toBe('Keep this under 4000 characters (now 4001).')
    expect(errors.environment).toBe('Choose an environment.')
    expect(errors.assigneeId).toBe('Choose someone on this project.')
  })
})

describe('bug payloads', () => {
  it('never sends a reporter or key, and trims the text', () => {
    const payload = toBugPayload({ ...valid, title: '  Export  ', assigneeId: '' })
    expect(payload).not.toHaveProperty('reporterId')
    expect(payload).not.toHaveProperty('key')
    expect(payload.title).toBe('Export')
    expect(payload.assigneeId).toBeNull()
    expect(payload.environment).toBeNull()
  })

  it('sends only what changed when editing', () => {
    const bug = { ...toBugPayload(valid), relatedTask: null }
    expect(changedBugFields(bug, { ...bugFormValues(bug), severity: 'minor' })).toEqual({ severity: 'minor' })
    expect(changedBugFields(bug, bugFormValues(bug))).toEqual({})
  })
})

describe('validateTransitionNote', () => {
  it('requires a note where the workflow does', () => {
    expect(validateTransitionNote('fail_qa', '  ')).toBe('Describe what still fails.')
    expect(validateTransitionNote('reopen', '')).toBe('Explain why the bug is back.')
    expect(validateTransitionNote('triage', '')).toBe('')
    expect(validateTransitionNote('pass_qa', 'x'.repeat(1001))).toContain('under 1000')
  })
})

describe('the list in the URL', () => {
  it('reads known values and drops the rest', () => {
    expect(readBugQuery({ project: 'web', status: 'qa_testing', severity: 'huge', sort: 'random', page: '3' })).toEqual({
      project: 'WEB',
      q: '',
      status: 'qa_testing',
      severity: '',
      priority: '',
      assignee: '',
      sort: 'newest',
      page: 2,
    })
    expect(readBugQuery({ project: 'ALL' }).project).toBe('all')
  })

  it('writes short URLs and the API parameters', () => {
    const state = readBugQuery({ project: 'all', q: 'export', sort: 'newest' })
    expect(toBugQuery(state)).toEqual({
      project: 'all',
      q: 'export',
      status: undefined,
      severity: undefined,
      priority: undefined,
      assignee: undefined,
      sort: undefined,
      page: undefined,
    })
    expect(countBugFilters(state)).toBe(1)
    expect(toBugParams(state, 'all')).toMatchObject({ projectId: 'all', q: 'export', page: 0, size: 20 })
  })

  it('describes the page shown', () => {
    expect(describeBugPage({ items: [1, 2], page: 1, size: 20, totalItems: 22, totalPages: 2 })).toEqual({
      first: 21,
      last: 22,
      total: 22,
      page: 1,
      totalPages: 2,
    })
    expect(describeBugPage({ items: [], page: 0, size: 20, totalItems: 0, totalPages: 0 })).toBeNull()
  })
})
