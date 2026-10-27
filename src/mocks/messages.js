/*
 * MOCK DATA (Phase 5). Replaced by GET /api/channels/{id}/messages and
 * GET /api/tasks/{id}/messages (ticket discussions).
 *
 * Message shape (planned API contract):
 *   id, projectId,
 *   conversationType: 'channel' | 'ticket'
 *   conversationId    a channel id, or the task id for a ticket discussion
 *   authorId, body (plain text; "@Full Name" mentions, task keys like WEB-142)
 *   mentionIds        users mentioned in the body (worked out by the server)
 *   createdAt (ISO)
 *
 * Read markers: when the signed-in user last read each conversation
 * (`${conversationType}:${conversationId}`). Later messages by others are unread.
 */
import { hoursAgo, minutesAgo } from './mockHelpers.js'

const DAY = 24

function message(fields) {
  return { mentionIds: [], ...fields }
}

export const mockMessages = [
  // ---------- Customer Portal (WEB): channels ----------
  message({
    id: 'm-web-gen-1',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-general',
    authorId: 'u-4',
    body: 'Sprint 14 goal: ship invoice history and stabilize checkout. The demo is next Thursday.',
    createdAt: hoursAgo(2 * DAY + 3),
  }),
  message({
    id: 'm-web-gen-2',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-general',
    authorId: 'u-5',
    body: 'v2.13.0 is on staging. Please smoke-test checkout before Friday.',
    createdAt: hoursAgo(4.5),
  }),
  message({
    id: 'm-web-gen-3',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-general',
    authorId: 'u-6',
    body: 'Updated invoice history designs are in the design file. @Alex Rivera the stacked layout under 560px changed slightly, see WEB-142.',
    mentionIds: ['u-1'],
    createdAt: hoursAgo(3.5),
  }),
  message({
    id: 'm-web-fe-1',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-frontend',
    authorId: 'u-5',
    body: 'Reminder: the charting upgrade (WEB-144) drops unused locales, so check any page with charts after rebasing.',
    createdAt: hoursAgo(1 * DAY + 2),
  }),
  message({
    id: 'm-web-fe-2',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-frontend',
    authorId: 'u-1',
    body: 'Sticky header for the invoice table is pushed. WEB-142 is close.',
    createdAt: hoursAgo(3),
  }),
  message({
    id: 'm-web-fe-3',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-frontend',
    authorId: 'u-5',
    body: 'Nice. Can someone also look at the date picker in Safari? WEB-145 is critical.',
    createdAt: hoursAgo(2.8),
  }),
  message({
    id: 'm-web-fe-4',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-frontend',
    authorId: 'u-1',
    body: 'On it after lunch.',
    createdAt: hoursAgo(2.7),
  }),
  message({
    id: 'm-web-fe-5',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-frontend',
    authorId: 'u-3',
    body: 'Heads-up: the invoices endpoint now returns 20 per page with a cursor (WEB-133).',
    createdAt: minutesAgo(50),
  }),
  message({
    id: 'm-web-qa-1',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-qa',
    authorId: 'u-2',
    body: 'Checkout regression pass started. Results are going into the QA Center as I go.',
    createdAt: hoursAgo(20),
  }),
  message({
    id: 'm-web-qa-2',
    projectId: 'p-web',
    conversationType: 'channel',
    conversationId: 'c-web-qa',
    authorId: 'u-2',
    body: 'TC-311 fails on Safari 17: Pay now stays disabled with a saved card. Checking a few more devices before filing a bug.',
    createdAt: hoursAgo(2),
  }),

  // ---------- Customer Portal (WEB): ticket discussions ----------
  message({
    id: 'm-web-142-1',
    projectId: 'p-web',
    conversationType: 'ticket',
    conversationId: 't-142',
    authorId: 'u-6',
    body: 'Sorting by amount should keep failed payments at the top. Is that doable?',
    createdAt: hoursAgo(1 * DAY + 1),
  }),
  message({
    id: 'm-web-142-2',
    projectId: 'p-web',
    conversationType: 'ticket',
    conversationId: 't-142',
    authorId: 'u-1',
    body: 'Yes, I’ll add a secondary sort on status.',
    createdAt: hoursAgo(1 * DAY),
  }),
  message({
    id: 'm-web-142-3',
    projectId: 'p-web',
    conversationType: 'ticket',
    conversationId: 't-142',
    authorId: 'u-1',
    body: 'Sticky header fix is pushed. Can someone check it on an iPad?',
    createdAt: minutesAgo(70),
  }),
  message({
    id: 'm-web-136-1',
    projectId: 'p-web',
    conversationType: 'ticket',
    conversationId: 't-136',
    authorId: 'u-3',
    body: 'Checkout API changes for saved cards are deployed to staging, ready for the regression pass.',
    createdAt: hoursAgo(5),
  }),
  message({
    id: 'm-web-136-2',
    projectId: 'p-web',
    conversationType: 'ticket',
    conversationId: 't-136',
    authorId: 'u-2',
    body: '@Alex Rivera can you check the saved-card flow on Safari? TC-311 fails there.',
    mentionIds: ['u-1'],
    createdAt: minutesAgo(25),
  }),
  message({
    id: 'm-web-147-1',
    projectId: 'p-web',
    conversationType: 'ticket',
    conversationId: 't-147',
    authorId: 'u-3',
    body: 'Found it: two lookups race when the postal code is typed first. The fix will be in review soon.',
    createdAt: minutesAgo(40),
  }),

  // ---------- Payments API (PAY) ----------
  message({
    id: 'm-pay-gen-1',
    projectId: 'p-pay',
    conversationType: 'channel',
    conversationId: 'c-pay-general',
    authorId: 'u-5',
    body: 'Refund idempotency (PAY-58) is the priority this sprint. Webhook reliability comes right after.',
    createdAt: hoursAgo(1 * DAY + 4),
  }),
  message({
    id: 'm-pay-api-1',
    projectId: 'p-pay',
    conversationType: 'channel',
    conversationId: 'c-pay-api-design',
    authorId: 'u-3',
    body: 'Proposal: retries reuse the same Idempotency-Key and get the stored response back. Thoughts?',
    createdAt: hoursAgo(6),
  }),
  message({
    id: 'm-pay-api-2',
    projectId: 'p-pay',
    conversationType: 'channel',
    conversationId: 'c-pay-api-design',
    authorId: 'u-5',
    body: 'Agreed. @Alex Rivera can you add the new error codes to the spec as part of PAY-55?',
    mentionIds: ['u-1'],
    createdAt: hoursAgo(5),
  }),
  message({
    id: 'm-pay-58-1',
    projectId: 'p-pay',
    conversationType: 'ticket',
    conversationId: 't-p58',
    authorId: 'u-3',
    body: 'Keys are stored for 24h. Open question: should retries reuse the same key?',
    createdAt: hoursAgo(2),
  }),
]

/** userId -> { conversationKey: lastReadAt } */
export const mockReadMarkers = {
  'u-1': {
    'channel:c-web-general': hoursAgo(1 * DAY), // the last two messages are unread
    'channel:c-web-frontend': hoursAgo(2.7), // Marcus's heads-up is unread
    'channel:c-web-qa': hoursAgo(1),
    'ticket:t-142': minutesAgo(70),
    'ticket:t-136': hoursAgo(4), // Priya's mention is unread
    'channel:c-pay-general': hoursAgo(1 * DAY),
    'channel:c-pay-api-design': hoursAgo(4),
    'ticket:t-p58': hoursAgo(1),
  },
}
