<script setup>
/*
 * Delivery ("Saan na?") for one project: /delivery/:projectKey (/delivery opens the project
 * selected in the top bar). A board by environment: what is on development, staging, UAT and
 * production now, what QA can test, and what is ready but waiting for a deployment
 * (utils/deliveryBoard.js). Read-only: releases and deployments are recorded on Releases or by CI.
 * Filters are in the URL (?show=ready|mine) so a link can be shared. Everything updates live.
 */
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import DeliveryColumn from '@/components/delivery/DeliveryColumn.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { fetchProjectDelivery } from '@/services/releaseService.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { deliveryBoard, filterBoard } from '@/utils/deliveryBoard.js'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()

// ---------- Project (from the URL) ----------
const project = computed(() => workspace.findProjectByKey(route.params.projectKey))
const isWorkspaceLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const hasNoProjects = computed(() => workspace.status === 'ready' && workspace.projects.length === 0)
const projectNotFound = computed(
  () => workspace.status === 'ready' && Boolean(route.params.projectKey) && !project.value,
)

// /delivery has no project in the URL yet: open the selected project's board.
watch(
  () => [workspace.status, route.params.projectKey],
  () => {
    if (workspace.status !== 'ready' || route.params.projectKey || !workspace.currentProject) return
    router.replace({ name: 'delivery', params: { projectKey: workspace.currentProject.key }, query: route.query })
  },
  { immediate: true },
)

watch(
  project,
  (current) => {
    if (!current) return
    workspace.selectProject(current.id)
    document.title = `Delivery · ${current.name} · DevFlow`
  },
  { immediate: true },
)

// ---------- Data ----------
const { data, status, error, reload, refresh, refreshSoon } = useAsyncData(
  () => project.value?.id ?? null,
  (projectId) => fetchProjectDelivery(projectId),
)

const DELIVERY_EVENTS = new Set(['task.saved', 'release.saved', 'deployment.created', 'git.linked', 'handoff.saved'])
useLiveEvents((event) => {
  if (event.type === 'resync') refresh()
  else if (DELIVERY_EVENTS.has(event.type) && event.projectId === project.value?.id) refreshSoon()
})

const isLoading = computed(() => isWorkspaceLoading.value || status.value === 'idle' || status.value === 'loading')

const board = computed(() =>
  data.value
    ? deliveryBoard({
        releases: data.value.releases,
        deployments: data.value.deployments,
        tasks: data.value.tasks,
        gitLinks: data.value.gitLinks,
        handoffs: data.value.handoffs,
      })
    : null,
)

// ---------- Filter (?show=ready|mine) ----------
const userId = computed(() => workspace.currentUser?.id ?? null)
const show = computed(() => (['ready', 'mine'].includes(route.query.show) ? route.query.show : 'all'))
const filters = computed(() => {
  const all = board.value ? board.value.columns.flatMap((column) => column.cards) : []
  return [
    { key: 'all', label: 'Everything', count: all.length },
    { key: 'ready', label: 'Ready to test', count: all.filter((card) => card.readyToTest).length },
    { key: 'mine', label: 'Mine', count: all.filter((card) => card.task.assigneeId === userId.value).length },
  ]
})
const shown = computed(() => (board.value ? filterBoard(board.value, show.value, userId.value) : null))

function setShow(key) {
  router.replace({ query: { ...route.query, show: key === 'all' ? undefined : key } })
}

const summary = computed(() => {
  if (!board.value) return []
  const { readyToTest, waiting, needsDeployment } = board.value.counts
  const plural = (count, one, many) => `${count} ${count === 1 ? one : many}`
  return [
    { key: 'ready', icon: 'qa', tone: 'teal', text: `${plural(readyToTest, 'task', 'tasks')} ready to test` },
    { key: 'waiting', icon: 'clock', tone: 'neutral', text: `${waiting} waiting for a deployment` },
    needsDeployment
      ? { key: 'stale', icon: 'alert', tone: 'amber', text: `${needsDeployment} with newer code than what's deployed` }
      : null,
  ].filter(Boolean)
})
</script>

<template>
  <div class="delivery-page">
    <div
      v-if="isWorkspaceLoading || (!route.params.projectKey && !hasNoProjects)"
      class="delivery-page__header-skeleton"
      aria-label="Loading delivery"
    >
      <span class="skeleton" style="width: 200px; height: 30px" />
      <span class="skeleton" style="width: 320px; height: 14px" />
    </div>

    <StateMessage
      v-else-if="hasNoProjects"
      icon="folder"
      title="No projects yet"
      description="Delivery shows where a project’s work is. Create a project to get started."
      class="delivery-page__state"
    >
      <RouterLink to="/projects" class="btn btn--secondary btn--sm">Go to Projects</RouterLink>
    </StateMessage>

    <StateMessage
      v-else-if="projectNotFound"
      icon="folder"
      title="Project not found"
      :description="`There's no project with the key “${route.params.projectKey}”.`"
      class="delivery-page__state"
    >
      <RouterLink to="/delivery" class="btn btn--secondary btn--sm">Open Delivery</RouterLink>
    </StateMessage>

    <template v-else-if="project">
      <PageHeader title="Delivery">
        <template #subtitle>
          <span>Where <strong>{{ project.name }}</strong>’s work is: on each environment, and waiting to get there.</span>
        </template>
        <template #actions>
          <RouterLink :to="{ name: 'releases', params: { projectKey: project.key } }" class="btn btn--secondary">
            <AppIcon name="rocket" :size="18" />
            Releases
          </RouterLink>
        </template>
      </PageHeader>

      <StateMessage
        v-if="status === 'error'"
        variant="error"
        title="Couldn't load delivery"
        :description="error?.message"
        retryable
        @retry="reload"
      />

      <div v-else-if="isLoading" class="delivery-board" aria-busy="true" aria-label="Loading delivery">
        <span v-for="n in 3" :key="n" class="skeleton" style="height: 240px; border-radius: 12px" />
      </div>

      <template v-else-if="shown">
        <div class="delivery-toolbar">
          <ul role="list" class="delivery-summary" aria-label="Summary">
            <li v-for="item in summary" :key="item.key" class="delivery-summary__item" :class="`is-${item.tone}`">
              <AppIcon :name="item.icon" :size="14" />
              {{ item.text }}
            </li>
          </ul>
          <div class="segmented" role="group" aria-label="Show">
            <button
              v-for="filter in filters"
              :key="filter.key"
              type="button"
              class="segmented__option"
              :aria-pressed="show === filter.key"
              @click="setShow(filter.key)"
            >
              {{ filter.label }}
              <span class="segmented__count">{{ filter.count }}</span>
            </button>
          </div>
        </div>

        <StateMessage
          v-if="!data.deployments.length"
          variant="info"
          icon="rocket"
          title="No deployments recorded yet"
          description="Record deployments on the Releases page, or let CI report them (POST /api/integrations/deployments). Tasks move across this board as their release is deployed."
          class="delivery-page__hint"
        />

        <div class="delivery-board">
          <DeliveryColumn
            v-for="column in shown.columns"
            :key="column.key"
            :column="column"
            :project-key="project.key"
            :users-by-id="workspace.usersById"
          />
        </div>
      </template>
    </template>
  </div>
</template>

<style scoped>
.delivery-page {
  container-type: inline-size;
}

.delivery-page__header-skeleton {
  display: grid;
  gap: var(--space-2);
  margin-bottom: var(--space-6);
}

.delivery-page__state {
  margin-top: var(--space-8);
}

.delivery-page__hint {
  margin-bottom: var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.delivery-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-bottom: var(--space-4);
}

.delivery-summary {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-4);
}

.delivery-summary__item {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.delivery-summary__item.is-teal {
  color: var(--tone-teal-fg);
}

.delivery-summary__item.is-amber {
  color: var(--tone-amber-fg);
}

/* One column per environment (3 to 5 of them): stacked on phones, side by side when there's room. */
.delivery-board {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr));
  gap: var(--space-3);
  align-items: start;
}

/* Same look as the dashboard's My tasks filter. */
.segmented {
  display: inline-flex;
  max-width: 100%;
  overflow-x: auto;
  padding: 3px;
  border-radius: var(--radius-md);
  background: var(--color-gray-100);
}

.segmented__option {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 10px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.segmented__option:hover {
  background: rgba(255, 255, 255, 0.6);
  color: var(--color-text);
}

.segmented__option[aria-pressed='true'] {
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-sm);
  color: var(--color-text);
}

.segmented__count {
  min-width: 18px;
  padding: 0 5px;
  border-radius: var(--radius-full);
  background: var(--color-gray-200);
  color: var(--color-gray-700);
  font-size: 11px;
  font-weight: var(--weight-semibold);
  text-align: center;
}
</style>
