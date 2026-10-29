<script setup>
/*
 * A release's deployments, newest first: where, whether it worked, who (or CI)
 * deployed it, which commit, and a link to the deployed site.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { getDeploymentStatusMeta, getEnvironmentMeta } from '@/constants/releaseMeta.js'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'
import { isSafeEvidenceUrl } from '@/utils/evidence.js'

defineProps({
  /** Newest first. */
  deployments: { type: Array, required: true },
  usersById: { type: Object, default: () => ({}) },
})

const deployedBy = (deployment, usersById) =>
  deployment.deployedById ? (usersById[deployment.deployedById]?.name ?? 'Someone') : 'CI'

// Same rule as evidence links: only http(s) URLs become links.
const isSafeLink = (url) => isSafeEvidenceUrl({ type: 'link', url })
</script>

<template>
  <BasePanel title="Deployments" subtitle="Staging and production, newest first">
    <StateMessage
      v-if="deployments.length === 0"
      compact
      icon="rocket"
      title="Not deployed yet"
      description="Deployments appear here when CI reports them or someone records one."
    />
    <ol v-else role="list" class="deploys">
      <li v-for="deployment in deployments" :key="deployment.id" class="deploy">
        <span class="deploy__status" :class="`is-${deployment.status}`">
          <AppIcon :name="getDeploymentStatusMeta(deployment.status).icon" :size="16" />
        </span>
        <div class="deploy__body">
          <p class="deploy__title">
            <BaseBadge :tone="deployment.environment === 'production' ? 'violet' : 'blue'">
              {{ getEnvironmentMeta(deployment.environment).label }}
            </BaseBadge>
            <span>{{ getDeploymentStatusMeta(deployment.status).label }}</span>
            <code v-if="deployment.commitSha" class="deploy__sha" :title="deployment.commitSha">
              {{ deployment.commitSha.slice(0, 7) }}
            </code>
          </p>
          <p class="deploy__meta">
            {{ deployedBy(deployment, usersById) }} ·
            <time :datetime="deployment.deployedAt" :title="formatDateTime(deployment.deployedAt)">
              {{ formatRelativeTime(deployment.deployedAt) }}
            </time>
            <template v-if="deployment.url && isSafeLink(deployment.url)">
              ·
              <a :href="deployment.url" target="_blank" rel="noopener noreferrer" class="deploy__link">
                Open site <AppIcon name="external-link" :size="12" />
                <span class="visually-hidden">(opens in a new tab)</span>
              </a>
            </template>
          </p>
          <p v-if="deployment.notes" class="deploy__notes">{{ deployment.notes }}</p>
        </div>
      </li>
    </ol>
  </BasePanel>
</template>

<style scoped>
.deploys {
  display: grid;
  gap: var(--space-4);
}

.deploy {
  display: grid;
  grid-template-columns: 20px 1fr;
  gap: var(--space-2);
}

.deploy__status {
  padding-top: 3px;
}

.deploy__status.is-succeeded {
  color: var(--tone-teal-fg);
}

.deploy__status.is-failed {
  color: var(--tone-red-fg);
}

.deploy__title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  font-weight: var(--weight-medium);
}

.deploy__sha {
  padding: 0 var(--space-1);
  border-radius: var(--radius-sm);
  background: var(--color-bg-subtle);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.deploy__meta,
.deploy__notes {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.deploy__link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  color: var(--color-link);
}
</style>
