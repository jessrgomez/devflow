<script setup>
/*
 * "Join call" and "Start call" for a project's call link (Team Chat, the project board, Meetings).
 * Both open the link in a new tab, or in the call's app on Android (the app hands links to other
 * sites to the phone). "Start call" also tells the team (POST /calls: a message in the project
 * group, a live "Join" for whoever is online), at most once every 3 minutes per project.
 *
 * Hidden without Meetings in the project, without a call link, and offline (the call needs the
 * server's link and the team's devices). DevFlow knows who started a call and when, not who is in it.
 */
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { startCall } from '@/services/meetingService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { isSafeMeetingLink, meetingProvider } from '@/utils/meetingLink.js'

const props = defineProps({
  project: { type: Object, required: true },
  /** Smaller buttons, for page and conversation headers. */
  compact: { type: Boolean, default: false },
  /** Show "Start call" too (where it's offered). */
  withStart: { type: Boolean, default: true },
})

const emit = defineEmits(['started'])

const auth = useAuthStore()
const toast = useToastStore()
const perms = usePermissions(computed(() => props.project))

const link = computed(() => (isSafeMeetingLink(props.project.meetingUrl) ? props.project.meetingUrl : ''))
const visible = computed(() => !auth.isOffline && Boolean(link.value) && perms.canIn(PROJECT_PERMISSIONS.VIEW_MEETINGS))
const canStart = computed(() => props.withStart && perms.canIn(PROJECT_PERMISSIONS.START_CALLS))
const provider = computed(() => meetingProvider(link.value))
const starting = ref(false)

/** The link opens on its own (it's an <a>); this only tells the team. */
async function announce() {
  if (starting.value) return
  starting.value = true
  try {
    const call = await startCall(props.project.id)
    toast.success(`Call started. ${props.project.name}’s team was told in the project group.`)
    emit('started', call)
  } catch (err) {
    // 429: someone started one a moment ago. The call opened anyway: the team is already there.
    toast.info(err?.message || 'The call opened, but your team couldn’t be told. Try again in a moment.')
  } finally {
    starting.value = false
  }
}
</script>

<template>
  <div v-if="visible" class="call-actions" :class="{ 'call-actions--compact': compact }">
    <a
      :href="link"
      target="_blank"
      rel="noopener noreferrer"
      class="btn btn--secondary"
      :class="{ 'btn--sm': compact }"
      :title="provider ? `Opens ${provider}` : undefined"
    >
      <AppIcon name="video" :size="16" />
      Join call
    </a>
    <a
      v-if="canStart"
      :href="link"
      target="_blank"
      rel="noopener noreferrer"
      class="btn btn--primary"
      :class="{ 'btn--sm': compact }"
      :aria-disabled="starting"
      title="Opens the call and tells your team in the project group"
      @click="announce"
    >
      <AppIcon name="play" :size="16" />
      Start call
    </a>
  </div>
</template>

<style scoped>
.call-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.call-actions .btn {
  text-decoration: none;
}
</style>
