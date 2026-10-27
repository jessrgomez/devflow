<script setup>
import AppIcon from './AppIcon.vue'

defineProps({
  /** One of: neutral, blue, violet, amber, teal, red, orange */
  tone: { type: String, default: 'neutral' },
  icon: { type: String, default: '' },
  /** Shows a small colored dot before the label. */
  dot: { type: Boolean, default: false },
})
</script>

<template>
  <span class="badge" :class="`badge--${tone}`">
    <span v-if="dot" class="badge__dot" aria-hidden="true" />
    <AppIcon v-else-if="icon" :name="icon" :size="12" :stroke-width="2.5" />
    <slot />
  </span>
</template>

<style scoped>
.badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 22px;
  padding: 0 8px;
  border-radius: var(--radius-full);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  line-height: 1;
  white-space: nowrap;
}

.badge__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.badge--neutral {
  background: var(--tone-neutral-bg);
  color: var(--tone-neutral-fg);
}
.badge--blue {
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
}
.badge--violet {
  background: var(--tone-violet-bg);
  color: var(--tone-violet-fg);
}
.badge--amber {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}
.badge--teal {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}
.badge--red {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}
.badge--orange {
  background: var(--tone-orange-bg);
  color: var(--tone-orange-fg);
}
</style>
