<script setup>
/*
 * Shared empty / error / info message block.
 * Use variant="error" with a retry handler for failed requests.
 */
import AppIcon from './AppIcon.vue'

const props = defineProps({
  /** empty | error | info */
  variant: { type: String, default: 'empty' },
  icon: { type: String, default: '' },
  title: { type: String, required: true },
  description: { type: String, default: '' },
  /** Shows a "Try again" button that emits `retry`. */
  retryable: { type: Boolean, default: false },
  compact: { type: Boolean, default: false },
})

defineEmits(['retry'])

const DEFAULT_ICONS = { empty: 'inbox', error: 'alert', info: 'flag' }
</script>

<template>
  <div
    class="state"
    :class="[`state--${variant}`, { 'state--compact': compact }]"
    :role="variant === 'error' ? 'alert' : undefined"
  >
    <span class="state__icon">
      <AppIcon :name="props.icon || DEFAULT_ICONS[variant]" :size="compact ? 18 : 22" />
    </span>
    <p class="state__title">{{ title }}</p>
    <p v-if="description" class="state__description">{{ description }}</p>
    <div v-if="retryable || $slots.default" class="state__actions">
      <button v-if="retryable" type="button" class="btn btn--secondary btn--sm" @click="$emit('retry')">
        <AppIcon name="refresh" :size="14" />
        Try again
      </button>
      <slot />
    </div>
  </div>
</template>

<style scoped>
.state {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: var(--space-10) var(--space-6);
  text-align: center;
}

.state--compact {
  padding: var(--space-6) var(--space-4);
}

.state__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  margin-bottom: var(--space-3);
  border-radius: 50%;
  background: var(--color-gray-100);
  color: var(--color-gray-500);
}

.state--compact .state__icon {
  width: 36px;
  height: 36px;
}

.state--error .state__icon {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}

.state--info .state__icon {
  background: var(--color-primary-50);
  color: var(--color-primary-600);
}

.state__title {
  font-weight: var(--weight-semibold);
  color: var(--color-text);
}

.state__description {
  max-width: 42ch;
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--color-text-muted);
}

.state__actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: var(--space-2);
  margin-top: var(--space-4);
}
</style>
