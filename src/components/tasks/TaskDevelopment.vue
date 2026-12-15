<script setup>
/*
 * In the task details panel: where the task is on its way to production (TaskTimeline), the
 * release it ships in, and the pull requests and commits that mention its key (linked by the
 * GitHub webhook). Loads with the panel and stays current through live updates.
 */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import TaskTimeline from './TaskTimeline.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { getPullRequestStateMeta, getReleaseStatusMeta } from '@/constants/releaseMeta.js'
import { fetchDeployments, fetchReleases, fetchTaskGitLinks } from '@/services/releaseService.js'
import { formatRelativeTime } from '@/utils/dates.js'
import { taskTimeline } from '@/utils/deliveryTimeline.js'
import { isSafeEvidenceUrl } from '@/utils/evidence.js'
import { releaseLabel } from '@/utils/releaseMetrics.js'

const props = defineProps({
  task: { type: Object, required: true },
  projectKey: { type: String, required: true },
})

const { data, status, reload, refreshSoon } = useAsyncData(
  () => props.task.id,
  async () => {
    const [links, releases, deployments] = await Promise.all([
      fetchTaskGitLinks(props.task.id),
      fetchReleases(props.task.projectId),
      fetchDeployments(props.task.projectId),
    ])
    return { links, releases, deployments }
  },
)

useLiveEvents((event) => {
  const aboutThisTask = event.type === 'git.linked' && event.data.taskId === props.task.id
  const aboutItsRelease =
    ['release.saved', 'deployment.created'].includes(event.type) && event.projectId === props.task.projectId
  if (aboutThisTask || aboutItsRelease || event.type === 'resync') refreshSoon()
})

const release = computed(() => data.value?.releases.find((item) => item.id === props.task.releaseId) ?? null)
// Recomputed from the task prop too, so a status change shows at once.
const timeline = computed(() =>
  data.value
    ? taskTimeline(props.task, { links: data.value.links, release: release.value, deployments: data.value.deployments })
    : null,
)
const pullRequests = computed(() => (data.value?.links ?? []).filter((link) => link.kind === 'pull_request'))
const commits = computed(() => (data.value?.links ?? []).filter((link) => link.kind === 'commit'))
const isSafeLink = (url) => isSafeEvidenceUrl({ type: 'link', url })
</script>

<template>
  <section class="details-dev" aria-labelledby="task-details-development">
    <h3 id="task-details-development" class="details-dev__title">Release &amp; development</h3>

    <p v-if="status === 'loading' || status === 'idle'" class="details-dev__muted">Loading…</p>
    <p v-else-if="status === 'error'" class="details-dev__muted">
      Couldn’t load the release and Git links.
      <button type="button" class="btn btn--ghost btn--sm" @click="reload">Try again</button>
    </p>

    <template v-else>
      <TaskTimeline v-if="timeline" :timeline="timeline" />

      <p class="details-dev__release">
        <AppIcon name="tag" :size="16" />
        <template v-if="release">
          <RouterLink
            :to="{ name: 'releases', params: { projectKey }, query: { release: release.version } }"
            class="task-link"
          >
            {{ releaseLabel(release) }}<template v-if="release.name"> · {{ release.name }}</template>
          </RouterLink>
          <BaseBadge :tone="getReleaseStatusMeta(release.status).tone">
            {{ getReleaseStatusMeta(release.status).label }}
          </BaseBadge>
        </template>
        <span v-else class="details-dev__muted">Not planned into a release.</span>
      </p>

      <ul v-if="pullRequests.length || commits.length" role="list" class="details-dev__links">
        <li v-for="link in pullRequests" :key="link.id" class="details-dev__link">
          <AppIcon :name="getPullRequestStateMeta(link.state).icon" :size="16" :class="`is-${link.state}`" />
          <span>
            <a v-if="isSafeLink(link.url)" :href="link.url" target="_blank" rel="noopener noreferrer">
              #{{ link.externalId }} {{ link.title }}<span class="visually-hidden"> (opens in a new tab)</span>
            </a>
            <span class="details-dev__meta">
              {{ getPullRequestStateMeta(link.state).label }} · {{ link.repository }}
              <template v-if="link.author"> · {{ link.author }}</template>
              · {{ formatRelativeTime(link.updatedAt) }}
            </span>
          </span>
        </li>
        <li v-for="link in commits" :key="link.id" class="details-dev__link">
          <AppIcon name="git-commit" :size="16" />
          <span>
            <a v-if="isSafeLink(link.url)" :href="link.url" target="_blank" rel="noopener noreferrer">
              <code class="details-dev__sha">{{ link.externalId.slice(0, 7) }}</code> {{ link.title }}<span class="visually-hidden"> (opens in a new tab)</span>
            </a>
            <span class="details-dev__meta">
              {{ link.repository }}<template v-if="link.author"> · {{ link.author }}</template>
              · {{ formatRelativeTime(link.createdAt) }}
            </span>
          </span>
        </li>
      </ul>
      <p v-else class="details-dev__muted">
        No commits or pull requests mention {{ task.key }} yet. Put the key in a commit message, pull request title
        or branch name.
      </p>
    </template>
  </section>
</template>

<style scoped>
/* Same look as the panel's other sections (TaskDetailsDrawer). */
.details-dev__title {
  margin-bottom: var(--space-2);
  font-size: var(--text-md);
}

.details-dev__release {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
}

.details-dev__links {
  display: grid;
  gap: var(--space-3);
}

.details-dev__link {
  display: grid;
  grid-template-columns: 16px 1fr;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.details-dev__link a {
  color: var(--color-link);
}

.details-dev__meta {
  display: block;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.details-dev__muted {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.details-dev__sha {
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.is-open {
  color: var(--tone-teal-fg);
}

.is-merged {
  color: var(--tone-violet-fg);
}

.is-closed {
  color: var(--color-text-muted);
}
</style>
