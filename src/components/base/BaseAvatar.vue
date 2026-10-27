<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** A user object: { name, initials?, avatarColor? }. Null renders "Unassigned". */
  user: { type: Object, default: null },
  size: { type: Number, default: 28 },
  /** Adds the name as a tooltip (useful when only the avatar is shown). */
  showTooltip: { type: Boolean, default: false },
  /** Hide from screen readers when the name is already written next to the avatar. */
  decorative: { type: Boolean, default: false },
})

const initials = computed(() => {
  if (!props.user) return '?'
  if (props.user.initials) return props.user.initials
  return props.user.name
    .split(' ')
    .map((part) => part[0])
    .slice(0, 2)
    .join('')
    .toUpperCase()
})

const label = computed(() => props.user?.name ?? 'Unassigned')

const style = computed(() => ({
  width: `${props.size}px`,
  height: `${props.size}px`,
  fontSize: `${Math.round(props.size * 0.4)}px`,
  backgroundColor: props.user?.avatarColor ?? 'var(--color-gray-300)',
}))
</script>

<template>
  <span
    class="avatar"
    :style="style"
    :role="decorative ? undefined : 'img'"
    :aria-label="decorative ? undefined : label"
    :aria-hidden="decorative ? 'true' : undefined"
    :title="showTooltip ? label : undefined"
  >
    {{ initials }}
  </span>
</template>

<style scoped>
.avatar {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  color: #fff;
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
  line-height: 1;
  user-select: none;
}
</style>
