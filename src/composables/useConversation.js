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
 */
export function useConversation(conversationSource) {
  const key = computed(() => {
    const conversation = toValue(conversationSource)
    return conversation ? conversationKey(conversation) : null
  })
  const { data, status, error, reload } = useAsyncData(key, (currentKey) =>
    fetchConversation(parseConversationKey(currentKey)),
  )

  const messages = computed(() => data.value?.messages ?? [])
  const lastReadAt = computed(() => data.value?.lastReadAt ?? null)

  /** Resolves with { message, notifiedUserIds }. */
  async function send(body) {
    const sentTo = key.value
    const saved = await postMessage(parseConversationKey(sentTo), { body })
    // Ignore the result if the user moved to another conversation meanwhile.
    if (key.value === sentTo && data.value) {
      data.value = { ...data.value, messages: [...data.value.messages, saved.message] }
    }
    return saved
  }

  return { key, messages, lastReadAt, status, error, reload, send }
}
