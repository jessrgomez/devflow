<script setup>
/*
 * Whether live updates are coming in. Changes are always saved through the
 * API, so a dropped connection only means others' changes don't appear until
 * it is back (it reconnects by itself and then catches up).
 */
import { computed } from 'vue'
import { useLiveStore } from '@/stores/liveStore.js'

const live = useLiveStore()

const STATES = {
  live: {
    label: 'Live',
    tone: 'live',
    hint: 'Live updates are on: changes from your team appear as they happen.',
  },
  connecting: {
    label: 'Connecting…',
    tone: 'pending',
    hint: 'Connecting to live updates.',
  },
  reconnecting: {
    label: 'Reconnecting…',
    tone: 'pending',
    hint: 'Live updates are paused while the connection comes back. Your own changes still save; your team’s changes appear once it’s back.',
  },
}

const state = computed(() => STATES[live.status] ?? null)
</script>

<template>
  <p v-if="state" class="live-status" :class="`live-status--${state.tone}`" role="status" :title="state.hint">
    <span class="live-status__dot" aria-hidden="true" />
    <span class="live-status__label">{{ state.label }}</span>
    <span class="visually-hidden">. {{ state.hint }}</span>
  </p>
</template>

<style scoped>
.live-status {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 28px;
  padding: 0 var(--space-2);
  border-radius: var(--radius-full);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.live-status__dot {
  width: 8px;
  height: 8px;
  flex-shrink: 0;
  border-radius: 50%;
}

.live-status--live .live-status__dot {
  background: var(--tone-teal-fg);
  box-shadow: 0 0 0 3px var(--tone-teal-bg);
}

.live-status--pending {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.live-status--pending .live-status__dot {
  background: currentColor;
  animation: live-status-blink 1.2s ease-in-out infinite;
}

@keyframes live-status-blink {
  50% {
    opacity: 0.3;
  }
}

/* Phones: just the dot; the label stays for screen readers. */
@media (max-width: 639.98px) {
  .live-status__label {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
  }
}

@media (prefers-reduced-motion: reduce) {
  .live-status--pending .live-status__dot {
    animation: none;
  }
}
</style>
