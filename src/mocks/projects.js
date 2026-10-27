/*
 * MOCK DATA (Phase 1 only). Replaced by GET /api/projects.
 * "Field Service App" intentionally has no tasks, sprint or test runs,
 * so the dashboard's empty states can be checked by selecting it.
 */

export const mockProjects = [
  {
    id: 'p-web',
    key: 'WEB',
    name: 'Customer Portal',
    description: 'Self-service portal for accounts, invoices and payments.',
    color: '#0070b8',
    memberIds: ['u-1', 'u-2', 'u-3', 'u-4', 'u-5', 'u-6'],
  },
  {
    id: 'p-pay',
    key: 'PAY',
    name: 'Payments API',
    description: 'Payment, refund and webhook services used by every client app.',
    color: '#00706a',
    memberIds: ['u-1', 'u-2', 'u-3', 'u-5'],
  },
  {
    id: 'p-fld',
    key: 'FLD',
    name: 'Field Service App',
    description: 'New mobile app for on-site technicians. Kick-off is next week.',
    color: '#6e4bd8',
    memberIds: ['u-1', 'u-4', 'u-6'],
  },
]
