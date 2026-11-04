<script setup>
/*
 * A checklist of people (avatar, name, title), bound with v-model to an array of user ids.
 * `lockedIds` stay checked and can't be changed (e.g. yourself when creating a private channel).
 */
import BaseAvatar from '@/components/base/BaseAvatar.vue'

const model = defineModel({ type: Array, default: () => [] })

defineProps({
  users: { type: Array, default: () => [] },
  currentUserId: { type: String, default: null },
  lockedIds: { type: Array, default: () => [] },
  /** id of the first checkbox, so a form error can focus it. */
  firstId: { type: String, default: undefined },
})
</script>

<template>
  <ul role="list" class="member-checklist">
    <li v-for="(user, index) in users" :key="user.id">
      <label class="member-checklist__option" :class="{ 'is-locked': lockedIds.includes(user.id) }">
        <input
          :id="index === 0 ? firstId : undefined"
          v-model="model"
          type="checkbox"
          :value="user.id"
          :disabled="lockedIds.includes(user.id)"
        />
        <BaseAvatar :user="user" :size="28" decorative />
        <span class="member-checklist__text">
          <span class="member-checklist__name">
            {{ user.name }}<template v-if="user.id === currentUserId"> (you)</template>
          </span>
          <span class="member-checklist__title">{{ user.title }}</span>
        </span>
      </label>
    </li>
  </ul>
</template>

<style scoped>
.member-checklist {
  display: grid;
  gap: var(--space-1);
  max-height: 280px;
  margin: 0;
  padding: var(--space-2);
  overflow-y: auto;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
}

@media (min-width: 560px) {
  .member-checklist {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.member-checklist__option {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.member-checklist__option:hover {
  background: var(--color-bg-hover);
}

.member-checklist__option.is-locked {
  cursor: default;
}

.member-checklist__text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.3;
}

.member-checklist__name {
  color: var(--color-text);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.member-checklist__title {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
</style>
