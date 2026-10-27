/*
 * MOCK DATA. Replaced by GET /api/notifications (the signed-in user's notifications).
 *
 * Notification shape (planned API contract):
 *   id, userId (recipient), projectId, actorId, createdAt (ISO), read
 *   type: mention | discussion | assigned | review_requested | test_failed | deploy
 *   message + target  rendered as "<actor> <message> <target>", e.g. "mentioned you in #general"
 *   excerpt           optional quote (the message text for mentions and discussions)
 *   subject           what the notification opens, or null:
 *     { type: 'message', conversationType: 'channel', conversationId, channelName, messageId }
 *     { type: 'message', conversationType: 'ticket', conversationId, taskKey, messageId }
 *     { type: 'task', taskKey }
 *     { type: 'test_case', caseKey }
 */
import { hoursAgo, minutesAgo } from './mockHelpers.js'

export const mockNotifications = [
  {
    id: 'n-1',
    userId: 'u-1',
    type: 'mention',
    projectId: 'p-web',
    actorId: 'u-2',
    message: 'mentioned you in the discussion on',
    target: 'WEB-136',
    excerpt: '@Alex Rivera can you check the saved-card flow on Safari? TC-311 fails there.',
    subject: {
      type: 'message',
      conversationType: 'ticket',
      conversationId: 't-136',
      taskKey: 'WEB-136',
      messageId: 'm-web-136-2',
    },
    createdAt: minutesAgo(25),
    read: false,
  },
  {
    id: 'n-2',
    userId: 'u-1',
    type: 'review_requested',
    projectId: 'p-pay',
    actorId: 'u-3',
    message: 'requested your review on',
    target: 'PAY-61',
    subject: { type: 'task', taskKey: 'PAY-61' },
    createdAt: minutesAgo(55),
    read: false,
  },
  {
    id: 'n-3',
    userId: 'u-1',
    type: 'assigned',
    projectId: 'p-web',
    actorId: 'u-5',
    message: 'assigned you',
    target: 'WEB-145',
    subject: { type: 'task', taskKey: 'WEB-145' },
    createdAt: hoursAgo(3),
    read: false,
  },
  {
    id: 'n-6',
    userId: 'u-1',
    type: 'mention',
    projectId: 'p-web',
    actorId: 'u-6',
    message: 'mentioned you in',
    target: '#general',
    excerpt:
      'Updated invoice history designs are in the design file. @Alex Rivera the stacked layout under 560px changed slightly, see WEB-142.',
    subject: {
      type: 'message',
      conversationType: 'channel',
      conversationId: 'c-web-general',
      channelName: 'general',
      messageId: 'm-web-gen-3',
    },
    createdAt: hoursAgo(3.5),
    read: false,
  },
  {
    id: 'n-4',
    userId: 'u-1',
    type: 'test_failed',
    projectId: 'p-web',
    actorId: 'u-2',
    message: 'reported a failure in',
    target: 'TC-311',
    subject: { type: 'test_case', caseKey: 'TC-311' },
    createdAt: hoursAgo(2),
    read: true,
  },
  {
    id: 'n-5',
    userId: 'u-1',
    type: 'deploy',
    projectId: 'p-web',
    actorId: 'u-5',
    message: 'deployed v2.13.0 to staging for',
    target: 'Customer Portal',
    subject: null,
    createdAt: hoursAgo(4.5),
    read: true,
  },
  {
    id: 'n-7',
    userId: 'u-1',
    type: 'mention',
    projectId: 'p-pay',
    actorId: 'u-5',
    message: 'mentioned you in',
    target: '#api-design',
    excerpt: 'Agreed. @Alex Rivera can you add the new error codes to the spec as part of PAY-55?',
    subject: {
      type: 'message',
      conversationType: 'channel',
      conversationId: 'c-pay-api-design',
      channelName: 'api-design',
      messageId: 'm-pay-api-2',
    },
    createdAt: hoursAgo(5),
    read: true,
  },
]
