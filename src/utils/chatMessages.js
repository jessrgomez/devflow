/*
 * Team Chat helpers: conversation keys, @mentions, splitting a message into
 * text / mention / task-link pieces, and grouping messages for display.
 * Pure functions (no Vue), shared by the chat UI and the mock database.
 *
 * A conversation is a channel or a ticket discussion (the conversation of one task):
 *   { type: 'channel', id: 'c-web-general' }   { type: 'ticket', id: 't-142' }
 */
import { LOCALE, localDayKey } from './dates.js'

export const MESSAGE_MAX = 2000
const MENTION_SUGGESTION_LIMIT = 6
const GROUP_WINDOW_MS = 5 * 60 * 1000
const listFormat = new Intl.ListFormat(LOCALE, { type: 'conjunction' })

/** "Priya Natarajan, Marcus Chen and Hana Kim" */
export function formatNameList(names) {
  return listFormat.format(names)
}

/** 'channel:c-web-general' or 'ticket:t-142' */
export function conversationKey(conversation) {
  return `${conversation.type}:${conversation.id}`
}

export function parseConversationKey(key) {
  const separator = key.indexOf(':')
  return { type: key.slice(0, separator), id: key.slice(separator + 1) }
}

// ---------- Mentions ----------

const escapeRegExp = (text) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
// A mention ends where the name ends: "@Alex Rivera," mentions Alex, "@Alex Riveras" doesn't.
const NAME_END = '(?![\\p{L}\\p{N}])'

/** The users mentioned as "@Full Name" in a message (case-insensitive). */
export function findMentionedUsers(body, users) {
  return users.filter((user) => new RegExp(`@${escapeRegExp(user.name)}${NAME_END}`, 'iu').test(body))
}

/**
 * The "@query" typed just before the caret, or null. `start` is the index of
 * the "@", so the query can be replaced with the chosen name.
 */
export function findMentionQuery(text, caret) {
  const match = text.slice(0, caret).match(/(?:^|[\s(])@([^\s@][^@\n]{0,29})?$/u)
  if (!match) return null
  const query = match[1] ?? ''
  if (/\s$/.test(query)) return null // a finished name followed by a space
  return { start: caret - query.length - 1, query }
}

/** People whose name, or any word of it, starts with the query. Full-name matches first. */
export function suggestMentions(users, query) {
  const needle = query.trim().toLowerCase()
  return users
    .map((user) => {
      const name = user.name.toLowerCase()
      if (name.startsWith(needle)) return { user, rank: 0 }
      return { user, rank: name.split(/\s+/).some((word) => word.startsWith(needle)) ? 1 : -1 }
    })
    .filter((match) => match.rank >= 0)
    .sort((a, b) => a.rank - b.rank || a.user.name.localeCompare(b.user.name))
    .slice(0, MENTION_SUGGESTION_LIMIT)
    .map((match) => match.user)
}

// ---------- Rendering a message ----------

const TASK_KEY_PATTERN = /\b[A-Z][A-Z0-9]{1,9}-\d+\b/g

function splitTaskKeys(text, tasksByKey) {
  const segments = []
  let last = 0
  for (const match of text.matchAll(TASK_KEY_PATTERN)) {
    const task = tasksByKey[match[0]]
    if (!task) continue
    if (match.index > last) segments.push({ type: 'text', text: text.slice(last, match.index) })
    segments.push({ type: 'task', task, text: match[0] })
    last = match.index + match[0].length
  }
  if (last < text.length) segments.push({ type: 'text', text: text.slice(last) })
  return segments
}

/**
 * Splits a message body into pieces to render (never as HTML):
 *   { type: 'text', text } | { type: 'mention', user, text } | { type: 'task', task, text }
 * Only `mentionedUsers` become mentions and only keys in `tasksByKey` become
 * links, so text that merely looks like a mention or a key stays plain text.
 */
export function parseMessageBody(body, { mentionedUsers = [], tasksByKey = {} } = {}) {
  if (mentionedUsers.length === 0) return splitTaskKeys(body, tasksByKey)

  const usersByName = new Map(mentionedUsers.map((user) => [user.name.toLowerCase(), user]))
  // Longest names first, so a longer name wins over one it starts with.
  const names = [...mentionedUsers]
    .sort((a, b) => b.name.length - a.name.length)
    .map((user) => escapeRegExp(user.name))
  const pattern = new RegExp(`@(${names.join('|')})${NAME_END}`, 'giu')

  const segments = []
  let last = 0
  for (const match of body.matchAll(pattern)) {
    if (match.index > last) segments.push(...splitTaskKeys(body.slice(last, match.index), tasksByKey))
    segments.push({ type: 'mention', user: usersByName.get(match[1].toLowerCase()), text: match[0] })
    last = match.index + match[0].length
  }
  if (last < body.length) segments.push(...splitTaskKeys(body.slice(last), tasksByKey))
  return segments
}

/**
 * Messages (oldest first) grouped by local day. Within a day, consecutive
 * messages by one author a few minutes apart share a header (startsGroup).
 * The first message by someone else after `unreadAfter` gets the "New" divider.
 * Returns [{ dayKey, items: [{ message, startsGroup, startsUnread }] }].
 */
export function groupMessagesByDay(messages, { unreadAfter = null, currentUserId = null } = {}) {
  const unreadAfterMs = unreadAfter ? Date.parse(unreadAfter) : null
  const days = []
  let previous = null
  let unreadMarked = false

  for (const message of messages) {
    const dayKey = localDayKey(message.createdAt)
    if (days.at(-1)?.dayKey !== dayKey) {
      days.push({ dayKey, items: [] })
      previous = null
    }
    const createdMs = Date.parse(message.createdAt)
    const startsUnread =
      !unreadMarked && unreadAfterMs !== null && createdMs > unreadAfterMs && message.authorId !== currentUserId
    if (startsUnread) unreadMarked = true

    const startsGroup =
      startsUnread ||
      !previous ||
      previous.authorId !== message.authorId ||
      createdMs - Date.parse(previous.createdAt) > GROUP_WINDOW_MS
    days.at(-1).items.push({ message, startsGroup, startsUnread })
    previous = message
  }
  return days
}
