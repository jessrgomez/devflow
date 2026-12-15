<script setup>
import AppIcon from '@/components/base/AppIcon.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { formatRelativeTime } from '@/utils/dates.js'

defineProps({
  items: { type: Array, default: () => [] },
  /** Map of userId -> user, used to show who did what. */
  usersById: { type: Object, default: () => ({}) },
  loading: { type: Boolean, default: false },
})

const TYPE_STYLES = {
  status_change: { icon: 'arrow-right', tone: 'blue' },
  comment: { icon: 'message', tone: 'violet' },
  test_failed: { icon: 'x-circle', tone: 'red' },
  test_passed: { icon: 'check-circle', tone: 'teal' },
  test_blocked: { icon: 'ban', tone: 'amber' },
  deploy: { icon: 'rocket', tone: 'navy' },
  handoff: { icon: 'clipboard-check', tone: 'teal' },
  created: { icon: 'plus', tone: 'neutral' },
  assigned: { icon: 'user', tone: 'amber' },
  completed: { icon: 'check', tone: 'teal' },
  updated: { icon: 'pencil', tone: 'neutral' },
}

const styleFor = (type) => TYPE_STYLES[type] ?? { icon: 'activity', tone: 'neutral' }
</script>

<template>
  <BasePanel title="Project activity" subtitle="What the team has been doing">
    <ul v-if="loading" role="list" class="feed" aria-label="Loading activity">
      <li v-for="n in 5" :key="n" class="feed__item">
        <span class="skeleton" style="width: 30px; height: 30px; border-radius: 50%" />
        <span class="feed__body">
          <span class="skeleton" style="width: 90%; height: 14px" />
          <span class="skeleton" style="width: 30%; height: 12px; margin-top: 8px" />
        </span>
      </li>
    </ul>

    <StateMessage
      v-else-if="items.length === 0"
      compact
      icon="activity"
      title="No activity yet"
      description="Status changes, comments, test results and deployments will be listed here."
    />

    <ol v-else role="list" class="feed">
      <li v-for="item in items" :key="item.id" class="feed__item">
        <span class="feed__icon" :class="`feed__icon--${styleFor(item.type).tone}`">
          <AppIcon :name="styleFor(item.type).icon" :size="14" :stroke-width="2.25" />
        </span>
        <div class="feed__body">
          <p class="feed__text">
            <strong>{{ item.actorId ? (usersById[item.actorId]?.name ?? 'Someone') : 'CI' }}</strong>
            {{ item.action }}
            <span class="feed__target">{{ item.target }}</span>
            {{ item.detail }}
          </p>
          <blockquote v-if="item.excerpt" class="feed__excerpt">{{ item.excerpt }}</blockquote>
          <time class="feed__time" :datetime="item.createdAt">
            {{ formatRelativeTime(item.createdAt) }}
          </time>
        </div>
      </li>
    </ol>
  </BasePanel>
</template>

<style scoped>
.feed {
  margin: 0;
  padding: 0;
  list-style: none;
}

.feed__item {
  position: relative;
  display: flex;
  gap: var(--space-3);
  padding-bottom: var(--space-4);
}

.feed__item:last-child {
  padding-bottom: 0;
}

/* Timeline connector between icons */
.feed__item:not(:last-child)::before {
  content: '';
  position: absolute;
  top: 34px;
  bottom: 4px;
  left: 14.5px;
  width: 1px;
  background: var(--color-border);
}

.feed__icon {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
}

.feed__icon--blue {
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
}
.feed__icon--violet {
  background: var(--tone-violet-bg);
  color: var(--tone-violet-fg);
}
.feed__icon--red {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}
.feed__icon--teal {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}
.feed__icon--amber {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}
.feed__icon--navy {
  background: var(--color-brand-navy);
  color: #fff;
}
.feed__icon--neutral {
  background: var(--tone-neutral-bg);
  color: var(--tone-neutral-fg);
}

.feed__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  padding-top: 5px;
}

.feed__text {
  color: var(--color-gray-700);
  font-size: var(--text-sm);
  line-height: 1.45;
  overflow-wrap: anywhere;
}

.feed__text strong {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.feed__target {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.feed__excerpt {
  margin: var(--space-2) 0 0;
  padding: var(--space-2) var(--space-3);
  border-left: 3px solid var(--color-border-strong);
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
  background: var(--color-bg-subtle);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.feed__time {
  margin-top: 2px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

</style>
