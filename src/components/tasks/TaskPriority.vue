<script setup>
/* Priority shown as signal bars + label, so it's readable without relying on color. */
import { computed } from 'vue'
import { getPriorityMeta } from '@/constants/taskMeta.js'

const props = defineProps({
  priority: { type: String, required: true },
  /** Hide the text label (it stays available to screen readers). */
  iconOnly: { type: Boolean, default: false },
})

const meta = computed(() => getPriorityMeta(props.priority))
// critical = 4 bars filled ... low = 1 bar filled
const filledBars = computed(() => 4 - Math.min(meta.value.rank, 3))
</script>

<template>
  <span class="priority" :class="`priority--${meta.tone}`" :title="iconOnly ? `${meta.label} priority` : undefined">
    <svg class="priority__bars" viewBox="0 0 16 16" aria-hidden="true">
      <rect
        v-for="bar in 4"
        :key="bar"
        :x="(bar - 1) * 4 + 0.5"
        :y="13 - bar * 3"
        width="3"
        :height="bar * 3 + 1"
        rx="1"
        :class="{ 'is-filled': bar <= filledBars }"
      />
    </svg>
    <span :class="iconOnly ? 'visually-hidden' : 'priority__label'">
      {{ meta.label }}<span class="visually-hidden"> priority</span>
    </span>
  </span>
</template>

<style scoped>
.priority {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.priority__bars {
  width: 14px;
  height: 14px;
}

.priority__bars rect {
  fill: var(--color-gray-200);
}

.priority__bars rect.is-filled {
  fill: currentColor;
}

.priority--red {
  color: var(--tone-red-fg);
}
.priority--orange {
  color: var(--tone-orange-fg);
}
.priority--blue {
  color: var(--tone-blue-fg);
}
.priority--neutral {
  color: var(--tone-neutral-fg);
}
</style>
