/*
 * Team Chat: channels, ticket discussions (one conversation per task) and messages.
 * A conversation is { type: 'channel' | 'ticket', id } (see utils/chatMessages.js);
 * a channel's endpoints are under /api/channels/{id}, a discussion's under /api/tasks/{id}.
 *   fetchProjectChat(projectId)         -> GET  /api/projects/{projectId}/channels     (with unread counts)
 *                                          GET  /api/projects/{projectId}/discussions  (tasks that have messages)
 *                                          GET  /api/projects/{projectId}/tasks
 *   fetchConversation(conversation)     -> GET  .../messages
 *   postMessage(conversation, input)    -> POST .../messages
 *   markConversationRead(conversation)  -> PUT  .../read
 *   createChannel(projectId, input)     -> POST /api/projects/{projectId}/channels
 *   updateChannelMembers(id, memberIds) -> PUT  /api/channels/{id}/members   (private channels)
 * Messages from others arrive live ("message.created", see liveService.js).
 */
import { api } from './http.js'

function conversationPath(conversation) {
  const collection = conversation.type === 'channel' ? 'channels' : 'tasks'
  return `/${collection}/${encodeURIComponent(conversation.id)}`
}

/** { channels: [channel + summary], discussions: [{ taskId, ...summary }], tasks } */
export async function fetchProjectChat(projectId) {
  const base = `/projects/${encodeURIComponent(projectId)}`
  const options = { simulatable: true }
  const [channels, discussions, tasks] = await Promise.all([
    api.get(`${base}/channels`, options),
    api.get(`${base}/discussions`, options),
    api.get(`${base}/tasks`, options),
  ])
  return { channels, discussions, tasks }
}

/** { messages (oldest first), lastReadAt }; lastReadAt is your read marker before this visit. */
export function fetchConversation(conversation) {
  return api.get(`${conversationPath(conversation)}/messages`, { simulatable: true })
}

/** input: { body }. Resolves with { message, notifiedUserIds }. */
export function postMessage(conversation, input) {
  return api.post(`${conversationPath(conversation)}/messages`, { body: input })
}

/** Resolves with { lastReadAt }. */
export function markConversationRead(conversation) {
  return api.put(`${conversationPath(conversation)}/read`)
}

/** input: { name, description, isPrivate?, memberIds? } (a private channel starts with you and memberIds) */
export function createChannel(projectId, input) {
  return api.post(`/projects/${encodeURIComponent(projectId)}/channels`, { body: input })
}

/** A private channel's members (its members change them; leaving yourself out leaves it). Resolves with the channel. */
export function updateChannelMembers(channelId, memberIds) {
  return api.put(`/channels/${encodeURIComponent(channelId)}/members`, { body: { memberIds } })
}
