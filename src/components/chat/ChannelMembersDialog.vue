<script setup>
/*
 * Who is in a private channel. Its members add or take people off (with chat.manage_channels) or
 * leave it (anyone who can post); the others only see the list. `submit(memberIds)` saves and
 * throws on failure.
 */
import { computed, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import MemberChecklist from '@/components/base/MemberChecklist.vue'
import { useConfirmStore } from '@/stores/confirmStore.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  channel: { type: Object, default: null },
  /** The project's members (users): who can be in the channel. */
  members: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  currentUserId: { type: String, default: null },
  canEdit: { type: Boolean, default: false },
  /** Anyone in the channel who can post may leave it, even without canEdit. */
  canLeave: { type: Boolean, default: false },
  submit: { type: Function, required: true },
})

const emit = defineEmits(['close'])

const chosen = ref([])
const saving = ref(false)
const saveError = ref('')

watch(
  () => [props.open, props.channel?.id],
  ([open]) => {
    if (!open || !props.channel) return
    chosen.value = [...props.channel.memberIds]
    saveError.value = ''
  },
  { immediate: true },
)

const sameAsSaved = computed(
  () =>
    chosen.value.length === props.channel?.memberIds.length &&
    chosen.value.every((id) => props.channel.memberIds.includes(id)),
)
// Members who left the project stay listed until someone takes them off.
// Deactivated people already in the channel stay listed; others can't be added (the API refuses them).
const people = computed(() => {
  const inChannel = new Set(props.channel?.memberIds ?? [])
  const addable = props.members.filter((user) => user.active !== false || inChannel.has(user.id))
  const onProject = new Set(props.members.map((user) => user.id))
  const former = (props.channel?.memberIds ?? []).filter((id) => !onProject.has(id)).map((id) => props.usersById[id]).filter(Boolean)
  return [...addable, ...former]
})
const currentMembers = computed(() => (props.channel?.memberIds ?? []).map((id) => props.usersById[id]).filter(Boolean))

async function save(memberIds) {
  saving.value = true
  saveError.value = ''
  try {
    await props.submit(memberIds)
    emit('close')
  } catch (err) {
    saveError.value = err?.message || 'Something went wrong. Please try again.'
  } finally {
    saving.value = false
  }
}

const confirm = useConfirmStore()

async function leave() {
  const ok = await confirm.ask({
    title: `Leave #${props.channel.name}?`,
    message: 'You won’t see it any more unless someone adds you back.',
    confirmLabel: 'Leave channel',
    tone: 'danger',
  })
  if (ok) save(props.channel.memberIds.filter((id) => id !== props.currentUserId))
}
</script>

<template>
  <BaseDialog :open="open" :title="channel ? `Members · #${channel.name}` : 'Members'" @close="emit('close')">
    <p class="channel-members__intro">
      A private channel is only for its members: nobody else sees it, its messages or its name, admins included.
    </p>

    <div v-if="saveError" class="form-alert" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>{{ saveError }}</span>
    </div>

    <MemberChecklist
      v-if="canEdit"
      v-model="chosen"
      :users="people"
      :current-user-id="currentUserId"
      first-id="channel-members-first"
    />
    <ul v-else role="list" class="channel-members__list">
      <li v-for="user in currentMembers" :key="user.id" class="channel-members__person">
        <BaseAvatar :user="user" :size="28" decorative />
        <span>{{ user.name }}<template v-if="user.id === currentUserId"> (you)</template></span>
      </li>
    </ul>

    <template #footer>
      <button
        v-if="(canEdit || canLeave) && channel?.memberIds.includes(currentUserId)"
        type="button"
        class="btn btn--secondary channel-members__leave"
        :disabled="saving"
        @click="leave"
      >
        Leave channel
      </button>
      <button type="button" class="btn btn--secondary" :disabled="saving" @click="emit('close')">
        {{ canEdit ? 'Cancel' : 'Close' }}
      </button>
      <button
        v-if="canEdit"
        type="button"
        class="btn btn--primary"
        :disabled="saving || sameAsSaved || chosen.length === 0"
        @click="save(chosen)"
      >
        {{ saving ? 'Saving…' : 'Save members' }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.channel-members__intro {
  margin-bottom: var(--space-3);
  color: var(--color-text-secondary);
}

.channel-members__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.channel-members__person {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.channel-members__leave {
  margin-right: auto;
}
</style>
