<script setup>
/*
 * "Where is it now?": one task's way to production as a short vertical stepper
 * (utils/deliveryTimeline.js). Presentational: TaskDevelopment loads the data.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'
import { timelineProblems, whereNow } from '@/utils/deliveryTimeline.js'

const props = defineProps({
  /** taskTimeline(): { steps, now, inProduction } */
  timeline: { type: Object, required: true },
})

const STATE_ICONS = {
  done: 'check',
  current: 'arrow-right',
  problem: 'alert',
  skipped: 'circle-dashed',
  upcoming: null,
}
const STATE_LABELS = {
  done: 'done',
  current: 'now',
  problem: 'needs attention',
  skipped: 'skipped',
  upcoming: 'not yet',
}

const headline = computed(() => whereNow(props.timeline))
const hasProblem = computed(() => timelineProblems(props.timeline).length > 0)
</script>

<template>
  <div class="timeline">
    <p class="timeline__now" :class="{ 'has-problem': hasProblem }" role="status">
      <AppIcon :name="hasProblem ? 'alert' : timeline.now ? 'map-pin' : 'check-circle'" :size="16" />
      <span>
        <span class="timeline__now-label">Where it is now</span>
        <strong>{{ headline }}</strong>
      </span>
    </p>

    <ol role="list" class="timeline__steps">
      <li v-for="step in timeline.steps" :key="step.key" class="timeline__step" :class="`is-${step.state}`">
        <span class="timeline__dot" aria-hidden="true">
          <AppIcon v-if="STATE_ICONS[step.state]" :name="STATE_ICONS[step.state]" :size="12" :stroke-width="2.5" />
        </span>
        <span class="timeline__body">
          <span class="timeline__label">
            {{ step.label }}<span class="visually-hidden">: {{ STATE_LABELS[step.state] }}</span>
          </span>
          <span v-if="step.detail || step.at" class="timeline__detail">
            {{ step.detail }}
            <template v-if="step.detail && step.at"> · </template>
            <time v-if="step.at" :datetime="step.at" :title="formatDateTime(step.at)">{{ formatRelativeTime(step.at) }}</time>
          </span>
        </span>
      </li>
    </ol>
  </div>
</template>

<style scoped>
.timeline {
  display: grid;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.timeline__now {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
  font-size: var(--text-sm);
}

.timeline__now.has-problem {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.timeline__now > .app-icon {
  flex-shrink: 0;
  margin-top: 2px;
}

.timeline__now-label {
  display: block;
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
  opacity: 0.85;
}

.timeline__steps {
  display: grid;
  margin: 0;
  padding: 0;
}

.timeline__step {
  position: relative;
  display: grid;
  grid-template-columns: 20px 1fr;
  gap: var(--space-2);
  padding-bottom: var(--space-3);
  font-size: var(--text-sm);
}

.timeline__step:last-child {
  padding-bottom: 0;
}

/* The line between dots */
.timeline__step:not(:last-child)::before {
  position: absolute;
  top: 20px;
  bottom: 0;
  left: 9px;
  width: 2px;
  background: var(--color-border);
  content: '';
}

.timeline__step.is-done:not(:last-child)::before {
  background: var(--tone-teal-fg);
  opacity: 0.45;
}

.timeline__dot {
  position: relative;
  display: grid;
  width: 20px;
  height: 20px;
  border: 2px solid var(--color-border);
  border-radius: 50%;
  background: var(--color-bg-surface);
  color: var(--color-text-muted);
  place-items: center;
}

.is-done .timeline__dot {
  border-color: var(--tone-teal-fg);
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}

.is-current .timeline__dot {
  border-color: var(--tone-blue-fg);
  background: var(--tone-blue-fg);
  color: var(--color-bg-surface);
}

.is-problem .timeline__dot {
  border-color: var(--tone-amber-fg);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.is-skipped .timeline__dot {
  border-style: dashed;
}

.timeline__body {
  display: grid;
  min-width: 0;
  padding-top: 1px;
}

.timeline__label {
  font-weight: var(--weight-medium);
}

.is-upcoming .timeline__label,
.is-skipped .timeline__label {
  color: var(--color-text-muted);
  font-weight: var(--weight-regular);
}

.is-current .timeline__label {
  color: var(--tone-blue-fg);
  font-weight: var(--weight-semibold);
}

.timeline__detail {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.is-problem .timeline__detail {
  color: var(--tone-amber-fg);
}
</style>
