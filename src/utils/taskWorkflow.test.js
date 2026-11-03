import { describe, expect, it } from 'vitest'
import { projectPermissionsFor } from './permissions.js'
import { allowedTaskStatuses, taskMoveDenial } from './taskWorkflow.js'

const as = (userId, projectRole, workspaceRole = 'member', restrictions = []) => ({
  userId,
  restrictions,
  permissions: projectPermissionsFor({ workspaceRole, isMember: true, projectRole }).filter(
    (key) => !restrictions.includes(key),
  ),
})
const developer = as('u-1', 'frontend_developer')
const otherDeveloper = as('u-3', 'backend_developer')
const techLead = as('u-5', 'tech_lead')
const qa = as('u-2', 'qa_engineer')
const pm = as('u-4', 'project_manager')
const task = (status, assigneeId = 'u-1') => ({ status, assigneeId })

describe('the development flow on the board (mirror of TaskWorkflow.java)', () => {
  it('lets the developer implement and send to review', () => {
    expect(taskMoveDenial(task('todo'), 'in_progress', developer)).toBe('')
    expect(taskMoveDenial(task('in_progress'), 'in_review', developer)).toBe('')
    expect(taskMoveDenial(task('todo'), 'in_progress', otherDeveloper)).toMatch(/assignee or a lead/)
    expect(taskMoveDenial(task('todo', null), 'in_progress', otherDeveloper)).toBe('')
  })

  it('has review and QA approved by someone else', () => {
    expect(taskMoveDenial(task('in_review'), 'qa', developer)).toMatch(/someone else has to approve/)
    expect(taskMoveDenial(task('in_review'), 'qa', otherDeveloper)).toMatch(/Team Lead or Tech Lead/)
    expect(taskMoveDenial(task('in_review'), 'qa', techLead)).toBe('')
    expect(taskMoveDenial(task('qa'), 'done', qa)).toBe('')
    expect(taskMoveDenial(task('qa'), 'done', pm)).toMatch(/pass QA/)
  })

  it('gives an admin no approval from the workspace role alone', () => {
    const admin = { userId: 'u-9', permissions: projectPermissionsFor({ workspaceRole: 'admin', isMember: false }) }
    expect(taskMoveDenial(task('in_review'), 'qa', admin)).not.toBe('')
    expect(taskMoveDenial(task('qa'), 'done', admin)).not.toBe('')
  })

  it('moves forward one step at a time and back for changes', () => {
    expect(taskMoveDenial(task('in_progress'), 'done', techLead)).toMatch(/one step at a time: In review/)
    expect(taskMoveDenial(task('in_review'), 'in_progress', techLead)).toBe('')
    expect(taskMoveDenial(task('qa'), 'in_progress', qa)).toBe('')
    expect(taskMoveDenial(task('done'), 'qa', developer)).toMatch(/reopen/)
  })

  it('lists what to offer, and restrictions take it away', () => {
    expect(allowedTaskStatuses(task('in_progress'), developer)).toEqual(['todo', 'in_review'])
    expect(allowedTaskStatuses(task('in_review'), otherDeveloper)).toEqual([])
    const leadWithoutReview = as('u-5', 'tech_lead', 'member', ['tasks.review'])
    expect(taskMoveDenial(task('in_review'), 'qa', leadWithoutReview)).not.toBe('')
  })
})
