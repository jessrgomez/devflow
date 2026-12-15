<script setup>
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import { useDismissable } from '@/composables/useDismissable.js'
import { getModule } from '@/constants/modules.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

// Pages whose URL contains the project key (/projects/WEB, /qa/WEB, /chat/WEB/...),
// mapped to the page to open for another project.
const PROJECT_ROUTES = {
  'project-board': 'project-board',
  qa: 'qa',
  delivery: 'delivery',
  chat: 'chat',
  'chat-ticket': 'chat',
  meetings: 'meetings',
}

const workspace = useWorkspaceStore()
const auth = useAuthStore()
const toast = useToastStore()
const route = useRoute()
const router = useRouter()

const isOpen = ref(false)
const rootRef = ref(null)
const triggerRef = ref(null)
useDismissable(rootRef, isOpen, { returnFocusTo: triggerRef })

const isLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const project = computed(() => workspace.currentProject)

function chooseProject(projectId) {
  workspace.selectProject(projectId)
  isOpen.value = false
  triggerRef.value?.focus()

  // On a project's board, QA Center or chat, switching project shows that project's page; where
  // the role permissions don't give you that module, the dashboard instead of an Access denied page.
  const targetRoute = PROJECT_ROUTES[route.name]
  const projectKey = workspace.projectsById[projectId]?.key
  const module = getModule(route.meta.module)
  if ((targetRoute || route.name === 'issues') && module?.view && !auth.canOpenModuleIn(module, projectId)) {
    const name = workspace.projectsById[projectId]?.name ?? 'that project'
    toast.info(`Your role can’t open ${route.meta.title ?? 'this page'} in ${name}, so here’s the dashboard.`)
    router.push({ name: 'dashboard' })
  } else if (targetRoute) {
    if (projectKey) router.push({ name: targetRoute, params: { projectKey } })
  } else if (route.name === 'issues' && projectKey) {
    // Issues & Bugs keeps the project in the query (it can also show all projects).
    router.push({ name: 'issues', query: { project: projectKey } })
  }
}
</script>

<template>
  <div ref="rootRef" class="project-selector">
    <span v-if="isLoading" class="skeleton project-selector__skeleton" aria-label="Loading projects" />

    <button
      v-else-if="project"
      ref="triggerRef"
      type="button"
      class="project-selector__trigger"
      aria-haspopup="true"
      aria-controls="project-menu"
      :aria-expanded="isOpen"
      @click="isOpen = !isOpen"
    >
      <span class="project-mark" :style="{ backgroundColor: project.color }" aria-hidden="true">
        {{ project.key.charAt(0) }}
      </span>
      <span class="project-selector__text">
        <span class="project-selector__eyebrow">Project</span>
        <span class="project-selector__name">{{ project.name }}</span>
      </span>
      <AppIcon name="chevron-down" :size="16" class="project-selector__chevron" />
    </button>

    <span v-else class="project-selector__empty">No projects</span>

    <div v-if="isOpen" id="project-menu" class="menu-panel project-selector__menu">
      <p class="project-selector__menu-title">Switch project</p>
      <ul role="list" class="project-selector__list">
        <li v-for="item in workspace.projects" :key="item.id">
          <button
            type="button"
            class="menu-item"
            :aria-current="item.id === workspace.currentProjectId ? 'true' : undefined"
            @click="chooseProject(item.id)"
          >
            <span class="project-mark" :style="{ backgroundColor: item.color }" aria-hidden="true">
              {{ item.key.charAt(0) }}
            </span>
            <span class="project-option__text">
              <span class="project-option__name">{{ item.name }}</span>
              <span class="project-option__key">{{ item.key }}</span>
            </span>
            <AppIcon
              v-if="item.id === workspace.currentProjectId"
              name="check"
              :size="16"
              class="project-option__check"
            />
          </button>
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.project-selector {
  position: relative;
  min-width: 0;
}

.project-selector__skeleton {
  width: 168px;
  height: 36px;
}

.project-selector__trigger {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  max-width: 100%;
  height: 42px;
  padding: 0 var(--space-2) 0 var(--space-1);
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  background: transparent;
  text-align: left;
}

.project-selector__trigger:hover,
.project-selector__trigger[aria-expanded='true'] {
  border-color: var(--color-border);
  background: var(--color-bg-subtle);
}

.project-mark {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-sm);
  color: #fff;
  font-size: var(--text-sm);
  font-weight: var(--weight-bold);
}

.project-selector__text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.2;
}

.project-selector__eyebrow {
  color: var(--color-text-muted);
  font-size: 11px;
  font-weight: var(--weight-medium);
}

.project-selector__name {
  overflow: hidden;
  color: var(--color-text);
  font-weight: var(--weight-semibold);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.project-selector__chevron {
  color: var(--color-text-muted);
}

.project-selector__empty {
  color: var(--color-text-muted);
}

.project-selector__menu {
  left: 0;
  width: 280px;
}

.project-selector__menu-title {
  padding: var(--space-1) var(--space-3) var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.project-selector__list {
  display: grid;
  gap: 2px;
  margin: 0;
}

.menu-item[aria-current='true'] {
  background: var(--color-primary-50);
}

.project-option__text {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  line-height: 1.3;
}

.project-option__name {
  font-weight: var(--weight-medium);
}

.project-option__key {
  color: var(--color-text-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.project-option__check {
  color: var(--color-primary-600);
}

@media (max-width: 479px) {
  .project-selector__eyebrow {
    display: none;
  }

  .project-selector__name {
    max-width: 38vw;
  }

  .project-selector__menu {
    position: fixed;
    top: calc(var(--topbar-height) + var(--space-2));
    left: var(--space-3);
    right: var(--space-3);
    width: auto;
  }
}
</style>
