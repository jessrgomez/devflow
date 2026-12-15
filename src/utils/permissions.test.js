import { describe, expect, it } from 'vitest'
import { MODULES, getModule } from '@/constants/modules.js'
import { PERMISSIONS, PROJECT_PERMISSIONS } from '@/constants/roles.js'
import {
  allowedAssignees,
  canBeGivenWork,
  DEFAULT_GRANTS,
  canOpenModule,
  canOpenModuleIn,
  canOpenTeamPage,
  canWorkInProject,
  hasProjectPermission,
  isAssigneeLocked,
  projectPermissionsFor,
  projectRoleOf,
  readOnlyReason,
  restrictionsOf,
} from './permissions.js'
// The same table the backend is tested against (ProjectPermissionsTest).
import matrix from '../../backend/src/test/resources/permission-matrix.json'

const web = {
  id: 'p-web',
  memberIds: ['u-1', 'u-3', 'u-4'],
  memberRoles: { 'u-1': 'frontend_developer', 'u-4': 'project_manager' },
}

/** As GET /api/projects/permissions sends them, for a QA Engineer on Customer Portal only. */
const QA_IN_WEB = {
  'p-web': ['projects.view', 'bugs.view', 'qa.view', 'chat.view', 'releases.view', 'tasks.update', 'chat.send',
    'qa.execute', 'bugs.verify'],
}

describe('project roles', () => {
  it('reads a member’s role in a project', () => {
    expect(projectRoleOf(web, 'u-4')).toBe('project_manager')
    expect(projectRoleOf(web, 'u-3')).toBeNull()
    expect(projectRoleOf({ memberIds: [] }, 'u-1')).toBeNull()
  })
})

describe('the permission matrix (mirror of ProjectPermissions.java)', () => {
  it.each(matrix.cases)('$note ($role, $projectRole)', ({ role, member, projectRole, permissions }) => {
    expect(projectPermissionsFor({ workspaceRole: role, isMember: member, projectRole })).toEqual(
      [...permissions].sort(),
    )
  })
})

describe('which modules a person can open (sidebar, router guard, layout)', () => {
  const MEMBER = [PERMISSIONS.WORK_IN_OWN_PROJECTS]
  const open = (permissions, permissionsByProject, extra = {}) =>
    MODULES.filter((module) => canOpenModule(module, { permissions, permissionsByProject, ...extra })).map(
      (module) => module.name,
    )

  it('every module says who it is for', () => {
    expect(MODULES.every((module) => ['everyone', 'projects', 'team'].includes(module.access))).toBe(true)
  })

  it('shows project modules to people on a project, Team & roles to those who manage members', () => {
    expect(open(MEMBER, QA_IN_WEB)).toEqual([
      'dashboard', 'my-tasks', 'projects', 'issues', 'qa', 'chat', 'delivery', 'releases', 'settings',
    ])
    expect(open(MEMBER, { 'p-web': ['projects.view', PROJECT_PERMISSIONS.MANAGE_MEMBERS] })).toContain('team')
    expect(open([PERMISSIONS.MANAGE_USERS, PERMISSIONS.WORK_IN_ANY_PROJECT], {})).toContain('team')
  })

  it('leaves project modules out for someone on no project', () => {
    expect(open(MEMBER, {})).toEqual(['dashboard', 'settings'])
    expect(open([], {})).toEqual(['dashboard', 'settings'])
    // Managers and admins see every project, even before there is one.
    expect(open([PERMISSIONS.WORK_IN_ANY_PROJECT], {})).toContain('projects')
    // ...and the modules with a view key, for their "no projects yet" pages.
    expect(open([PERMISSIONS.WORK_IN_ANY_PROJECT], {})).toContain('qa')
    expect(open(MEMBER, {})).not.toContain('qa')
  })

  it('keeps project modules while the workspace is still loading (the router waits for it)', () => {
    expect(open(MEMBER, {}, { workspaceLoaded: false })).toContain('issues')
    expect(canOpenModule(getModule('team'), { permissions: MEMBER, permissionsByProject: {}, workspaceLoaded: false })).toBe(false)
  })

  it('lets anyone open a page that belongs to no module', () => {
    expect(canOpenModule(undefined, { permissions: [], permissionsByProject: {} })).toBe(true)
  })

  it('shows a module with a view key only where the person has it (role permission matrix)', () => {
    const noQaInWeb = { 'p-web': QA_IN_WEB['p-web'].filter((key) => key !== 'qa.view') }
    expect(open(MEMBER, noQaInWeb)).not.toContain('qa')
    expect(open(MEMBER, noQaInWeb)).toContain('issues')
    // QA in another project: the module shows, but only that project's pages open.
    const qaInPay = { ...noQaInWeb, 'p-pay': ['projects.view', 'qa.view'] }
    expect(open(MEMBER, qaInPay)).toContain('qa')
    expect(canOpenModuleIn(getModule('qa'), qaInPay, { id: 'p-pay' })).toBe(true)
    expect(canOpenModuleIn(getModule('qa'), qaInPay, { id: 'p-web' })).toBe(false)
    expect(canOpenModuleIn(getModule('qa'), qaInPay, { id: 'p-fld' })).toBe(false) // not on it
    expect(canOpenModuleIn(getModule('projects'), qaInPay, { id: 'p-web' })).toBe(true) // no view key
  })

  it('opens Team & roles for whoever may see the role permissions', () => {
    expect(canOpenTeamPage([PERMISSIONS.VIEW_PERMISSIONS], {})).toBe(true)
    expect(canOpenTeamPage(MEMBER, {})).toBe(false)
  })
})

describe('previews with a configured role permission matrix', () => {
  const edited = (change) => {
    const grants = structuredClone(DEFAULT_GRANTS)
    change(grants)
    return grants
  }

  it('a module turned off takes its actions with it', () => {
    const grants = edited((g) => {
      g.inProjects.member = g.inProjects.member.filter((key) => key !== 'qa.view')
    })
    const tester = projectPermissionsFor({ workspaceRole: 'member', isMember: true, projectRole: 'qa_engineer' }, grants)
    expect(tester).not.toContain('qa.view')
    expect(tester).not.toContain('qa.execute')
    expect(tester).toContain('bugs.verify')
  })

  it('an admin without every project sees only their own', () => {
    const grants = edited((g) => {
      g.workspace.admin = g.workspace.admin.filter((key) => key !== 'projects.work_in_any')
    })
    expect(projectPermissionsFor({ workspaceRole: 'admin', isMember: false }, grants)).toEqual([])
    expect(projectPermissionsFor({ workspaceRole: 'admin', isMember: true }, grants)).toContain('releases.deploy')
  })

  it('a viewer stays read-only until their role may work in their projects', () => {
    const writes = edited((g) => g.inProjects.viewer.push('bugs.create'))
    expect(projectPermissionsFor({ workspaceRole: 'viewer', isMember: true }, writes)).not.toContain('bugs.create')
    const works = edited((g) => {
      g.inProjects.viewer.push('bugs.create')
      g.workspace.viewer.push('projects.work_in_own')
    })
    expect(projectPermissionsFor({ workspaceRole: 'viewer', isMember: true }, works)).toContain('bugs.create')
  })
})

describe('working in a project and restrictions', () => {
  const withRestrictions = { ...web, memberRestrictions: { 'u-1': ['tasks.create'] } }

  it('works from the workspace role and membership, whatever is restricted', () => {
    expect(canWorkInProject([PERMISSIONS.WORK_IN_OWN_PROJECTS], withRestrictions, 'u-1')).toBe(true)
    expect(canWorkInProject([PERMISSIONS.WORK_IN_OWN_PROJECTS], web, 'u-9')).toBe(false)
    expect(canWorkInProject([PERMISSIONS.WORK_IN_ANY_PROJECT, PERMISSIONS.WORK_IN_OWN_PROJECTS], web, 'u-9')).toBe(true)
    expect(canWorkInProject([], web, 'u-1')).toBe(false)
    expect(canWorkInProject([PERMISSIONS.WORK_IN_OWN_PROJECTS], null, 'u-1')).toBe(false)
  })

  it('reads a member’s restrictions', () => {
    expect(restrictionsOf(withRestrictions, 'u-1')).toEqual(['tasks.create'])
    expect(restrictionsOf(withRestrictions, 'u-3')).toEqual([])
    expect(restrictionsOf(null, 'u-1')).toEqual([])
  })
})

describe('project permissions (from the API)', () => {
  it('answers from the permissions the API sent for that project', () => {
    expect(hasProjectPermission(QA_IN_WEB, web, PROJECT_PERMISSIONS.VERIFY_BUGS)).toBe(true)
    expect(hasProjectPermission(QA_IN_WEB, 'p-web', PROJECT_PERMISSIONS.RUN_QA)).toBe(true)
    expect(hasProjectPermission(QA_IN_WEB, web, PROJECT_PERMISSIONS.ASSIGN_TASKS)).toBe(false)
  })

  it('has nothing for projects the person can’t see, or before they load', () => {
    expect(hasProjectPermission(QA_IN_WEB, { id: 'p-fld' }, PROJECT_PERMISSIONS.VIEW)).toBe(false)
    expect(hasProjectPermission({}, web, PROJECT_PERMISSIONS.VIEW)).toBe(false)
    expect(hasProjectPermission(QA_IN_WEB, null, PROJECT_PERMISSIONS.VIEW)).toBe(false)
  })

  it('opens Team & roles to admins and to whoever manages some project’s members', () => {
    const member = [PERMISSIONS.WORK_IN_OWN_PROJECTS]
    expect(canOpenTeamPage([PERMISSIONS.MANAGE_USERS], {})).toBe(true)
    expect(canOpenTeamPage(member, { 'p-web': ['projects.view', PROJECT_PERMISSIONS.MANAGE_MEMBERS] })).toBe(true)
    expect(canOpenTeamPage(member, QA_IN_WEB)).toBe(false)
    expect(canOpenTeamPage([], {})).toBe(false)
  })

  it('explains read-only access by workspace role', () => {
    expect(readOnlyReason([])).toBe('Your workspace role can see your projects but not make changes.')
    expect(readOnlyReason([PERMISSIONS.WORK_IN_OWN_PROJECTS])).toBe('Only members of this project can make changes here.')
  })
})

describe('who can be given work (pickers)', () => {
  it('follows canWork from the API (the role permission matrix)', () => {
    expect(canBeGivenWork({ role: 'member', canWork: true })).toBe(true)
    expect(canBeGivenWork({ role: 'member', canWork: false })).toBe(false) // member role made read-only
    expect(canBeGivenWork({ role: 'viewer', canWork: true })).toBe(true) // viewer role given work
  })

  it('falls back to the default rule without it: everyone but viewers', () => {
    expect(canBeGivenWork({ role: 'member' })).toBe(true)
    expect(canBeGivenWork({ role: 'viewer' })).toBe(false)
  })
})

describe('assigning work', () => {
  const options = [
    { value: 'u-1', label: 'Alex' },
    { value: 'u-3', label: 'Marcus' },
    { value: 'u-4', label: 'Sofia' },
  ]

  it('offers everyone to leads, and only yourself to others', () => {
    expect(allowedAssignees(options, { canAssignOthers: true, userId: 'u-1' })).toHaveLength(3)
    expect(allowedAssignees(options, { canAssignOthers: false, userId: 'u-1' }).map((o) => o.value)).toEqual(['u-1'])
    // The current assignee stays listed, so the form shows who has it.
    expect(
      allowedAssignees(options, { canAssignOthers: false, userId: 'u-1', currentAssigneeId: 'u-3' }).map((o) => o.value),
    ).toEqual(['u-1', 'u-3'])
  })

  it('locks the assignee when the work is someone else’s and you can’t reassign it', () => {
    expect(isAssigneeLocked({ canAssignOthers: false, userId: 'u-1', currentAssigneeId: 'u-3' })).toBe(true)
    expect(isAssigneeLocked({ canAssignOthers: false, userId: 'u-1', currentAssigneeId: 'u-1' })).toBe(false)
    expect(isAssigneeLocked({ canAssignOthers: false, userId: 'u-1', currentAssigneeId: null })).toBe(false)
    expect(isAssigneeLocked({ canAssignOthers: true, userId: 'u-1', currentAssigneeId: 'u-3' })).toBe(false)
  })
})
