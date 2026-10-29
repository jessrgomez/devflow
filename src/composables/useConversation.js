import { computed, toValue } from 'vue'
import { useAsyncData } from './useAsyncData.js'
import { fetchConversation, postMessage } from '@/services/chatService.js'
import { conversationKey, parseConversationKey } from '@/utils/chatMessages.js'

/**
 * The messages of one conversation (a channel or a ticket discussion) and sending to it.
 *
 *   const conversation = useConversation(() => activeConversation.value) // { type, id } or null
 *
 * `lastReadAt` is your read marker from before this visit, used for the "New" divider.
 * `send` throws when the message can't be posted, so the composer can keep the text.
 * `receive` adds a message that arrived live (the view routes them here).
 */
export function useConversation(conversationSource) {
  const key = computed(() => {
    const conversation = toValue(conversationSource)
    return conversation ? conversationKey(conversation) : null
  })
  const { data, status, error, reload, refresh } = useAsyncData(key, (currentKey) =>
    fetchConversation(parseConversationKey(currentKey)),
  )

  const messages = computed(() => data.value?.messages ?? [])
  const lastReadAt = computed(() => data.value?.lastReadAt ?? null)

  /**
   * Adds a message to the open conversation, once: your own message comes back
   * live too, sometimes before the post itself has answered.
   * Returns true if it was added.
   */
  function addMessage(message) {
    if (!data.value || status.value !== 'success') return false
    const belongsHere =
      key.value === conversationKey({ type: message.conversationType, id: message.conversationId })
    if (!belongsHere || data.value.messages.some((existing) => existing.id === message.id)) return false
    data.value = { ...data.value, messages: [...data.value.messages, message] }
    return true
  }

  /** Resolves with { message, notifiedUserIds }. */
  async function send(body) {
    const sentTo = key.value
    const saved = await postMessage(parseConversationKey(sentTo), { body })
    // addMessage ignores it if the user moved to another conversation meanwhile.
    addMessage(saved.message)
    return saved
  }

  return { key, messages, lastReadAt, status, error, reload, refresh, send, receive: addMessage }
}
