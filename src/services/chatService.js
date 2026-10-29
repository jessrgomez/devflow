/*
 * Team Chat: channels, ticket discussions (one conversation per task) and messages.
 * A conversation is { type: 'channel' | 'ticket', id } (see utils/chatMessages.js).
 *
 * NOW: backed by the in-memory mock database (src/mocks). Messages last until
 * the page is reloaded, and nobody else is online, so teammates' messages only
 * come from the seed data.
 * PHASE 8: replace each body with a REST call, keeping names and return shapes,
 * and add real-time delivery of new messages:
 *   fetchProjectChat(projectId)         -> GET  /api/projects/{projectId}/channels     (with unread counts)
 *                                          GET  /api/projects/{projectId}/discussions  (tasks that have messages)
 *                                          GET  /api/projects/{projectId}/tasks
 *   fetchConversation(conversation)     -> GET  /api/channels/{id}/messages  or  /api/tasks/{id}/messages
 *   postMessage(conversation, input)    -> POST /api/channels/{id}/messages  or  /api/tasks/{id}/messages
 *   markConversationRead(conversation)  -> PUT  /api/channels/{id}/read      or  /api/tasks/{id}/read
 *   createChannel(projectId, input)     -> POST /api/projects/{projectId}/channels
 *
 * Supports the dev-only ?mock=loading, ?mock=error and ?mock=save-error switches.
 */
import { mockResponse, mockWrite } from '@/mocks/mockHelpers.js'
import {
  insertChannel,
  insertMessage,
  markConversationRead as markReadInDb,
  mockDb,
  readMarkerFor,
} from '@/mocks/mockDatabase.js'
import { getMockCurrentUserId } from '@/mocks/users.js'

const oldestFirst = (a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt)

function messagesIn(conversation) {
  return mockDb.messages
    .filter((message) => message.conversationType === conversation.type && message.conversationId === conversation.id)
    .sort(oldestFirst)
}

/** Unread means newer than your read marker and written by someone else. */
function summarize(conversation) {
  const messages = messagesIn(conversation)
  const lastReadMs = Date.parse(readMarkerFor(conversation) ?? '') || 0
  const unread = messages.filter(
    (message) => message.authorId !== getMockCurrentUserId() && Date.parse(message.createdAt) > lastReadMs,
  )
  return {
    messageCount: messages.length,
    lastMessageAt: messages.at(-1)?.createdAt ?? null,
    unreadCount: unread.length,
    unreadMentionCount: unread.filter((message) => message.mentionIds.includes(getMockCurrentUserId())).length,
  }
}

function buildProjectChat(projectId) {
  if (!mockDb.projects.some((project) => project.id === projectId)) {
    throw new Error(`Project "${projectId}" was not found`)
  }
  const tasks = mockDb.tasks.filter((task) => task.projectId === projectId)

  return {
    channels: mockDb.channels
      .filter((channel) => channel.projectId === projectId)
      .map((channel) => ({ ...channel, ...summarize({ type: 'channel', id: channel.id }) })),
    discussions: tasks
      .map((task) => ({ taskId: task.id, ...summarize({ type: 'ticket', id: task.id }) }))
      .filter((discussion) => discussion.messageCount > 0),
    tasks,
  }
}

/** { channels: [channel + summary], discussions: [{ taskId, ...summary }], tasks } */
export function fetchProjectChat(projectId) {
  return mockResponse(() => buildProjectChat(projectId), { scenarioAware: true })
}

/** { messages (oldest first), lastReadAt } — lastReadAt is your read marker before this visit. */
export function fetchConversation(conversation) {
  return mockResponse(
    () => {
      if (conversation.type === 'channel' && !mockDb.channels.some((channel) => channel.id === conversation.id)) {
        throw new Error('This channel no longer exists.')
      }
      return { messages: messagesIn(conversation), lastReadAt: readMarkerFor(conversation) }
    },
    { scenarioAware: true },
  )
}

/** input: { body }. Resolves with { message, notifiedUserIds }. */
export function postMessage(conversation, input) {
  return mockWrite(() => insertMessage(conversation, input))
}

/** Resolves with { lastReadAt }. */
export function markConversationRead(conversation) {
  return mockWrite(() => markReadInDb(conversation))
}

/** input: { name, description } */
export function createChannel(projectId, input) {
  return mockWrite(() => insertChannel(projectId, input))
}
