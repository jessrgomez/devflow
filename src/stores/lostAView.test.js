import { describe, expect, it } from 'vitest'
import { lostAView } from './workspaceStore.js'

const WEB = ['projects.view', 'bugs.view', 'qa.view', 'tasks.update']

describe('did an access change take a module away (pages then reload their data)?', () => {
  it('yes, when a module’s view is gone in some project', () => {
    expect(lostAView({ 'p-web': WEB }, { 'p-web': WEB.filter((key) => key !== 'bugs.view') })).toBe(true)
  })

  it('yes, when a project is gone altogether', () => {
    expect(lostAView({ 'p-web': WEB, 'p-pay': ['projects.view'] }, { 'p-web': WEB })).toBe(true)
  })

  it('no, when only actions changed or something was added', () => {
    expect(lostAView({ 'p-web': WEB }, { 'p-web': WEB.filter((key) => key !== 'tasks.update') })).toBe(false)
    expect(lostAView({ 'p-web': WEB }, { 'p-web': [...WEB, 'chat.view'], 'p-pay': ['projects.view'] })).toBe(false)
    expect(lostAView({}, { 'p-web': WEB })).toBe(false)
  })
})
