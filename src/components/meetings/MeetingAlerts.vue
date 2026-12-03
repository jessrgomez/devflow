<script setup>
/*
 * Live call and meeting alerts on every page (AppLayout), as toasts with a "Join" button:
 *   - "call.started": someone else started a call in one of your projects
 *   - a meeting_reminder notification: one of your meetings starts in 10 minutes (the notification
 *     itself is in the bell menu too)
 * Only while the page is open: Android notifications with the app closed are a later option.
 */
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { fetchMeeting } from '@/services/meetingService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { isSafeMeetingLink } from '@/utils/meetingLink.js'

const auth = useAuthStore()
const toast = useToastStore()
const workspace = useWorkspaceStore()

function join(url) {
  return isSafeMeetingLink(url) ? { label: 'Join', href: url } : null
}

/** The meeting's link to join, or null (the reminder is still worth showing, without the button). */
async function joinUrlOf(meetingId) {
  try {
    return (await fetchMeeting(meetingId)).joinUrl
  } catch {
    return null
  }
}

async function remind(notification) {
  const url = await joinUrlOf(notification.subject.meetingId)
  toast.show(`${notification.target} ${notification.message}.`, { tone: 'info', action: join(url) })
}

useLiveEvents((event) => {
  if (event.type === 'call.started' && event.data?.startedBy !== auth.user?.id) {
    const project = workspace.projectsById[event.projectId]
    const where = project ? ` in ${project.name}` : ''
    toast.show(`${event.data.startedByName} started a call${where}.`, { tone: 'info', action: join(event.data.url) })
  }
  if (event.type === 'notification.created' && event.data?.type === 'meeting_reminder' && event.data.subject?.meetingId) {
    remind(event.data)
  }
})
</script>

<template>
  <span hidden />
</template>
