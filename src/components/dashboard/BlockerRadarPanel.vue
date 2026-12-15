<script setup>
/*
 * Blocker radar: the project's work that has stopped moving (utils/blockers.js), most serious
 * first. Shows a few, with a link to Delivery for the rest when it's yours to open.
 */
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import TaskKeyLink from '@/components/tasks/TaskKeyLink.vue'
import { PULL_REQUEST_DAYS, QA_DAYS, REVIEW_DAYS } from '@/utils/blockers.js'

const props = defineProps({
  /** findBlockers() */
  items: { type: Array, default: () => [] },
  projectKey: { type: String, default: '' },
  /** Shows the "Open Delivery" link (Releases is theirs in this project). */
  showDeliveryLink: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  /** Releases, deployments and Git links couldn't be loaded: the items come from the tasks alone. */
  tasksOnly: { type: Boolean, default: false },
})

defineEmits(['retry'])

const LIMIT = 5
const expanded = ref(false)
const visible = computed(() => (expanded.value ? props.items : props.items.slice(0, LIMIT)))
const hidden = computed(() => props.items.length - visible.value.length)
const rules = `In review ${REVIEW_DAYS}+ days, in QA ${QA_DAYS}+ days, pull requests open ${PULL_REQUEST_DAYS}+ days, failed deployments.`
</script>

<template>
  <BasePanel title="Blocker radar" subtitle="Work that has stopped moving" flush>
    <template v-if="showDeliveryLink && projectKey" #actions>
      <RouterLink :to="{ name: 'delivery', params: { projectKey } }" class="btn btn--ghost btn--sm">
        Delivery
        <AppIcon name="arrow-right" :size="14" />
      </RouterLink>
    </template>

    <ul v-if="loading" role="list" class="radar" aria-label="Loading blockers">
      <li v-for="n in 2" :key="n" class="radar__item">
        <span class="skeleton" style="width: 24px; height: 24px; border-radius: 50%" />
        <span class="skeleton" style="width: 70%; height: 14px" />
      </li>
    </ul>

    <StateMessage
      v-else-if="items.length === 0"
      compact
      icon="check-circle"
      title="Nothing stuck"
      :description="`Checked: ${rules}`"
    />

    <template v-else>
      <ul role="list" class="radar">
        <li v-for="item in visible" :key="item.id" class="radar__item">
          <span class="radar__icon" :class="`is-${item.tone}`">
            <AppIcon :name="item.icon" :size="14" :stroke-width="2.25" />
          </span>
          <span class="radar__body">
            <span class="radar__title">
              <TaskKeyLink v-if="item.task && projectKey" :task="item.task" :project-key="projectKey" />
              {{ item.title }}
            </span>
            <span v-if="item.task" class="radar__task">{{ item.task.title }}</span>
            <span v-if="item.detail" class="radar__detail">{{ item.detail }}</span>
          </span>
        </li>
      </ul>
      <button v-if="hidden > 0" type="button" class="btn btn--ghost btn--sm radar__more" @click="expanded = true">
        Show {{ hidden }} more
      </button>
    </template>

    <p v-if="tasksOnly && !loading" class="radar__partial" role="status">
      <AppIcon name="alert" :size="14" />
      <span>Deployments and pull requests couldn't be loaded, so only stuck tasks are checked.</span>
      <button type="button" class="btn btn--ghost btn--sm" @click="$emit('retry')">Try again</button>
    </p>
  </BasePanel>
</template>

<style scoped>
.radar {
  display: grid;
}

.radar__item {
  display: grid;
  grid-template-columns: 24px 1fr;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-top: 1px solid var(--color-border);
}

.radar__item:first-child {
  border-top: 0;
}

.radar__icon {
  display: grid;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--tone-neutral-bg);
  color: var(--tone-neutral-fg);
  place-items: center;
}

.radar__icon.is-red {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}

.radar__icon.is-amber {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.radar__icon.is-blue {
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
}

.radar__body {
  display: grid;
  gap: 2px;
  min-width: 0;
  font-size: var(--text-sm);
}

.radar__title {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
  font-weight: var(--weight-medium);
}

.radar__task {
  overflow: hidden;
  color: var(--color-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.radar__detail {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.radar__more {
  margin: 0 var(--space-4) var(--space-3);
}
.radar__partial {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  margin: 0;
  padding: var(--space-2) var(--space-4) var(--space-3);
  border-top: 1px solid var(--color-border);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}
.radar__partial span {
  flex: 1 1 12rem;
}
</style>
