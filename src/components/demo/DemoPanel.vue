<script setup>
/*
 * DevFlow Demo only (Settings › Demo): see the app as another role, preview loading and error states,
 * and put the demo data back as it started. Everything stays on the phone (src/demo/mockServer.js);
 * the roles show what each person would see, they don't secure anything.
 */
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import BasePanel from '@/components/base/BasePanel.vue'
import { getRoleMeta } from '@/constants/roles.js'
import { DEMO_MESSAGES } from '@/demo/demoMode.js'
import { demoPersonas, demoPreview, resetDemoData, setDemoPreview, switchPersona } from '@/demo/mockServer.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useLiveStore } from '@/stores/liveStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

const auth = useAuthStore()
const workspace = useWorkspaceStore()
const live = useLiveStore()
const toast = useToastStore()
const confirm = useConfirmStore()
const router = useRouter()

const personas = ref(demoPersonas())
const preview = ref(demoPreview())
const busy = ref(false)

const PREVIEWS = [
  { key: 'none', label: 'Normal' },
  { key: 'loading', label: 'Loading' },
  { key: 'error', label: 'Loading fails' },
  { key: 'save-error', label: 'Saving fails' },
]

/** Every page shows the demo again, as the person now signed in, from the dashboard. */
async function reloadApp() {
  await auth.refreshSession()
  workspace.reset()
  await workspace.loadWorkspace()
  live.resync()
  personas.value = demoPersonas()
  await router.push({ name: 'dashboard' })
}

async function viewAs(persona) {
  if (persona.current || busy.value) return
  busy.value = true
  try {
    switchPersona(persona.userId)
    await reloadApp()
    toast.info(`You’re now viewing DevFlow as ${persona.user.name} (${persona.label}).`)
  } finally {
    busy.value = false
  }
}

function choosePreview(key) {
  setDemoPreview(key)
  preview.value = key
  live.resync()
}

async function reset() {
  const ok = await confirm.ask({
    title: 'Reset the demo data?',
    message: 'Everything you added or changed in this demo goes back to how it started.',
    confirmLabel: 'Reset demo data',
    tone: 'danger',
  })
  if (!ok) return
  busy.value = true
  try {
    resetDemoData()
    choosePreview('none')
    await reloadApp()
    toast.success(DEMO_MESSAGES.reset)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <BasePanel title="Demo" subtitle="Try DevFlow with sample data. Nothing here reaches a server.">
    <div class="demo-panel">
      <p class="demo-panel__note">
        <AppIcon name="alert" :size="14" />
        {{ DEMO_MESSAGES.temporary }} Closing the app also puts the demo data back.
      </p>

      <section class="demo-panel__section" aria-labelledby="demo-role-title">
        <h3 id="demo-role-title" class="demo-panel__heading">View as</h3>
        <p class="demo-panel__hint">See what each workspace role sees and can do. For trying the screens only.</p>
        <ul role="list" class="demo-panel__people">
          <li v-for="persona in personas" :key="persona.userId">
            <button
              type="button"
              class="demo-person"
              :class="{ 'is-current': persona.current }"
              :aria-pressed="persona.current"
              :disabled="busy"
              @click="viewAs(persona)"
            >
              <span class="demo-person__name">{{ persona.user.name }}</span>
              <span class="demo-person__title">{{ persona.user.title }}</span>
              <BaseBadge :tone="getRoleMeta(persona.user.role).tone">{{ getRoleMeta(persona.user.role).label }}</BaseBadge>
              <AppIcon v-if="persona.current" name="check" :size="16" class="demo-person__check" />
            </button>
          </li>
        </ul>
      </section>

      <section class="demo-panel__section" aria-labelledby="demo-preview-title">
        <h3 id="demo-preview-title" class="demo-panel__heading">Preview a state</h3>
        <p class="demo-panel__hint">Shows how pages look while loading, or when loading or saving fails. Choose Normal to go back.</p>
        <div class="demo-panel__previews" role="radiogroup" aria-labelledby="demo-preview-title">
          <button
            v-for="item in PREVIEWS"
            :key="item.key"
            type="button"
            role="radio"
            class="btn btn--sm"
            :class="preview === item.key ? 'btn--primary' : 'btn--secondary'"
            :aria-checked="preview === item.key"
            @click="choosePreview(item.key)"
          >
            {{ item.label }}
          </button>
        </div>
      </section>

      <section class="demo-panel__section" aria-labelledby="demo-reset-title">
        <h3 id="demo-reset-title" class="demo-panel__heading">Reset Demo Data</h3>
        <p class="demo-panel__hint">Removes what you added and undoes what you changed.</p>
        <button type="button" class="btn btn--secondary demo-panel__reset" :disabled="busy" @click="reset">
          <AppIcon name="refresh" :size="16" />
          Reset demo data
        </button>
      </section>
    </div>
  </BasePanel>
</template>

<style scoped>
.demo-panel {
  display: grid;
  gap: var(--space-6);
}

.demo-panel__note {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin: 0;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.demo-panel__note :deep(svg) {
  flex-shrink: 0;
  margin-top: 3px;
}

.demo-panel__section {
  display: grid;
  gap: var(--space-2);
}

.demo-panel__heading {
  margin: 0;
  font-size: var(--text-base);
  font-weight: var(--weight-semibold);
}

.demo-panel__hint {
  margin: 0;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.demo-panel__people {
  display: grid;
  gap: var(--space-2);
  margin: 0;
}

.demo-person {
  display: grid;
  grid-template-columns: 1fr auto auto;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  width: 100%;
  min-height: 48px;
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.demo-person:hover:not(:disabled) {
  border-color: var(--color-primary-600);
}

.demo-person.is-current {
  border-color: var(--color-primary-600);
  background: var(--color-primary-50);
}

.demo-person__name {
  grid-column: 1;
  font-weight: var(--weight-semibold);
}

.demo-person__title {
  grid-column: 1;
  grid-row: 2;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.demo-person :deep(.badge) {
  grid-column: 2;
  grid-row: 1 / span 2;
}

.demo-person__check {
  grid-column: 3;
  grid-row: 1 / span 2;
  color: var(--color-primary-600);
}

.demo-panel__previews {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.demo-panel__reset {
  justify-self: start;
}
</style>
