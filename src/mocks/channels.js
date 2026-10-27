/*
 * MOCK DATA (Phase 5). Replaced by GET /api/projects/{id}/channels.
 *
 * Channel shape (planned API contract):
 *   id, projectId, name (lowercase, unique in the project, shown as #name),
 *   description, createdById, createdAt (ISO)
 * Every project member can read and post in every channel of the project.
 */
import { hoursAgo } from './mockHelpers.js'

const DAY = 24

export const mockChannels = [
  {
    id: 'c-web-general',
    projectId: 'p-web',
    name: 'general',
    description: 'Announcements and anything about the Customer Portal.',
    createdById: 'u-5',
    createdAt: hoursAgo(60 * DAY),
  },
  {
    id: 'c-web-frontend',
    projectId: 'p-web',
    name: 'frontend',
    description: 'UI work, code reviews and design questions.',
    createdById: 'u-1',
    createdAt: hoursAgo(55 * DAY),
  },
  {
    id: 'c-web-qa',
    projectId: 'p-web',
    name: 'qa',
    description: 'Test runs, failures and retests.',
    createdById: 'u-2',
    createdAt: hoursAgo(40 * DAY),
  },
  {
    id: 'c-pay-general',
    projectId: 'p-pay',
    name: 'general',
    description: 'Announcements and anything about the Payments API.',
    createdById: 'u-5',
    createdAt: hoursAgo(50 * DAY),
  },
  {
    id: 'c-pay-api-design',
    projectId: 'p-pay',
    name: 'api-design',
    description: 'Endpoint and contract decisions before they ship.',
    createdById: 'u-3',
    createdAt: hoursAgo(45 * DAY),
  },
  {
    id: 'c-fld-general',
    projectId: 'p-fld',
    name: 'general',
    description: 'Kick-off planning for the Field Service App.',
    createdById: 'u-4',
    createdAt: hoursAgo(2 * DAY),
  },
]
