<script setup>
/* Overlapping avatars for a group of people, e.g. project members. */
import { computed } from 'vue'
import BaseAvatar from './BaseAvatar.vue'

const props = defineProps({
  users: { type: Array, default: () => [] },
  max: { type: Number, default: 4 },
  size: { type: Number, default: 28 },
})

const visibleUsers = computed(() => props.users.slice(0, props.max))
const hiddenCount = computed(() => Math.max(0, props.users.length - props.max))
const label = computed(() => {
  const count = props.users.length
  const names = props.users.map((user) => user.name).join(', ')
  return `${count} ${count === 1 ? 'member' : 'members'}: ${names}`
})
</script>

<template>
  <div class="avatar-stack" role="img" :aria-label="label" :title="label">
    <BaseAvatar
      v-for="user in visibleUsers"
      :key="user.id"
      :user="user"
      :size="size"
      decorative
      class="avatar-stack__item"
    />
    <span
      v-if="hiddenCount"
      class="avatar-stack__more"
      :style="{ width: `${size}px`, height: `${size}px` }"
      aria-hidden="true"
    >
      +{{ hiddenCount }}
    </span>
  </div>
</template>

<style scoped>
.avatar-stack {
  display: inline-flex;
  align-items: center;
}

.avatar-stack__item,
.avatar-stack__more {
  box-shadow: 0 0 0 2px var(--color-bg-surface);
}

.avatar-stack > * + * {
  margin-left: -6px;
}

.avatar-stack__more {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  background: var(--color-gray-100);
  color: var(--color-gray-700);
  font-size: 11px;
  font-weight: var(--weight-semibold);
}
</style>
