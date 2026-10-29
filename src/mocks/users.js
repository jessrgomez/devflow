/*
 * MOCK DATA (Phase 1 only). Replaced by GET /api/users and GET /api/me.
 * All people and email addresses here are fictional.
 */

/*
 * Who the mock data acts as. Since Phase 7 the real API decides who is signed
 * in; workspaceService.actAsSignedInUser() copies that user here so the mock
 * tasks, messages and notifications are attributed to them. Until someone
 * signs in it's Alex Rivera (u-1), as before.
 */
let mockCurrentUserId = 'u-1'
let mockCurrentPermissions = []

export function getMockCurrentUserId() {
  return mockCurrentUserId
}

/** The signed-in person's permissions (from the session), for the mock's rules. */
export function getMockCurrentPermissions() {
  return mockCurrentPermissions
}

export function setMockCurrentUser(userId, permissions) {
  mockCurrentUserId = userId
  mockCurrentPermissions = permissions
}

export const mockUsers = [
  {
    id: 'u-1',
    name: 'Alex Rivera',
    initials: 'AR',
    email: 'alex.rivera@devflow.example',
    title: 'Frontend Developer',
    avatarColor: '#0070b8',
  },
  {
    id: 'u-2',
    name: 'Priya Natarajan',
    initials: 'PN',
    email: 'priya.natarajan@devflow.example',
    title: 'QA Engineer',
    avatarColor: '#00706a',
  },
  {
    id: 'u-3',
    name: 'Marcus Chen',
    initials: 'MC',
    email: 'marcus.chen@devflow.example',
    title: 'Backend Developer',
    avatarColor: '#b54708',
  },
  {
    id: 'u-4',
    name: 'Sofia Alvarez',
    initials: 'SA',
    email: 'sofia.alvarez@devflow.example',
    title: 'Product Manager',
    avatarColor: '#6e4bd8',
  },
  {
    id: 'u-5',
    name: 'Daniel Okafor',
    initials: 'DO',
    email: 'daniel.okafor@devflow.example',
    title: 'Tech Lead',
    avatarColor: '#344054',
  },
  {
    id: 'u-6',
    name: 'Hana Kim',
    initials: 'HK',
    email: 'hana.kim@devflow.example',
    title: 'UI/UX Designer',
    avatarColor: '#c11574',
  },
]
