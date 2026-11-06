<script setup>
/*
 * The role permission matrix (Team & roles, ?section=permissions): what each role gives, grouped
 * by module. Two views:
 *
 *   Workspace roles  admin, manager, member, viewer: their workspace permissions (people,
 *                    settings, permissions...) and what they give in the projects they see
 *   Project roles    Project Manager ... QA Engineer, and "No project role": what each adds where
 *                    its holder works
 *
 * A module's view key ("See the QA Center") is its visibility: without it the module leaves the
 * sidebar and its pages and data are refused. Its actions need the view too.
 *
 * Read by permissions.view (admins by default); changed by permissions.manage (admins only).
 * Locked cells are the guardrails the API also enforces: the admin role keeps managing people and
 * permissions, and only it can have the permissions keys. Saving applies to everyone's next
 * request, is in the audit log, and reaches every open page live.
 *
 * In "In the projects they see", turning a module's view off also turns off that column's actions
 * of the module (they'd have no effect), and turning an action on turns its view on. (A project
 * role's actions use the view its holder's workspace role gives, so that tab doesn't cascade.)
 * Saving merges your changes into the latest matrix, so another admin's changes made meanwhile are
 * kept; the API refuses a save made from an outdated matrix (409), which is then merged again.
 */
import { computed, onMounted, ref } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { useDiscardConfirm } from '@/composables/useDiscardConfirm.js'
import {
  PROJECT_PERMISSION_GROUPS,
  PROJECT_ROLES,
  REQUIRED_VIEW,
  ROLES,
  WORKSPACE_PERMISSION_GROUPS,
  getPermissionLabel,
} from '@/constants/roles.js'
import { fetchPermissionMatrix, updatePermissionMatrix } from '@/services/permissionService.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'

const toast = useToastStore()
const workspace = useWorkspaceStore()

const VIEW_ROW = 'projects.view'
const NO_PROJECT_ROLE = { key: 'none', label: 'No project role', short: 'None' }

const matrix = ref(null)
const draft = ref(null)
const status = ref('loading') // 'loading' | 'ready' | 'error'
const loadError = ref('')
const saveError = ref('')
const saving = ref(false)
const tab = ref('workspace')
/** What a toggle also changed (shown above the table, until the next toggle). */
const notice = ref('')
/** That another admin saved while you had changes (stays until you save or discard). */
const othersNotice = ref('')
/** The matrix your draft started from: saving applies your changes since then to the latest one. */
const base = ref(null)

const canManage = computed(() => Boolean(matrix.value?.canManage))
const isDirty = computed(() => Boolean(draft.value) && JSON.stringify(pick(draft.value)) !== JSON.stringify(pick(matrix.value)))

function pick(source) {
  if (!source) return null
  const sorted = (part) => Object.fromEntries(Object.entries(part).map(([role, keys]) => [role, [...keys].sort()]))
  return { workspace: sorted(source.workspace), inProjects: sorted(source.inProjects), projectRoles: sorted(source.projectRoles) }
}

/** quiet: reload in place (no loading state), e.g. after a change arrived live. */
async function load({ quiet = false } = {}) {
  if (!quiet || status.value !== 'ready') status.value = 'loading'
  loadError.value = ''
  try {
    accept(await fetchPermissionMatrix())
    status.value = 'ready'
  } catch (err) {
    loadError.value = err.message
    status.value = 'error'
  }
}

function accept(data) {
  matrix.value = data
  base.value = pick(data)
  draft.value = structuredClone(pick(data))
  saveError.value = ''
  notice.value = ''
  othersNotice.value = ''
}

onMounted(load)

// The matrix changed (another admin, or the echo of your own save): show the latest, unless you're
// in the middle of changes of your own, which keep theirs when saved. While saving, the save's
// answer is the latest (a change saved meanwhile makes the API refuse it, and it's merged again).
useLiveEvents((event) => {
  if (event.type !== 'permissions.changed' || saving.value) return
  if (isDirty.value) {
    othersNotice.value = 'Another admin changed the role permissions. Saving keeps their changes and adds yours.'
    return
  }
  load({ quiet: true })
})

// Leaving with unsaved changes (another section, another page): ask first.
const confirmDiscard = useDiscardConfirm()
const guard = async () => !isDirty.value || (await confirmDiscard('Discard your changes to the role permissions?'))
onBeforeRouteLeave(guard)
onBeforeRouteUpdate(guard)

// ---------- Columns and people holding each role ----------

const workspaceColumns = computed(() =>
  ROLES.map((role) => ({
    ...role,
    count: workspace.people.filter((person) => person.role === role.key && person.active !== false).length,
  })),
)

// People (active accounts) holding the project role in at least one project, each counted once.
const projectColumns = computed(() => {
  const active = new Set(workspace.people.filter((person) => person.active !== false).map((person) => person.id))
  return [...PROJECT_ROLES, NO_PROJECT_ROLE].map((role) => {
    const holders = new Set()
    for (const project of workspace.projects) {
      for (const memberId of project.memberIds ?? []) {
        if ((project.memberRoles?.[memberId] ?? 'none') === role.key && active.has(memberId)) holders.add(memberId)
      }
    }
    return { ...role, count: holders.size }
  })
})

const peopleLabel = (count) => `${count} ${count === 1 ? 'person' : 'people'}`

// ---------- Cells ----------

/** Why this cell can't change, or '' (then only canManage decides). */
function lockReason(part, roleKey, key) {
  if (part === 'inProjects' && key === VIEW_ROW) return 'Seeing the project comes with being on it.'
  if (part === 'workspace' && roleKey === 'admin' && matrix.value?.locked?.admin?.includes(key)) {
    return 'The admin role always keeps this, so nobody locks everyone out.'
  }
  if (part === 'workspace' && roleKey !== 'admin' && matrix.value?.adminOnly?.includes(key)) {
    return 'Only the admin role can have this.'
  }
  return ''
}

function isChecked(part, roleKey, key) {
  if (part === 'inProjects' && key === VIEW_ROW) return true
  return draft.value?.[part]?.[roleKey]?.includes(key) ?? false
}

function toggle(part, roleKey, key, checked) {
  let keys = draft.value[part][roleKey] ?? []
  notice.value = ''
  if (checked) {
    keys = [...new Set([...keys, key])]
    // In the projects they see, an action brings its module's view along (it needs it).
    if (part === 'inProjects' && REQUIRED_VIEW[key] && !keys.includes(REQUIRED_VIEW[key])) {
      keys.push(REQUIRED_VIEW[key])
      notice.value = `Also turned on: ${getPermissionLabel(REQUIRED_VIEW[key])}, which ${getPermissionLabel(key)} needs.`
    }
  } else {
    keys = keys.filter((item) => item !== key)
    // In the projects they see, a module's view off takes this column's actions of the module too
    // (they'd do nothing). Not for project roles: theirs use the view the workspace role gives.
    const dependents = keys.filter((item) => REQUIRED_VIEW[item] === key)
    if (part === 'inProjects' && dependents.length) {
      keys = keys.filter((item) => !dependents.includes(item))
      notice.value = `Also turned off, as they need ${getPermissionLabel(key)}: ${dependents.map(getPermissionLabel).join(', ')}.`
    }
  }
  draft.value[part][roleKey] = keys
}

/** A tab with the keyboard: arrow keys move between the two. */
function tabKey(event) {
  if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return
  tab.value = tab.value === 'workspace' ? 'project' : 'workspace'
  document.getElementById(tab.value === 'workspace' ? 'matrix-tab-workspace' : 'matrix-tab-project')?.focus()
}

/** The id of a locked cell's explanation (for aria-describedby). */
const lockId = (part, roleKey, key) => `matrix-lock-${part}-${roleKey}-${key.replace('.', '-')}`

const projectGroupsWithoutView = PROJECT_PERMISSION_GROUPS.map((group) => ({
  ...group,
  items: group.items.filter((item) => item.key !== VIEW_ROW),
}))

/** The rows of the open view: [{ part, title, groups }]. */
const sections = computed(() =>
  tab.value === 'workspace'
    ? [
        { part: 'workspace', title: 'In the workspace', groups: WORKSPACE_PERMISSION_GROUPS },
        { part: 'inProjects', title: 'In the projects they see', groups: PROJECT_PERMISSION_GROUPS },
      ]
    : [{ part: 'projectRoles', title: 'Added where they work', groups: projectGroupsWithoutView }],
)
const columns = computed(() => (tab.value === 'workspace' ? workspaceColumns.value : projectColumns.value))

// ---------- Saving ----------

function discard() {
  load({ quiet: true }) // the latest matrix, another admin's changes included
}

/** Your changes since `base`, applied to `latest`: what others changed meanwhile stays. */
function merged(latest) {
  const result = {}
  for (const part of ['workspace', 'inProjects', 'projectRoles']) {
    result[part] = {}
    for (const role of Object.keys(latest[part])) {
      const before = new Set(base.value?.[part]?.[role] ?? [])
      const mine = new Set(draft.value[part][role] ?? [])
      const keys = new Set(latest[part][role])
      for (const key of before) if (!mine.has(key)) keys.delete(key)
      for (const key of mine) if (!before.has(key)) keys.add(key)
      result[part][role] = [...keys].sort()
    }
  }
  return result
}

/** Your changes applied to the latest matrix, sent with its version (refused if it's outdated by then). */
async function saveOnLatest() {
  const latest = await fetchPermissionMatrix()
  return updatePermissionMatrix({ ...merged(pick(latest)), version: latest.version })
}

async function save() {
  saving.value = true
  saveError.value = ''
  try {
    let saved
    try {
      saved = await saveOnLatest()
    } catch (err) {
      if (err.status !== 409) throw err
      saved = await saveOnLatest() // another admin saved in between: merge onto theirs once more
    }
    accept(saved)
    toast.success('Role permissions saved. They apply to everyone from now on.')
  } catch (err) {
    saveError.value = err.errors?.permissions ?? err.message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="matrix" aria-labelledby="matrix-title">
    <header class="matrix__intro">
      <h2 id="matrix-title" class="matrix__title">Role permissions</h2>
      <p class="matrix__lead">
        What each role can see and do, for everyone with that role. A module’s
        <strong>See …</strong> row is its visibility: without it, the module leaves the sidebar and its pages and data
        are refused, and its actions don’t apply. Someone’s permissions in a project are their workspace role’s, plus
        their project role’s where they work. Restrictions on one member stay in <strong>Project members</strong>.
      </p>
      <p v-if="matrix && !canManage" class="matrix__notice" role="note">
        <AppIcon name="shield" :size="16" />
        You can see the role permissions; only admins can change them.
      </p>
    </header>

    <StateMessage
      v-if="status === 'loading'"
      variant="info"
      icon="shield"
      title="Loading role permissions…"
      class="matrix__state"
    />
    <StateMessage
      v-else-if="status === 'error'"
      variant="error"
      title="Couldn’t load the role permissions"
      :description="loadError"
      retryable
      class="matrix__state"
      @retry="load"
    />

    <template v-else>
      <div class="matrix__tabs" role="tablist" aria-label="Which roles">
        <button
          id="matrix-tab-workspace"
          type="button"
          role="tab"
          class="matrix__tab"
          :aria-selected="tab === 'workspace'"
          :tabindex="tab === 'workspace' ? 0 : -1"
          aria-controls="matrix-panel"
          @click="tab = 'workspace'"
          @keydown="tabKey"
        >
          Workspace roles
        </button>
        <button
          id="matrix-tab-project"
          type="button"
          role="tab"
          class="matrix__tab"
          :aria-selected="tab === 'project'"
          :tabindex="tab === 'project' ? 0 : -1"
          aria-controls="matrix-panel"
          @click="tab = 'project'"
          @keydown="tabKey"
        >
          Project roles
        </button>
      </div>

      <div
        id="matrix-panel"
        class="matrix__panel"
        role="tabpanel"
        :aria-labelledby="tab === 'workspace' ? 'matrix-tab-workspace' : 'matrix-tab-project'"
      >
        <p class="matrix__hint">
          <template v-if="tab === 'workspace'">
            Admins, managers, members and viewers. “In the projects they see”: what the role gives in every project
            its holder is on (admins: every project, while they have <em>See and work in every project</em>).
          </template>
          <template v-else>
            Added to the workspace role’s permissions in the projects where the person works (not for a read-only
            role). “No project role”: members without one.
          </template>
        </p>

        <p v-if="othersNotice" class="matrix__change-note" role="status">{{ othersNotice }}</p>
        <p v-if="notice" class="matrix__change-note" role="status">{{ notice }}</p>

        <div class="matrix__scroll">
          <table class="matrix__table">
            <caption class="visually-hidden">
              {{ tab === 'workspace' ? 'Permissions of each workspace role' : 'Permissions each project role adds' }}
            </caption>
            <thead>
              <tr>
                <th scope="col" class="matrix__corner">Permission</th>
                <th v-for="column in columns" :key="column.key" scope="col" class="matrix__role">
                  <span class="matrix__role-name">{{ column.label }}</span>
                  <span class="matrix__role-count">{{ peopleLabel(column.count) }}</span>
                </th>
              </tr>
            </thead>
            <tbody v-for="section in sections" :key="section.part">
              <tr class="matrix__section-row">
                <th scope="colgroup" :colspan="columns.length + 1">{{ section.title }}</th>
              </tr>
              <template v-for="group in section.groups" :key="`${section.part}-${group.group}`">
                <tr class="matrix__group-row">
                  <th scope="rowgroup" :colspan="columns.length + 1">{{ group.group }}</th>
                </tr>
                <tr v-for="item in group.items" :key="`${section.part}-${item.key}`">
                  <th scope="row" class="matrix__permission">
                    <span>{{ item.label }}</span>
                    <code class="matrix__key">{{ item.key }}</code>
                    <span v-if="item.hint" class="matrix__item-hint">{{ item.hint }}</span>
                  </th>
                  <td v-for="column in columns" :key="column.key" class="matrix__cell">
                    <label
                      class="matrix__check"
                      :title="lockReason(section.part, column.key, item.key) || undefined"
                    >
                      <input
                        type="checkbox"
                        :checked="isChecked(section.part, column.key, item.key)"
                        :disabled="!canManage || saving || Boolean(lockReason(section.part, column.key, item.key))"
                        :aria-label="`${column.label}: ${item.label}`"
                        :aria-describedby="lockReason(section.part, column.key, item.key) ? lockId(section.part, column.key, item.key) : undefined"
                        @change="toggle(section.part, column.key, item.key, $event.target.checked)"
                      />
                      <span
                        v-if="lockReason(section.part, column.key, item.key)"
                        :id="lockId(section.part, column.key, item.key)"
                        class="visually-hidden"
                      >
                        {{ lockReason(section.part, column.key, item.key) }}
                      </span>
                      <AppIcon
                        v-if="lockReason(section.part, column.key, item.key)"
                        name="lock"
                        :size="12"
                        class="matrix__lock"
                        aria-hidden="true"
                      />
                    </label>
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>

        <!-- The lock reasons, visible (a hover title alone never shows on touch screens). -->
        <p class="matrix__legend">
          <AppIcon name="lock" :size="12" aria-hidden="true" />
          <template v-if="tab === 'workspace'">
            Locked: the admin role always keeps managing people and permissions, so nobody locks everyone out; only
            the admin role can have the permissions keys; seeing a project comes with being on it.
          </template>
          <template v-else>
            Seeing the project comes with being on it, so it isn’t a project role’s to give.
          </template>
        </p>
      </div>

      <footer v-if="canManage" class="matrix__footer">
        <p v-if="saveError" class="matrix__error" role="alert">{{ saveError }}</p>
        <p v-else-if="isDirty" class="matrix__dirty" role="status">Unsaved changes.</p>
        <div class="matrix__actions">
          <button type="button" class="btn btn--secondary" :disabled="!isDirty || saving" @click="discard">
            Discard
          </button>
          <button type="button" class="btn btn--primary" :disabled="!isDirty || saving" @click="save">
            {{ saving ? 'Saving…' : 'Save permissions' }}
          </button>
        </div>
      </footer>
    </template>
  </section>
</template>

<style scoped>
.matrix {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
}

.matrix__title {
  margin: 0;
  font-size: var(--text-lg);
}

.matrix__lead,
.matrix__hint {
  max-width: 72ch;
  margin: var(--space-2) 0 0;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.matrix__notice {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  margin: var(--space-3) 0 0;
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tone-blue-bg);
  color: var(--tone-blue-fg);
  font-size: var(--text-sm);
}

.matrix__tabs {
  display: flex;
  gap: var(--space-1);
  border-bottom: 1px solid var(--color-border);
}

.matrix__tab {
  padding: var(--space-2) var(--space-3);
  border: 0;
  border-bottom: 2px solid transparent;
  background: none;
  color: var(--color-text-secondary);
  font: inherit;
  font-weight: var(--weight-medium);
  cursor: pointer;
}

.matrix__tab[aria-selected='true'] {
  border-bottom-color: var(--color-primary-600);
  color: var(--color-text);
}

.matrix__tab:focus-visible {
  outline: 2px solid var(--color-focus-ring);
  outline-offset: 2px;
}

.matrix__hint {
  margin: 0 0 var(--space-3);
}

.matrix__legend {
  display: flex;
  gap: var(--space-2);
  align-items: baseline;
  max-width: 72ch;
  margin: var(--space-3) 0 0;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.matrix__change-note {
  margin: 0 0 var(--space-3);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
  font-size: var(--text-sm);
}

/* The table scrolls inside its box on narrow screens; the page never scrolls sideways. */
.matrix__scroll {
  max-width: 100%;
  overflow-x: auto;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.matrix__table {
  width: 100%;
  border-collapse: separate;
  border-spacing: 0;
  font-size: var(--text-sm);
}

.matrix__table th,
.matrix__table td {
  border-bottom: 1px solid var(--color-border);
}

.matrix__corner,
.matrix__permission {
  position: sticky;
  left: 0;
  z-index: 1;
  min-width: 14rem;
  background: var(--color-bg-surface);
  text-align: left;
}

.matrix__corner {
  padding: var(--space-3);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  text-transform: uppercase;
  letter-spacing: 0.04em;
}

.matrix__role {
  min-width: 6.5rem;
  padding: var(--space-3) var(--space-2);
  vertical-align: bottom;
  text-align: center;
}

.matrix__role-name {
  display: block;
  font-weight: var(--weight-semibold);
}

.matrix__role-count {
  display: block;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-regular);
}

.matrix__section-row th {
  padding: var(--space-3);
  background: var(--color-bg-subtle);
  font-size: var(--text-sm);
  text-align: left;
}

.matrix__group-row th {
  padding: var(--space-2) var(--space-3) var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  text-align: left;
  text-transform: uppercase;
  letter-spacing: 0.04em;
}

.matrix__permission {
  padding: var(--space-2) var(--space-3);
  font-weight: var(--weight-regular);
}

.matrix__permission > span:first-child {
  display: block;
  color: var(--color-text);
}

.matrix__key {
  color: var(--color-text-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
}

.matrix__item-hint {
  display: block;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.matrix__cell {
  text-align: center;
}

.matrix__check {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 2.75rem;
  min-height: 2.75rem; /* a comfortable touch target */
  cursor: pointer;
}

.matrix__check:has(input:disabled) {
  cursor: default;
}

.matrix__lock {
  position: absolute;
  right: 2px;
  bottom: 6px;
  color: var(--color-text-muted);
}

.matrix__footer {
  position: sticky;
  bottom: 0;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-3);
  padding: var(--space-3) 0;
  background: var(--color-bg-app);
}

.matrix__error {
  margin: 0;
  color: var(--color-danger);
  font-size: var(--text-sm);
}

.matrix__dirty {
  margin: 0;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.matrix__actions {
  display: flex;
  gap: var(--space-2);
}

/* Phones: a narrower permission column, so a few roles fit beside it. */
@media (max-width: 559px) {
  .matrix__corner,
  .matrix__permission {
    min-width: 9.5rem;
    max-width: 9.5rem;
  }

  .matrix__key,
  .matrix__item-hint {
    display: none;
  }

  .matrix__role {
    min-width: 4.75rem;
  }
}
</style>
