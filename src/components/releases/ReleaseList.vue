<script setup>
/*
 * The project's releases, upcoming first. Each one links to itself (?release=2.14.0)
 * and shows its status, date and how many of its tasks are done.
 */
import BaseBadge from '@/components/base/BaseBadge.vue'
import ProgressBar from '@/components/base/ProgressBar.vue'
import { getReleaseStatusMeta } from '@/constants/releaseMeta.js'
import { daysUntil, formatShortDate } from '@/utils/dates.js'
import { releaseLabel, releaseProgress } from '@/utils/releaseMetrics.js'

defineProps({
  /** Already in display order (sortReleases). */
  releases: { type: Array, required: true },
  tasks: { type: Array, required: true },
  selectedId: { type: String, default: null },
})

function dateLine(release) {
  if (release.status === 'released') return `Released ${formatShortDate(release.releasedAt.slice(0, 10))}`
  if (!release.targetDate) return 'No target date'
  const days = daysUntil(release.targetDate)
  if (days < 0) return `Was due ${formatShortDate(release.targetDate)}`
  if (days === 0) return 'Due today'
  return `Due ${formatShortDate(release.targetDate)}`
}

const isOverdue = (release) =>
  release.status !== 'released' && Boolean(release.targetDate) && daysUntil(release.targetDate) < 0
</script>

<template>
  <ul role="list" class="release-list">
    <li v-for="release in releases" :key="release.id">
      <RouterLink
        :to="{ query: { release: release.version } }"
        class="release-item"
        :class="{ 'is-selected': release.id === selectedId }"
        :aria-current="release.id === selectedId ? 'true' : undefined"
      >
        <span class="release-item__top">
          <span class="release-item__version">{{ releaseLabel(release) }}</span>
          <BaseBadge :tone="getReleaseStatusMeta(release.status).tone" dot>
            {{ getReleaseStatusMeta(release.status).label }}
          </BaseBadge>
        </span>
        <span v-if="release.name" class="release-item__name">{{ release.name }}</span>
        <span class="release-item__meta" :class="{ 'is-overdue': isOverdue(release) }">
          {{ dateLine(release) }} · {{ releaseProgress(release, tasks).done }} of
          {{ releaseProgress(release, tasks).total }} tasks done
        </span>
        <ProgressBar
          :value="releaseProgress(release, tasks).percent"
          :label="`${releaseLabel(release)} tasks done`"
          size="sm"
        />
      </RouterLink>
    </li>
  </ul>
</template>

<style scoped>
.release-list {
  display: grid;
  gap: var(--space-2);
}

.release-item {
  display: grid;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  color: inherit;
  text-decoration: none;
}

.release-item:hover {
  border-color: var(--color-border-strong);
  background: var(--color-bg-hover);
}

.release-item:focus-visible {
  outline: 2px solid var(--color-focus-ring);
  outline-offset: 2px;
}

.release-item.is-selected {
  border-color: var(--color-primary-600);
  box-shadow: inset 3px 0 0 var(--color-primary-600);
}

.release-item__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.release-item__version {
  font-family: var(--font-mono);
  font-weight: var(--weight-semibold);
}

.release-item__name {
  color: var(--color-text);
  font-size: var(--text-sm);
}

.release-item__meta {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.release-item__meta.is-overdue {
  color: var(--color-danger);
}
</style>
