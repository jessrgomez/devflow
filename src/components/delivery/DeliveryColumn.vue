<script setup>
/*
 * One column of the Delivery board: an environment (with the release on it now and a failed
 * newest deployment, if any) or "Waiting for a deployment", and its task cards.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'
import { releaseLabel } from '@/utils/releaseMetrics.js'

defineProps({
  /** A deliveryBoard() column: { key, label, tone, environment, current, failed, cards } */
  column: { type: Object, required: true },
  projectKey: { type: String, required: true },
  usersById: { type: Object, default: () => ({}) },
})

function deployedBy(deployment, usersById) {
  if (!deployment.deployedById) return 'CI'
  return usersById[deployment.deployedById]?.name ?? 'someone'
}
</script>

<template>
  <section class="column" :class="`column--${column.tone}`" :aria-labelledby="`delivery-${column.key}`">
    <header class="column__head">
      <h2 :id="`delivery-${column.key}`" class="column__title">
        <AppIcon :name="column.environment ? 'rocket' : 'clock'" :size="16" />
        {{ column.label }}
        <span class="column__count">{{ column.cards.length }}</span>
      </h2>

      <p v-if="column.current" class="column__release">
        <RouterLink
          :to="{ name: 'releases', params: { projectKey }, query: { release: column.current.release.version } }"
          class="column__version"
        >
          {{ releaseLabel(column.current.release) }}
        </RouterLink>
        <span class="column__meta">
          <time :datetime="column.current.deployment.deployedAt" :title="formatDateTime(column.current.deployment.deployedAt)">
            {{ formatRelativeTime(column.current.deployment.deployedAt) }}
          </time>
          · {{ deployedBy(column.current.deployment, usersById) }}
          <code v-if="column.current.deployment.commitSha" :title="column.current.deployment.commitSha">
            {{ column.current.deployment.commitSha.slice(0, 7) }}
          </code>
        </span>
      </p>
      <p v-else-if="column.environment" class="column__meta">Nothing deployed here yet.</p>
      <p v-else class="column__meta">Code that is ready but not on any environment.</p>

      <p v-if="column.failed" class="column__failed" role="status">
        <AppIcon name="x-circle" :size="14" />
        <span>
          The newest deployment ({{ releaseLabel(column.failed.release) }})
          failed {{ formatRelativeTime(column.failed.deployment.deployedAt) }}.
        </span>
      </p>
    </header>

    <ul v-if="column.cards.length" role="list" class="column__cards">
      <li v-for="card in column.cards" :key="card.task.id" class="card" :class="{ 'is-ready': card.readyToTest }">
        <p class="card__top">
          <TaskTypeIcon :type="card.task.type" :size="14" />
          <TaskKeyLink :task="card.task" :project-key="projectKey" />
          <TaskStatusBadge :status="card.task.status" />
        </p>
        <p class="card__title">{{ card.task.title }}</p>
        <p class="card__bottom">
          <BaseBadge v-if="card.readyToTest" tone="teal">
            <AppIcon name="qa" :size="12" />
            Ready to test
          </BaseBadge>
          <BaseBadge v-if="card.needsDeployment" tone="amber">
            <AppIcon name="alert" :size="12" />
            Newer code not deployed
          </BaseBadge>
          <BaseBadge v-if="card.handoff === 'missing'" tone="amber">
            <AppIcon name="clipboard-check" :size="12" />
            No QA handoff
          </BaseBadge>
          <span v-else-if="card.handoff === 'written'" class="card__release" title="The developer wrote a QA handoff">
            <AppIcon name="clipboard-check" :size="12" /> Handoff
          </span>
          <span v-if="card.release && !column.environment" class="card__release">
            <AppIcon name="tag" :size="12" /> {{ releaseLabel(card.release) }}
          </span>
          <span v-else-if="!card.release" class="card__release">No release</span>
          <BaseAvatar
            v-if="card.task.assigneeId"
            :user="usersById[card.task.assigneeId] ?? null"
            :size="22"
            show-tooltip
            class="card__avatar"
          />
        </p>
      </li>
    </ul>
    <p v-else class="column__empty">Nothing here.</p>
  </section>
</template>

<style scoped>
.column {
  display: grid;
  align-content: start;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-top: 3px solid var(--tone-neutral-fg);
  border-radius: var(--radius-lg);
  background: var(--color-bg-subtle);
}

.column--blue {
  border-top-color: var(--tone-blue-fg);
}

.column--amber {
  border-top-color: var(--tone-amber-fg);
}

.column--violet {
  border-top-color: var(--tone-violet-fg);
}

.column__head {
  display: grid;
  gap: var(--space-1);
}

.column__title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-md);
}

.column__count {
  margin-left: auto;
  padding: 0 var(--space-2);
  border-radius: 999px;
  background: var(--color-bg-surface);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
}

.column__release {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
}

.column__version {
  font-weight: var(--weight-semibold);
}

.column__meta {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.column__meta code {
  font-family: var(--font-mono);
}

.column__failed {
  display: flex;
  align-items: flex-start;
  gap: var(--space-1);
  color: var(--tone-red-fg);
  font-size: var(--text-xs);
}

.column__failed .app-icon {
  flex-shrink: 0;
  margin-top: 2px;
}

.column__cards {
  display: grid;
  gap: var(--space-2);
}

.card {
  display: grid;
  gap: var(--space-1);
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
}

.card.is-ready {
  border-color: var(--tone-teal-fg);
  box-shadow: inset 3px 0 0 var(--tone-teal-fg);
}

.card__top,
.card__bottom {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.card__title {
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.card__release {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.card__avatar {
  margin-left: auto;
}

.column__empty {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}
</style>
