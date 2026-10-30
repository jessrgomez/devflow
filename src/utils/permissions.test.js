import { describe, expect, it } from 'vitest'
import { PERMISSIONS } from '@/constants/roles.js'
import { canManageProjectMembers, projectRoleOf } from './permissions.js'

const ADMIN = Object.values(PERMISSIONS)
const MANAGER = [PERMISSIONS.MANAGE_PROJECTS, PERMISSIONS.WORK_IN_ANY_PROJECT, PERMISSIONS.WORK_IN_OWN_PROJECTS]
const MEMBER = [PERMISSIONS.WORK_IN_OWN_PROJECTS]
const VIEWER = []

const web = {
  id: 'p-web',
  memberIds: ['u-1', 'u-3', 'u-4', 'u-6'],
  memberRoles: { 'u-1': 'frontend_developer', 'u-3': 'team_lead', 'u-4': 'project_manager', 'u-6': 'team_lead' },
}

describe('project roles', () => {
  it('reads a member’s role in a project', () => {
    expect(projectRoleOf(web, 'u-4')).toBe('project_manager')
    expect(projectRoleOf(web, 'u-9')).toBeNull()
    expect(projectRoleOf({ memberIds: [] }, 'u-1')).toBeNull()
  })

  it('lets managers, admins and the project’s PM or Team Lead manage members', () => {
    expect(canManageProjectMembers(ADMIN, 'u-5', web)).toBe(true)
    expect(canManageProjectMembers(MANAGER, 'u-8', web)).toBe(true)
    expect(canManageProjectMembers(MEMBER, 'u-4', web)).toBe(true) // Project Manager
    expect(canManageProjectMembers(MEMBER, 'u-3', web)).toBe(true) // Team Lead
    expect(canManageProjectMembers(MEMBER, 'u-1', web)).toBe(false) // Frontend Developer
    expect(canManageProjectMembers(MEMBER, 'u-3', { ...web, memberRoles: {} })).toBe(false) // another project
  })

  it('never lets a viewer manage members, whatever their project role', () => {
    expect(canManageProjectMembers(VIEWER, 'u-6', web)).toBe(false)
    expect(canManageProjectMembers(ADMIN, 'u-5', null)).toBe(false)
  })
})
