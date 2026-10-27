<script setup>
import { computed } from 'vue'

const props = defineProps({
  /** 0–100 */
  value: { type: Number, required: true },
  /** Accessible name, e.g. "Sprint story points completed". */
  label: { type: String, required: true },
  size: { type: String, default: 'md' },
})

const clampedValue = computed(() => Math.min(100, Math.max(0, Math.round(props.value))))
</script>

<template>
  <div
    class="progress"
    :class="`progress--${size}`"
    role="progressbar"
    :aria-label="label"
    aria-valuemin="0"
    aria-valuemax="100"
    :aria-valuenow="clampedValue"
  >
    <span class="progress__fill" :style="{ width: `${clampedValue}%` }" />
  </div>
</template>

<style scoped>
.progress {
  height: 8px;
  overflow: hidden;
  border-radius: var(--radius-full);
  background: var(--color-gray-100);
}

.progress--sm {
  height: 6px;
}

.progress__fill {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--color-brand-teal);
  transition: width var(--duration-base) var(--ease-out);
}
</style>
