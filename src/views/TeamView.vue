<script setup>
/*
 * Team & roles (admins only; the router and the API both check). Lists
 * everyone with an account from the real API: add people, change roles,
 * deactivate, reset passwords.
 */
import { computed, reactive, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import PageHeader from '@/components/base/PageHeader.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import AccountFormDialog from '@/components/team/AccountFormDialog.vue'
import ResetPasswordDialog from '@/components/team/ResetPasswordDialog.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { ROLES, getRoleMeta } from '@/constants/roles.js'
import * as accountService from '@/services/accountService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useToastStore } from '@/stores/toastStore.js'

const auth = useAuthStore()
const toast = useToastStore()

const { data, status, error, reload, refresh } = useAsyncData('accounts', () => accountService.fetchAccounts())
const accounts = computed(() => data.value ?? [])
const isLoading = computed(() => status.value === 'idle' || status.value === 'loading')
const activeCount = computed(() => accounts.value.filter((account) => account.active).length)

/** Account IDs with a change in flight, so their controls are disabled meanwhile. */
const busyIds = ref(new Set())

/** Adds or replaces an account, keeping the list in name order. */
function putAccount(saved) {
  const others = accounts.value.filter((account) => account.id !== saved.id)
  data.value = [...others, saved].sort((a, b) => a.name.localeCompare(b.name))
}

// Another admin's changes (or this admin's, from another tab) appear right away.
useLiveEvents((event) => {
  if (event.type === 'user.saved' && status.value === 'success') putAccount(event.data)
  else if (event.type === 'resync') refresh()
})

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

async function changeRole(account, event) {
  const role = event.target.value
  const roleLabel = getRoleMeta(role).label.toLowerCase()
  if (isSelf(account) && role !== 'admin') {
    const ok = window.confirm(`Make yourself a ${roleLabel}? You'll no longer be able to manage people and roles.`)
    if (!ok) {
      event.target.value = account.role
      return
    }
  }
  try {
    const saved = await runFor(account, () => accountService.updateAccount(account.id, { role }))
    putAccount(saved)
    toast.success(`${saved.name} is now ${role === 'admin' ? 'an' : 'a'} ${roleLabel}.`)
    // New permissions for yourself; AppLayout leaves this page if you're no longer an admin.
    if (isSelf(saved)) await auth.refreshSession()
  } catch (err) {
    event.target.value = account.role // the select shows the role that's actually saved
    toast.error(`Couldn't change ${account.name}'s role. ${err.message}`)
  }
}

async function toggleActive(account) {
  const activate = !account.active
  if (!activate) {
    const ok = window.confirm(
      `Deactivate ${account.name}? They'll be signed out right away and can't sign in until you reactivate them. ` +
        'Their tasks and messages stay.',
    )
    if (!ok) return
  }
  try {
    const saved = await runFor(account, () => accountService.updateAccount(account.id, { active: activate }))
    putAccount(saved)
    toast.success(activate ? `${saved.name} can sign in again.` : `${saved.name} is deactivated and signed out.`)
  } catch (err) {
    toast.error(`Couldn't ${activate ? 'reactivate' : 'deactivate'} ${account.name}. ${err.message}`)
  }
}

// ---------- Dialogs ----------
const accountDialog = reactive({ open: false })
const resetDialog = reactive({ open: false, account: null })

async function createAccount(input) {
  const created = await accountService.createAccount(input)
  putAccount(created)
  toast.success(`Added ${created.name}. Share their temporary password with them privately.`)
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
</script>

<template>
  <div class="team-page">
    <PageHeader title="Team & roles">
      <template #subtitle>
        <template v-if="!isLoading && status === 'success'">
          {{ activeCount }} of {{ accounts.length }} people can sign in.
        </template>
        <template v-else>Who can sign in to this workspace, and what they can do.</template>
      </template>
      <template #actions>
        <button type="button" class="btn btn--primary" :disabled="isLoading || status === 'error'" @click="accountDialog.open = true">
          <AppIcon name="plus" :size="16" />
          Add person
        </button>
      </template>
    </PageHeader>

    <div class="team-page__layout">
      <section class="people" aria-labelledby="people-title">
        <h2 id="people-title" class="visually-hidden">People</h2>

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
          icon="user"
          title="No one here yet"
          description="Add the first person to the workspace."
        />

        <ul v-else role="list" class="people__list">
          <li v-for="account in accounts" :key="account.id" class="person" :class="{ 'is-inactive': !account.active }">
            <div class="person__identity">
              <BaseAvatar :user="account" :size="36" decorative />
              <div class="person__text">
                <p class="person__name">
                  {{ account.name }}
                  <BaseBadge v-if="isSelf(account)" tone="blue">You</BaseBadge>
                  <BaseBadge v-if="!account.active" tone="neutral">Deactivated</BaseBadge>
                </p>
                <p class="person__email">{{ account.email }}</p>
                <p v-if="account.title" class="person__title">{{ account.title }}</p>
              </div>
            </div>

            <label class="person__role">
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

            <div class="person__actions">
              <button
                type="button"
                class="btn btn--secondary btn--sm"
                :disabled="busyIds.has(account.id)"
                @click="openReset(account)"
              >
                Reset password
              </button>
              <button
                type="button"
                class="btn btn--sm"
                :class="account.active ? 'btn--ghost person__deactivate' : 'btn--secondary'"
                :disabled="busyIds.has(account.id) || isSelf(account)"
                :title="isSelf(account) ? 'You can’t deactivate your own account.' : undefined"
                @click="toggleActive(account)"
              >
                {{ account.active ? 'Deactivate' : 'Reactivate' }}
              </button>
            </div>
          </li>
        </ul>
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
      </aside>
    </div>

    <AccountFormDialog
      :open="accountDialog.open"
      :existing-accounts="accounts"
      :submit="createAccount"
      @close="accountDialog.open = false"
    />
    <ResetPasswordDialog
      :open="resetDialog.open"
      :account="resetDialog.account"
      :submit="resetPassword"
      @close="resetDialog.open = false"
    />
  </div>
</template>

<style scoped>
.team-page__layout {
  display: grid;
  gap: var(--space-6);
  align-items: start;
}

@media (min-width: 1100px) {
  .team-page__layout {
    grid-template-columns: minmax(0, 1fr) 300px;
  }
}

.people {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.people__list {
  margin: 0;
}

/* Name | role | actions on wide screens; stacked on phones. */
.person {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-3);
  align-items: center;
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--color-gray-100);
}

.person:last-child {
  border-bottom: 0;
}

@media (min-width: 720px) {
  .person {
    grid-template-columns: minmax(0, 1fr) 150px auto;
  }
}

.person.is-inactive .person__identity {
  opacity: 0.65;
}

.person__identity {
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

.person__actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.person__deactivate {
  color: var(--tone-red-fg);
}

.person__deactivate:hover:not(:disabled) {
  background: var(--tone-red-bg);
}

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
</style>
