<script setup>
/*
 * Team & roles, three sections that stay separate:
 *   People (?section omitted)  admins only (the API checks too): add people, change workspace
 *                              roles, deactivate, reset passwords, and the removal policy.
 *   Project members            (?section=projects) the projects whose members and project roles
 *                              this person may change: managers, admins and each project's
 *                              Project Manager or Team Lead. The only section they see.
 *   Permissions                (?section=permissions) the role permission matrix: what each
 *                              workspace and project role gives (permissions.view to see it,
 *                              permissions.manage to change it; admins by default).
 *
 *   Tabs        Active | Deactivated | Removed (?status=), with counts
 *   Filters     search by name or email (?q=), role (?role=), eligible only (?eligible=1)
 *   Pages       20 people per page (?page=), by name
 *
 * Removal: an account deactivated for 30+ days can be removed (soft: it moves to
 * Removed, its work stays). Removed accounts can be restored as deactivated. The
 * API decides eligibility and enforces every rule; nothing is removed automatically.
 */
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import AccountFormDialog from '@/components/team/AccountFormDialog.vue'
import AccountHistoryDialog from '@/components/team/AccountHistoryDialog.vue'
import PermissionMatrix from '@/components/team/PermissionMatrix.vue'
import ProjectMemberships from '@/components/team/ProjectMemberships.vue'
import ResetPasswordDialog from '@/components/team/ResetPasswordDialog.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { PERMISSIONS, ROLES, getRoleMeta } from '@/constants/roles.js'
import * as accountService from '@/services/accountService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { REMOVAL_AFTER_DAYS, describeLifecycle } from '@/utils/accountLifecycle.js'

const PAGE_SIZE = 20
const SEARCH_DELAY_MS = 300
const TABS = [
  { key: 'active', label: 'Active' },
  { key: 'deactivated', label: 'Deactivated' },
  { key: 'removed', label: 'Removed' },
]

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToastStore()
const confirm = useConfirmStore()
const workspace = useWorkspaceStore()

// ---------- Section ----------
// Each account action shows only to whoever has its permission (all admins today); the API checks the same.
const perms = usePermissions()
const canManageUsers = computed(() => perms.can(PERMISSIONS.VIEW_USERS))
const canEditAccounts = computed(() => perms.can(PERMISSIONS.MANAGE_USERS))
const canDeactivate = computed(() => perms.can(PERMISSIONS.DEACTIVATE_USERS))
const canRemove = computed(() => perms.can(PERMISSIONS.REMOVE_USERS))
const canRestore = computed(() => perms.can(PERMISSIONS.RESTORE_USERS))
const canSeePermissions = computed(() => perms.can(PERMISSIONS.VIEW_PERMISSIONS))
const section = computed(() => {
  if (route.query.section === 'permissions' && canSeePermissions.value) return 'permissions'
  return !canManageUsers.value || route.query.section === 'projects' ? 'projects' : 'people'
})

// ---------- Tab, filters and page (from the URL) ----------
const text = (value) => (typeof value === 'string' ? value : '')
const filters = computed(() => {
  const status = TABS.some((tab) => tab.key === route.query.status) ? route.query.status : 'active'
  return {
    status,
    q: text(route.query.q).trim(),
    role: ROLES.some((role) => role.key === route.query.role) ? route.query.role : '',
    eligibleOnly: status === 'deactivated' && route.query.eligible === '1',
    page: Math.max(0, (Number.parseInt(text(route.query.page), 10) || 1) - 1), // ?page= counts from 1
  }
})
const hasFilters = computed(() => Boolean(filters.value.q || filters.value.role || filters.value.eligibleOnly))

/** Changes filters (back to page 1 unless a page is given) and keeps them in the URL. */
function setFilters(changes) {
  const next = { ...filters.value, page: 0, ...changes }
  router.replace({
    query: {
      status: next.status === 'active' ? undefined : next.status,
      q: next.q || undefined,
      role: next.role || undefined,
      eligible: next.status === 'deactivated' && next.eligibleOnly ? '1' : undefined,
      page: next.page ? String(next.page + 1) : undefined,
    },
  })
}

function tabLink(status) {
  return { query: { status: status === 'active' ? undefined : status, q: filters.value.q || undefined, role: filters.value.role || undefined } }
}

// Search as you type, after a short pause.
const searchText = ref(filters.value.q)
let searchTimer = null
watch(searchText, (value) => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => setFilters({ q: value.trim() }), SEARCH_DELAY_MS)
})
watch(
  () => filters.value.q,
  (q) => {
    if (q !== searchText.value.trim()) searchText.value = q
  },
)

// ---------- Data ----------
// Accounts are only loaded in the People section (admins).
const { data, status, error, reload, refresh, refreshSoon } = useAsyncData(
  () => (section.value === 'people' ? JSON.stringify(filters.value) : null),
  () => accountService.fetchAccounts({ ...filters.value, size: PAGE_SIZE }),
)
const accounts = computed(() => data.value?.items ?? [])
const counts = computed(() => data.value?.counts ?? null)
const isLoading = computed(() => status.value === 'idle' || status.value === 'loading')
const pageInfo = computed(() => {
  const page = data.value
  if (!page || page.totalItems === 0) return null
  const first = page.page * page.size + 1
  return { first, last: first + page.items.length - 1, total: page.totalItems, page: page.page, totalPages: page.totalPages }
})

// A page that emptied (e.g. its last person was removed) shows the last page that still has people.
watch(data, (page) => {
  if (page && page.items.length === 0 && page.page > 0 && page.totalPages > 0) setFilters({ page: page.totalPages - 1 })
})

// Another admin's changes (or this admin's, from another tab) appear right away.
useLiveEvents((event) => {
  if (event.type === 'user.saved') refreshSoon()
  else if (event.type === 'resync') refresh()
})

/** Account IDs with a change in flight, so their controls are disabled meanwhile. */
const busyIds = ref(new Set())

async function runFor(account, action) {
  busyIds.value = new Set(busyIds.value).add(account.id)
  try {
    return await action()
  } finally {
    const next = new Set(busyIds.value)
    next.delete(account.id)
    busyIds.value = next
  }
}

const isSelf = (account) => account.id === auth.user?.id
const lifecycleOf = (account) => describeLifecycle(account)

// ---------- Role, deactivate, reactivate ----------
async function changeRole(account, event) {
  const select = event.target
  const role = select.value
  const roleLabel = getRoleMeta(role).label.toLowerCase()
  if (isSelf(account) && role !== 'admin') {
    const ok = await confirm.ask({
      title: `Make yourself a ${roleLabel}?`,
      message: 'You’ll no longer be able to manage people and roles. Another admin can make you an admin again.',
      confirmLabel: `Make me a ${roleLabel}`,
      tone: 'danger',
    })
    if (!ok) {
      select.value = account.role
      return
    }
  }
  try {
    const saved = await runFor(account, () => accountService.updateAccount(account.id, { role }))
    toast.success(`${saved.name} is now ${role === 'admin' ? 'an' : 'a'} ${roleLabel}.`)
    refresh()
    // New permissions for yourself; AppLayout leaves this page if you're no longer an admin.
    if (isSelf(saved)) await auth.refreshSession()
  } catch (err) {
    select.value = account.role // the select shows the role that's actually saved
    toast.error(`Couldn't change ${account.name}'s role. ${err.message}`)
  }
}

async function toggleActive(account) {
  const activate = !account.active
  if (!activate) {
    const ok = await confirm.ask({
      title: `Deactivate ${account.name}?`,
      message:
        'They’ll be signed out right away and can’t sign in until you reactivate them. Their tasks and messages stay. ' +
        `After ${REMOVAL_AFTER_DAYS} days deactivated, the account can be removed.`,
      confirmLabel: 'Deactivate',
      tone: 'danger',
    })
    if (!ok) return
  }
  try {
    const saved = await runFor(account, () => accountService.updateAccount(account.id, { active: activate }))
    toast.success(
      activate ? `${saved.name} can sign in again.` : `${saved.name} is deactivated and signed out. Find them under Deactivated.`,
    )
    refresh()
  } catch (err) {
    toast.error(`Couldn't ${activate ? 'reactivate' : 'deactivate'} ${account.name}. ${err.message}`)
  }
}

// ---------- Remove, restore ----------
async function removeAccount(account) {
  const ok = await confirm.ask({
    title: `Remove ${account.name}?`,
    message:
      'They’ll move to the Removed tab and disappear from team lists, project members and pickers. ' +
      'Their tasks, comments, test runs and history stay. You can restore the account later.',
    confirmLabel: 'Remove',
    tone: 'danger',
  })
  if (!ok) return
  try {
    await runFor(account, () => accountService.removeAccount(account.id))
    toast.success(`Removed ${account.name}. You can restore them from the Removed tab.`)
    refresh()
  } catch (err) {
    toast.error(`Couldn't remove ${account.name}. ${err.message}`)
    refresh() // e.g. someone reactivated them meanwhile: show what's true now
  }
}

async function restoreAccount(account) {
  try {
    await runFor(account, () => accountService.restoreAccount(account.id))
    toast.success(`Restored ${account.name} as deactivated. Reactivate them to let them sign in.`)
    refresh()
  } catch (err) {
    toast.error(`Couldn't restore ${account.name}. ${err.message}`)
  }
}

// ---------- Dialogs ----------
const accountDialog = reactive({ open: false })
const resetDialog = reactive({ open: false, account: null })
const historyDialog = reactive({ open: false, account: null })

async function createAccount(input) {
  const created = await accountService.createAccount(input)
  toast.success(`Added ${created.name}. Share their temporary password with them privately.`)
  refresh()
}

function openReset(account) {
  resetDialog.account = account
  resetDialog.open = true
}

async function resetPassword(password) {
  const account = resetDialog.account
  await accountService.resetPassword(account.id, password)
  toast.success(`${account.name} has a new temporary password and was signed out.`)
}

function openHistory(account) {
  historyDialog.account = account
  historyDialog.open = true
}

// ---------- Empty states ----------
const emptyState = computed(() => {
  if (hasFilters.value) {
    return filters.value.eligibleOnly && !filters.value.q && !filters.value.role
      ? {
          title: 'No accounts can be removed yet',
          description: `Accounts can be removed ${REMOVAL_AFTER_DAYS} days after they’re deactivated.`,
        }
      : { title: 'No one matches', description: 'Try another name or email, or clear the filters.' }
  }
  return {
    active: { title: 'No active accounts', description: 'Add the first person to the workspace.' },
    deactivated: {
      title: 'No deactivated accounts',
      description: 'People you deactivate are listed here. They can’t sign in until you reactivate them.',
    },
    removed: {
      title: 'No removed accounts',
      description: `Accounts deactivated for ${REMOVAL_AFTER_DAYS}+ days can be removed. They’re listed here and can be restored.`,
    },
  }[filters.value.status]
})
</script>

<template>
  <div class="team-page">
    <PageHeader title="Team & roles">
      <template #subtitle>
        <template v-if="section === 'projects'">The members of your projects and their project roles.</template>
        <template v-else-if="section === 'permissions'">What each role can see and do.</template>
        <template v-else-if="counts">{{ counts.active }} people can sign in.</template>
        <template v-else>Who can sign in to this workspace, and what they can do.</template>
      </template>
      <template v-if="section === 'people' && canEditAccounts" #actions>
        <button type="button" class="btn btn--primary" :disabled="status === 'error'" @click="accountDialog.open = true">
          <AppIcon name="plus" :size="16" />
          Add person
        </button>
      </template>
    </PageHeader>

    <nav v-if="canManageUsers || canSeePermissions" class="team-page__sections" aria-label="Team & roles sections">
      <RouterLink
        v-if="canManageUsers"
        :to="{ query: {} }"
        class="team-page__section"
        :aria-current="section === 'people' ? 'page' : undefined"
      >
        People &amp; workspace roles
      </RouterLink>
      <RouterLink
        :to="{ query: { section: 'projects' } }"
        class="team-page__section"
        :aria-current="section === 'projects' ? 'page' : undefined"
      >
        Project members
      </RouterLink>
      <RouterLink
        v-if="canSeePermissions"
        :to="{ query: { section: 'permissions' } }"
        class="team-page__section"
        :aria-current="section === 'permissions' ? 'page' : undefined"
      >
        Permissions
      </RouterLink>
    </nav>

    <ProjectMemberships v-if="section === 'projects'" />

    <PermissionMatrix v-else-if="section === 'permissions'" />

    <div v-else class="team-page__layout">
      <section class="people" aria-labelledby="people-title">
        <h2 id="people-title" class="visually-hidden">People</h2>

        <nav class="people__tabs" aria-label="Account status">
          <RouterLink
            v-for="tab in TABS"
            :key="tab.key"
            :to="tabLink(tab.key)"
            class="people__tab"
            :class="{ 'is-current': filters.status === tab.key }"
            :aria-current="filters.status === tab.key ? 'page' : undefined"
          >
            {{ tab.label }}
            <span v-if="counts" class="people__tab-count">{{ counts[tab.key] }}</span>
          </RouterLink>
        </nav>

        <div class="people__filters">
          <div class="people__search">
            <AppIcon name="search" :size="16" class="people__search-icon" />
            <label for="people-search" class="visually-hidden">Search by name or email</label>
            <input
              id="people-search"
              v-model="searchText"
              class="form-control"
              type="search"
              placeholder="Search by name or email"
              autocomplete="off"
            />
          </div>
          <label class="people__role-filter">
            <span class="visually-hidden">Role</span>
            <select class="form-control" :value="filters.role" @change="setFilters({ role: $event.target.value })">
              <option value="">All roles</option>
              <option v-for="role in ROLES" :key="role.key" :value="role.key">{{ role.label }}</option>
            </select>
          </label>
          <label v-if="filters.status === 'deactivated'" class="people__eligible">
            <input
              type="checkbox"
              :checked="filters.eligibleOnly"
              @change="setFilters({ eligibleOnly: $event.target.checked })"
            />
            Only eligible for removal
          </label>
        </div>

        <StateMessage
          v-if="status === 'error'"
          variant="error"
          title="We couldn't load the people in this workspace"
          :description="error?.message"
          retryable
          @retry="reload"
        />

        <ul v-else-if="isLoading" role="list" class="people__list" aria-label="Loading people">
          <li v-for="n in 5" :key="n" class="person">
            <span class="skeleton" style="width: 36px; height: 36px; border-radius: 50%" />
            <span class="skeleton" style="width: 60%; height: 14px" />
          </li>
        </ul>

        <StateMessage
          v-else-if="accounts.length === 0"
          :icon="filters.status === 'removed' ? 'trash' : 'user'"
          :title="emptyState.title"
          :description="emptyState.description"
          class="people__empty"
        >
          <button v-if="hasFilters" type="button" class="btn btn--secondary btn--sm" @click="setFilters({ q: '', role: '', eligibleOnly: false })">
            Clear filters
          </button>
        </StateMessage>

        <ul v-else role="list" class="people__list">
          <li
            v-for="account in accounts"
            :key="account.id"
            class="person"
            :class="{ 'is-inactive': !account.active }"
          >
            <div class="person__identity">
              <BaseAvatar :user="account" :size="36" decorative />
              <div class="person__text">
                <p class="person__name">
                  {{ account.name }}
                  <BaseBadge v-if="isSelf(account)" tone="blue">You</BaseBadge>
                  <BaseBadge v-if="account.removedAt" tone="neutral">Removed</BaseBadge>
                  <BaseBadge v-else-if="!account.active" tone="neutral">Deactivated</BaseBadge>
                </p>
                <p class="person__email" :title="account.email">{{ account.email }}</p>
                <p v-if="account.title" class="person__title" :title="account.title">{{ account.title }}</p>
                <p
                  v-if="lifecycleOf(account).message"
                  :id="`lifecycle-${account.id}`"
                  class="person__lifecycle"
                  :class="`is-${lifecycleOf(account).state}`"
                >
                  <AppIcon v-if="lifecycleOf(account).state === 'eligible'" name="alert" :size="14" />
                  {{ lifecycleOf(account).message }}
                </p>
              </div>
            </div>

            <div class="person__role">
              <label v-if="!account.removedAt && canEditAccounts">
                <span class="visually-hidden">Role of {{ account.name }}</span>
                <select
                  class="form-control"
                  :value="account.role"
                  :disabled="busyIds.has(account.id)"
                  @change="changeRole(account, $event)"
                >
                  <option v-for="role in ROLES" :key="role.key" :value="role.key">{{ role.label }}</option>
                </select>
              </label>
              <BaseBadge v-else :tone="getRoleMeta(account.role).tone">{{ getRoleMeta(account.role).label }}</BaseBadge>
            </div>

            <div class="person__actions">
              <template v-if="account.removedAt">
                <button
                  v-if="canRestore"
                  type="button"
                  class="btn btn--secondary btn--sm"
                  :disabled="busyIds.has(account.id)"
                  @click="restoreAccount(account)"
                >
                  Restore
                </button>
              </template>
              <template v-else>
                <button
                  v-if="canEditAccounts"
                  type="button"
                  class="btn btn--secondary btn--sm"
                  :disabled="busyIds.has(account.id)"
                  @click="openReset(account)"
                >
                  Reset password
                </button>
                <button
                  v-if="canDeactivate"
                  type="button"
                  class="btn btn--sm"
                  :class="account.active ? 'btn--ghost person__danger' : 'btn--secondary'"
                  :disabled="busyIds.has(account.id) || isSelf(account)"
                  :title="isSelf(account) ? 'You can’t deactivate your own account.' : undefined"
                  @click="toggleActive(account)"
                >
                  {{ account.active ? 'Deactivate' : 'Reactivate' }}
                </button>
                <button
                  v-if="!account.active && canRemove"
                  type="button"
                  class="btn btn--ghost btn--sm person__danger"
                  :disabled="busyIds.has(account.id) || !account.eligibleForRemoval"
                  :aria-describedby="`lifecycle-${account.id}`"
                  @click="removeAccount(account)"
                >
                  Remove
                </button>
              </template>
              <button
                type="button"
                class="icon-btn person__history"
                :aria-label="`History of ${account.name}`"
                title="History"
                @click="openHistory(account)"
              >
                <AppIcon name="clock" :size="16" />
              </button>
            </div>
          </li>
        </ul>

        <nav v-if="pageInfo && status === 'success'" class="people__pages" aria-label="Pages">
          <p class="people__page-info" aria-live="polite">
            {{ pageInfo.first }}–{{ pageInfo.last }} of {{ pageInfo.total }}
          </p>
          <div v-if="pageInfo.totalPages > 1" class="people__page-buttons">
            <button
              type="button"
              class="btn btn--secondary btn--sm"
              :disabled="pageInfo.page === 0"
              @click="setFilters({ page: pageInfo.page - 1 })"
            >
              Previous
            </button>
            <span class="people__page-number">Page {{ pageInfo.page + 1 }} of {{ pageInfo.totalPages }}</span>
            <button
              type="button"
              class="btn btn--secondary btn--sm"
              :disabled="pageInfo.page >= pageInfo.totalPages - 1"
              @click="setFilters({ page: pageInfo.page + 1 })"
            >
              Next
            </button>
          </div>
        </nav>
      </section>

      <aside class="roles-help" aria-labelledby="roles-help-title">
        <h2 id="roles-help-title" class="roles-help__title">What each role can do</h2>
        <dl class="roles-help__list">
          <div v-for="role in ROLES" :key="role.key">
            <dt><BaseBadge :tone="role.tone">{{ role.label }}</BaseBadge></dt>
            <dd>{{ role.description }}</dd>
          </div>
        </dl>
        <p class="roles-help__note">
          There must always be at least one active admin. Changes apply right away, even to people who are signed in.
        </p>
        <h3 class="roles-help__subtitle">Removing accounts</h3>
        <p class="roles-help__text">
          An account can be removed once it has been deactivated for {{ REMOVAL_AFTER_DAYS }} days. Removed accounts
          disappear from team lists but keep their tasks, comments and history, and can be restored. Nothing is
          removed automatically.
        </p>
      </aside>
    </div>

    <AccountFormDialog
      :open="accountDialog.open"
      :existing-accounts="workspace.users"
      :submit="createAccount"
      @close="accountDialog.open = false"
    />
    <ResetPasswordDialog
      :open="resetDialog.open"
      :account="resetDialog.account"
      :submit="resetPassword"
      @close="resetDialog.open = false"
    />
    <AccountHistoryDialog
      :open="historyDialog.open"
      :account="historyDialog.account"
      :users-by-id="workspace.usersById"
      @close="historyDialog.open = false"
    />
  </div>
</template>

<style scoped>
/*
 * Sized by the space the page actually has (container queries), not the window:
 * the sidebar and the roles panel take part of the width.
 */
.team-page {
  container-type: inline-size;
}

.team-page__sections {
  display: flex;
  gap: var(--space-1);
  margin-bottom: var(--space-4);
  border-bottom: 1px solid var(--color-border);
}

.team-page__section {
  margin-bottom: -1px;
  padding: var(--space-2) var(--space-3);
  border-bottom: 2px solid transparent;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.team-page__section:hover {
  color: var(--color-text);
}

.team-page__section[aria-current='page'] {
  border-bottom-color: var(--color-primary-600);
  color: var(--color-text);
}

.team-page__layout {
  display: grid;
  gap: var(--space-6);
  align-items: start;
}

/* The roles panel goes beside the list only when the list still gets a full-width row. */
@container (min-width: 1040px) {
  .team-page__layout {
    grid-template-columns: minmax(0, 1fr) 280px;
  }
}

.people {
  container-type: inline-size;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

/* ---------- Tabs ---------- */
.people__tabs {
  display: flex;
  gap: var(--space-1);
  overflow-x: auto;
  padding: var(--space-2) var(--space-3) 0;
  border-bottom: 1px solid var(--color-border);
}

.people__tab {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 40px;
  padding: 0 var(--space-3);
  border-bottom: 2px solid transparent;
  color: var(--color-text-secondary);
  font-weight: var(--weight-medium);
  text-decoration: none;
  white-space: nowrap;
}

.people__tab:hover {
  color: var(--color-text);
}

.people__tab:focus-visible {
  outline: 2px solid var(--color-focus-ring);
  outline-offset: -2px;
}

.people__tab.is-current {
  border-bottom-color: var(--color-primary-600);
  color: var(--color-primary-600);
}

.people__tab-count {
  min-width: 22px;
  padding: 0 6px;
  border-radius: var(--radius-full);
  background: var(--color-bg-subtle);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
  text-align: center;
}

/* ---------- Filters ---------- */
.people__filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-5);
  border-bottom: 1px solid var(--color-gray-100);
}

.people__search {
  position: relative;
  flex: 1 1 220px;
}

.people__search-icon {
  position: absolute;
  top: 50%;
  left: 12px;
  color: var(--color-text-muted);
  transform: translateY(-50%);
  pointer-events: none;
}

.people__search .form-control {
  padding-left: 36px;
}

.people__role-filter {
  flex: 0 1 11rem;
}

.people__role-filter .form-control {
  width: 100%;
}

.people__eligible {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  min-height: 36px;
  font-size: var(--text-sm);
}

.people__empty {
  padding: var(--space-8) var(--space-4);
}

.people__list {
  margin: 0;
}

/*
 * Narrow list: the person on its own line, role and actions below it.
 * Wide list (room for the name, email and every button): one line each.
 */
.person {
  display: grid;
  grid-template-columns: 9.5rem minmax(0, 1fr);
  grid-template-areas:
    'identity identity'
    'role actions';
  gap: var(--space-3);
  align-items: center;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--color-gray-100);
}

.person:last-child {
  border-bottom: 0;
}

/* Phones: no room for the role and the buttons side by side, so each gets a row. */
@container (max-width: 419.98px) {
  .person {
    grid-template-columns: minmax(0, 1fr);
    grid-template-areas:
      'identity'
      'role'
      'actions';
  }

  .person__role {
    max-width: 12rem;
  }

  /* All three tabs fit on a phone. */
  .people__tabs {
    gap: 0;
    padding-inline: var(--space-1);
  }

  .people__tab {
    gap: var(--space-1);
    padding: 0 var(--space-2);
  }
}

@container (min-width: 800px) {
  .person {
    grid-template-columns: minmax(0, 1fr) 9.5rem auto;
    grid-template-areas: 'identity role actions';
  }
}

.person__role {
  grid-area: role;
}

.person__role .form-control {
  width: 100%;
}

/* Deactivated and removed people look dimmed; their lifecycle note doesn't. */
.person.is-inactive .person__identity > :first-child,
.person.is-inactive :is(.person__name, .person__email, .person__title) {
  opacity: 0.7;
}

.person__identity {
  grid-area: identity;
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  min-width: 0;
}

.person__text {
  min-width: 0;
}

.person__name {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-text);
  font-weight: var(--weight-semibold);
}

.person__email,
.person__title {
  overflow: hidden;
  color: var(--color-text-muted);
  font-size: var(--text-sm);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.person__lifecycle {
  display: flex;
  align-items: flex-start;
  gap: var(--space-1);
  margin-top: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.person__lifecycle .app-icon {
  flex-shrink: 0;
  margin-top: 1px;
}

/* Eligible for removal: a highlighted note. */
.person__lifecycle.is-eligible {
  padding: var(--space-1) var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.person__actions {
  grid-area: actions;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.person__danger {
  color: var(--tone-red-fg);
}

.person__danger:hover:not(:disabled) {
  background: var(--tone-red-bg);
}

/* ---------- Pages ---------- */
.people__pages {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-5);
  border-top: 1px solid var(--color-border);
}

.people__page-info,
.people__page-number {
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.people__page-buttons {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

/* ---------- Roles help ---------- */
.roles-help {
  padding: var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.roles-help__title {
  margin-bottom: var(--space-3);
  font-size: var(--text-md);
}

.roles-help__list {
  display: grid;
  gap: var(--space-3);
  margin: 0;
}

.roles-help__list dd {
  margin: var(--space-1) 0 0;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.roles-help__note {
  margin-top: var(--space-4);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.roles-help__subtitle {
  margin-top: var(--space-4);
  font-size: var(--text-sm);
}

.roles-help__text {
  margin-top: var(--space-1);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}
</style>
