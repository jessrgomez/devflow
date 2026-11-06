<script setup>
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import AvatarStack from '@/components/base/AvatarStack.vue'
import ProgressBar from '@/components/base/ProgressBar.vue'
import { useAuthStore } from '@/stores/authStore.js'

const props = defineProps({
  project: { type: Object, required: true },
  /** { totalCount, openCount, doneCount, openBugCount } or null while loading */
  stats: { type: Object, default: null },
  members: { type: Array, default: () => [] },
  /** Shows the edit button (projects.update: managers and admins). */
  editable: { type: Boolean, default: false },
  /** projects.manage_members: the members button reads "Members & roles", otherwise "Members" (view only). */
  canManageMembers: { type: Boolean, default: false },
})

const emit = defineEmits(['edit', 'members'])

// Open bugs only where the role permissions give you this project's Issues & Bugs (the API then
// leaves bugs out of the counts too).
const auth = useAuthStore()
const seesBugs = computed(() => auth.canOpenModuleIn('issues', props.project))

const boardLink = computed(() => ({
  name: 'project-board',
  params: { projectKey: props.project.key },
}))

const percentDone = computed(() => {
  if (!props.stats?.totalCount) return 0
  return Math.round((props.stats.doneCount / props.stats.totalCount) * 100)
})
</script>

<template>
  <article class="project-card">
    <div class="project-card__head">
      <span class="project-mark" :style="{ backgroundColor: project.color }" aria-hidden="true">
        {{ project.key.charAt(0) }}
      </span>
      <div class="project-card__titles">
        <h2 class="project-card__name">
          <RouterLink :to="boardLink">{{ project.name }}</RouterLink>
        </h2>
        <span class="task-key">{{ project.key }}</span>
      </div>
      <button
        v-if="editable"
        type="button"
        class="icon-btn"
        :aria-label="`Edit ${project.name}`"
        title="Edit project"
        @click="emit('edit', project)"
      >
        <AppIcon name="pencil" :size="16" />
      </button>
    </div>

    <p class="project-card__description">{{ project.description || 'No description yet.' }}</p>

    <dl class="project-card__stats">
      <div>
        <dt>Open tasks</dt>
        <dd>{{ stats?.openCount ?? '—' }}</dd>
      </div>
      <div v-if="seesBugs">
        <dt>Open bugs</dt>
        <dd>{{ stats?.openBugCount ?? '—' }}</dd>
      </div>
      <div>
        <dt>Done</dt>
        <dd>{{ stats?.totalCount ? `${percentDone}%` : '—' }}</dd>
      </div>
    </dl>
    <ProgressBar :value="percentDone" :label="`${project.name}: tasks done`" size="sm" />

    <footer class="project-card__footer">
      <button
        type="button"
        class="project-card__members"
        :aria-label="canManageMembers ? `Members and project roles of ${project.name}` : `Members of ${project.name}`"
        :title="canManageMembers ? 'Members & roles' : 'Members'"
        @click="emit('members', project)"
      >
        <AvatarStack :users="members" :size="26" />
        <span class="project-card__members-label">{{ canManageMembers ? 'Members & roles' : 'Members' }}</span>
      </button>
      <RouterLink :to="boardLink" class="btn btn--secondary btn--sm">
        Open board
        <AppIcon name="arrow-right" :size="14" />
      </RouterLink>
    </footer>
  </article>
</template>

<style scoped>
.project-card {
  container-type: inline-size;
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.project-card:hover {
  border-color: var(--color-border-strong);
  box-shadow: var(--shadow-sm);
}

.project-card__head {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
}

.project-mark {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border-radius: var(--radius-md);
  color: #fff;
  font-size: var(--text-lg);
  font-weight: var(--weight-bold);
}

.project-card__titles {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.project-card__name {
  font-size: var(--text-md);
  line-height: 1.3;
}

.project-card__name a {
  color: var(--color-text);
}

.project-card__name a:hover {
  color: var(--color-link);
}

.project-card__description {
  display: -webkit-box;
  min-height: 2.9em;
  overflow: hidden;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
}

.project-card__stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
  margin: 0;
}

.project-card__stats dt {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.project-card__stats dd {
  margin: 2px 0 0;
  color: var(--color-text);
  font-size: var(--text-lg);
  font-weight: var(--weight-semibold);
  font-variant-numeric: tabular-nums;
}

.project-card__members {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  padding: 2px 6px 2px 2px;
  border: none;
  border-radius: var(--radius-full);
  background: none;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  cursor: pointer;
}

.project-card__members:hover {
  background: var(--color-gray-100);
  color: var(--color-text);
}

.project-card__members-label {
  white-space: nowrap;
}

/*
 * Narrow card (phones, three cards side by side): the members on their own line, then a
 * full-width Open board. From 340px inside the card, side by side again. A container query, so it
 * follows the card's width rather than the screen's.
 */
.project-card__footer {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: var(--space-3);
  margin-top: auto;
}

.project-card__footer .project-card__members {
  align-self: flex-start;
  max-width: 100%;
}

.project-card__footer .btn {
  justify-content: center;
}

@container (min-width: 340px) {
  .project-card__footer {
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
  }

  .project-card__footer .project-card__members {
    align-self: auto;
  }

  .project-card__footer .btn {
    flex: none;
  }
}
</style>
