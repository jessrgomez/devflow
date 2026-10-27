/*
 * MOCK DATA (Phase 1 only). Replaced by GET /api/notifications in Phase 5.
 * type: mention | assigned | review_requested | test_failed | deploy
 */
import { hoursAgo, minutesAgo } from './mockHelpers.js'

export const mockNotifications = [
  {
    id: 'n-1',
    type: 'mention',
    projectId: 'p-web',
    actorId: 'u-2',
    message: 'mentioned you on',
    target: 'WEB-136',
    excerpt: '@Alex can you check the saved-card flow on Safari?',
    createdAt: minutesAgo(25),
    read: false,
  },
  {
    id: 'n-2',
    type: 'review_requested',
    projectId: 'p-pay',
    actorId: 'u-3',
    message: 'requested your review on',
    target: 'PAY-61',
    createdAt: minutesAgo(55),
    read: false,
  },
  {
    id: 'n-3',
    type: 'assigned',
    projectId: 'p-web',
    actorId: 'u-5',
    message: 'assigned you',
    target: 'WEB-145',
    createdAt: hoursAgo(3),
    read: false,
  },
  {
    id: 'n-4',
    type: 'test_failed',
    projectId: 'p-web',
    actorId: 'u-2',
    message: 'reported a failed test on',
    target: 'WEB-136',
    createdAt: hoursAgo(2),
    read: true,
  },
  {
    id: 'n-5',
    type: 'deploy',
    projectId: 'p-web',
    actorId: 'u-5',
    message: 'deployed v2.13.0 to staging for',
    target: 'Customer Portal',
    createdAt: hoursAgo(4.5),
    read: true,
  },
]
