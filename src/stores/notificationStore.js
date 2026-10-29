/*
 * The signed-in user's notifications. Shared because the bell menu shows them
 * and Team Chat reads them when you open the conversation they point to.
 * Marking as read updates the list right away and is undone if saving fails.
 * New notifications, and reading done in your other tabs, arrive live.
 */
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { fetchNotifications, markNotificationsRead } from '@/services/notificationService.js'
import { useLiveStore } from './liveStore.js'
import { useToastStore } from './toastStore.js'
import { isAboutConversation } from '@/utils/notifications.js'

export const useNotificationStore = defineStore('notifications', () => {
  const notifications = ref([])
  /** 'idle' | 'loading' | 'ready' | 'error' */
  const status = ref('idle')

  const unreadCount = computed(() => notifications.value.filter((notification) => !notification.read).length)

  async function load() {
    status.value = 'loading'
    try {
      notifications.value = await fetchNotifications()
      status.value = 'ready'
    } catch {
      status.value = 'error'
    }
  }

  function setRead(ids, read) {
    notifications.value = notifications.value.map((notification) =>
      ids.includes(notification.id) ? { ...notification, read } : notification,
    )
  }

  async function markRead(ids) {
    const unreadIds = notifications.value
      .filter((notification) => ids.includes(notification.id) && !notification.read)
      .map((notification) => notification.id)
    if (unreadIds.length === 0) return

    setRead(unreadIds, true)
    try {
      await markNotificationsRead(unreadIds)
    } catch {
      setRead(unreadIds, false)
      useToastStore().error('Couldn’t mark notifications as read. Try again in a moment.')
    }
  }

  function markAllRead() {
    return markRead(notifications.value.map((notification) => notification.id))
  }

  /**
   * Team Chat marked a conversation read; the server marks the notifications
   * about its messages read at the same time, so only the local list changes.
   */
  function applyConversationRead(conversation) {
    const ids = notifications.value
      .filter((notification) => isAboutConversation(notification, conversation))
      .map((notification) => notification.id)
    if (ids.length) setRead(ids, true)
  }

  /** Reloads without the loading state, e.g. after the live connection was down. */
  async function refresh() {
    try {
      notifications.value = await fetchNotifications()
    } catch {
      // Keep the list we have.
    }
  }

  useLiveStore().subscribe((event) => {
    if (status.value !== 'ready') return // not loaded yet: loading will include everything
    if (event.type === 'notification.created') {
      if (!notifications.value.some((notification) => notification.id === event.data.id)) {
        notifications.value = [event.data, ...notifications.value]
      }
    } else if (event.type === 'notifications.read') {
      setRead(event.data.ids, true)
    } else if (event.type === 'conversation.read') {
      applyConversationRead(event.data)
    } else if (event.type === 'resync') {
      refresh()
    }
  })

  return { notifications, status, unreadCount, load, markRead, markAllRead, applyConversationRead }
})
