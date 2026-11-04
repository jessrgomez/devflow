import { describe, expect, it } from 'vitest'
import { normalizeVersion, toDeploymentPayload, validateDeploymentForm, validateReleaseForm } from './releaseValidation.js'
import { canSeeChannel, toChannelPayload } from './channelValidation.js'
import { validateTaskForm } from './taskValidation.js'

const releaseForm = (fields) => ({ version: '2.15.0', name: '', description: '', targetDate: '', ...fields })
const deploymentForm = (fields) => ({ environment: 'staging', status: 'succeeded', commitSha: '', url: '', notes: '', ...fields })

describe('release form (same messages as the API)', () => {
  it('accepts a normal release', () => {
    expect(validateReleaseForm(releaseForm({ targetDate: '2026-12-01' }))).toEqual({})
  })

  it('requires a version in a simple format, unique in the project', () => {
    expect(validateReleaseForm(releaseForm({ version: ' ' })).version).toBe('Enter a version.')
    expect(validateReleaseForm(releaseForm({ version: '2.15 final' })).version).toBe(
      'Use letters, digits, dots and dashes, like 2.14.0.',
    )
    expect(validateReleaseForm(releaseForm({ version: 'v2.13.0' }), { otherVersions: ['2.13.0'] }).version).toBe(
      'This project already has a release v2.13.0.',
    )
  })

  it('rejects impossible dates', () => {
    expect(validateReleaseForm(releaseForm({ targetDate: '2026-02-30' })).targetDate).toBe('Enter a valid date.')
  })

  it('treats a leading v as the same version', () => {
    expect(normalizeVersion(' V2.14.0 ')).toBe('2.14.0')
    expect(normalizeVersion('vNext')).toBe('vnext')
  })
})

describe('deployment form', () => {
  it('checks the commit and the link', () => {
    const errors = validateDeploymentForm(deploymentForm({ commitSha: 'xyz', url: 'javascript:alert(1)' }))
    expect(errors.commitSha).toBe('Enter a commit SHA: 7 to 40 letters a–f and digits.')
    expect(errors.url).toBe('Enter a full link, starting with https://')
  })

  it('cleans the payload: lower-case commit, empty fields as null', () => {
    expect(toDeploymentPayload(deploymentForm({ commitSha: ' B3C4D5E ', notes: ' ok ' }))).toEqual({
      environment: 'staging',
      status: 'succeeded',
      commitSha: 'b3c4d5e',
      url: null,
      notes: 'ok',
    })
  })
})

describe('task form', () => {
  const taskForm = (fields) => ({
    projectId: 'p-web',
    title: 'Invoice table',
    description: '',
    type: 'task',
    status: 'todo',
    priority: 'medium',
    assigneeId: '',
    dueDate: '',
    ...fields,
  })

  it('accepts a valid task', () => {
    expect(validateTaskForm(taskForm(), { isNew: true })).toEqual({})
  })

  it('only allows assignees on the project', () => {
    expect(validateTaskForm(taskForm({ assigneeId: 'u-9' }), { isNew: true, allowedAssigneeIds: ['u-1'] }).assigneeId).toBe(
      'Choose someone on this project.',
    )
  })

  it('rejects past due dates only for new tasks', () => {
    const past = taskForm({ dueDate: '2020-01-01' })
    expect(validateTaskForm(past, { isNew: true }).dueDate).toBe('The due date can’t be in the past.')
    expect(validateTaskForm(past, { isNew: false }).dueDate).toBeUndefined()
  })
})

describe('channels', () => {
  it('sends a private channel with its members, a public one without', () => {
    const form = { name: ' leads ', description: '', memberIds: ['u-5'] }
    expect(toChannelPayload({ ...form, isPrivate: false })).toEqual({ name: 'leads', description: '' })
    expect(toChannelPayload({ ...form, isPrivate: true })).toEqual({
      name: 'leads',
      description: '',
      isPrivate: true,
      memberIds: ['u-5'],
    })
  })

  it('shows a private channel only to its members', () => {
    const leads = { isPrivate: true, memberIds: ['u-4', 'u-5'] }
    expect(canSeeChannel(leads, 'u-5')).toBe(true)
    expect(canSeeChannel(leads, 'u-1')).toBe(false)
    expect(canSeeChannel({ isPrivate: false, memberIds: [] }, 'u-1')).toBe(true)
  })
})
