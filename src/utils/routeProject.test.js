import { describe, expect, it } from 'vitest'
import { projectKeyOf } from './routeProject.js'

const route = (params = {}, query = {}) => ({ params, query })

describe('the project a route is about', () => {
  it('reads the project key, bug key or ?project=', () => {
    expect(projectKeyOf(route({ projectKey: 'web' }))).toBe('WEB')
    expect(projectKeyOf(route({ bugKey: 'WEB-147' }))).toBe('WEB')
    expect(projectKeyOf(route({}, { project: 'pay' }))).toBe('PAY')
    expect(projectKeyOf(route())).toBe('')
  })

  it('trims as the pages do, so a padded key is checked like the page opens it', () => {
    expect(projectKeyOf(route({}, { project: ' WEB ' }))).toBe('WEB')
    expect(projectKeyOf(route({ projectKey: ' web' }))).toBe('WEB')
  })

  it('treats "all" (any case) as no single project', () => {
    expect(projectKeyOf(route({}, { project: 'all' }))).toBe('')
    expect(projectKeyOf(route({}, { project: ' ALL ' }))).toBe('')
  })
})
