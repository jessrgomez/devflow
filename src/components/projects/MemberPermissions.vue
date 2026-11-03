<script setup>
/*
 * What one member may do in a project, as switches: the permissions their roles give (`granted`),
 * each on unless restricted. Turning one off adds it to the member's restrictions (v-model).
 * A restriction only takes away; it never gives what the roles don't (ProjectPermissions.java).
 */
import { computed } from 'vue'
import { RESTRICTABLE_PERMISSIONS } from '@/constants/roles.js'

const props = defineProps({
  /** Restricted permission keys (v-model). Keys the roles don't give are kept as they are. */
  modelValue: { type: Array, default: () => [] },
  /** Permission keys the member's workspace and project roles give here. */
  granted: { type: Array, default: () => [] },
  personName: { type: String, required: true },
  idPrefix: { type: String, required: true },
  /** Why these can't be changed, or '' (the switches are then read-only). */
  lockReason: { type: String, default: '' },
  disabled: { type: Boolean, default: false },
})

const emit = defineEmits(['update:modelValue'])

const groups = computed(() =>
  RESTRICTABLE_PERMISSIONS.map((group) => ({
    ...group,
    items: group.items.filter((item) => props.granted.includes(item.key)),
  })).filter((group) => group.items.length > 0),
)

function isAllowed(key) {
  return !props.modelValue.includes(key)
}

function toggle(key, allowed) {
  const others = props.modelValue.filter((restricted) => restricted !== key)
  emit('update:modelValue', allowed ? others : [...others, key].sort())
}
</script>

<template>
  <fieldset class="member-permissions" :aria-describedby="lockReason ? `${idPrefix}-lock` : undefined">
    <legend class="member-permissions__legend">What {{ personName }} can do here</legend>
    <p v-if="groups.length === 0" class="member-permissions__note">
      Their workspace role is read-only, so there’s nothing to turn off.
    </p>
    <template v-else>
      <p class="member-permissions__note">
        From their roles. Turn something off to restrict it in this project only; it never adds anything.
      </p>
      <p v-if="lockReason" :id="`${idPrefix}-lock`" class="member-permissions__lock">{{ lockReason }}</p>
      <div class="member-permissions__groups">
        <div v-for="group in groups" :key="group.group" class="member-permissions__group">
          <span class="member-permissions__group-name" aria-hidden="true">{{ group.group }}</span>
          <label
            v-for="item in group.items"
            :key="item.key"
            class="member-permissions__option"
            :class="{ 'is-off': !isAllowed(item.key) }"
          >
            <input
              type="checkbox"
              :checked="isAllowed(item.key)"
              :disabled="disabled || Boolean(lockReason)"
              :data-permission="item.key"
              @change="toggle(item.key, $event.target.checked)"
            />
            <span>
              <span class="visually-hidden">{{ group.group }}: </span>{{ item.label }}
              <span v-if="!isAllowed(item.key)" class="member-permissions__off">(turned off)</span>
            </span>
          </label>
        </div>
      </div>
    </template>
  </fieldset>
</template>

<style scoped>
.member-permissions {
  display: grid;
  gap: var(--space-2);
  min-width: 0;
  margin: 0;
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle, transparent);
}

.member-permissions__legend {
  padding: 0 var(--space-1);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.member-permissions__note,
.member-permissions__lock {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.member-permissions__lock {
  color: var(--color-text-secondary);
}

.member-permissions__groups {
  display: grid;
  gap: var(--space-3);
}

@media (min-width: 560px) {
  .member-permissions__groups {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.member-permissions__group {
  display: grid;
  gap: var(--space-1);
  align-content: start;
}

.member-permissions__group-name {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.02em;
  text-transform: uppercase;
}

.member-permissions__option {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
  cursor: pointer;
}

.member-permissions__option.is-off {
  color: var(--color-text-muted);
}

.member-permissions__off {
  font-size: var(--text-xs);
}
</style>
