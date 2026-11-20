<script setup>
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import ChangePasswordDialog from './ChangePasswordDialog.vue'
import { useDismissable } from '@/composables/useDismissable.js'
import { countPendingChanges } from '@/composables/useLocalTasks.js'
import { getRoleMeta } from '@/constants/roles.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useConfirmStore } from '@/stores/confirmStore.js'
import { useSyncStore } from '@/stores/syncStore.js'
import { useToastStore } from '@/stores/toastStore.js'

const auth = useAuthStore()
const toast = useToastStore()
const user = computed(() => auth.user)
const role = computed(() => getRoleMeta(auth.user?.role))

const isOpen = ref(false)
const rootRef = ref(null)
const triggerRef = ref(null)
useDismissable(rootRef, isOpen, { returnFocusTo: triggerRef })

const passwordDialogOpen = ref(false)
const signingOut = ref(false)

function close() {
  isOpen.value = false
}

function openPasswordDialog() {
  close()
  passwordDialogOpen.value = true
}

// Android app: signing out deletes everything kept on the phone, changes not sent yet included.
const confirm = useConfirmStore()
async function confirmLosingChanges() {
  const count = await countPendingChanges(auth.user?.id)
  if (count === 0) return true
  if (count === null) {
    // The phone couldn't tell: there may be changes, and signing out would delete them.
    return confirm.ask({
      title: 'Sign out and delete what’s on this phone?',
      message: 'DevFlow couldn’t check for changes saved on this phone that haven’t been sent yet. Signing out deletes them.',
      confirmLabel: 'Sign out and delete',
      cancelLabel: 'Stay signed in',
      tone: 'danger',
    })
  }
  const changes = count === 1 ? '1 change' : `${count} changes`
  return confirm.ask({
    title: `Sign out and delete ${changes}?`,
    message:
      count === 1
        ? 'You have 1 change saved on this phone that hasn’t been sent to the server yet. Signing out deletes it.'
        : `You have ${changes} saved on this phone that haven’t been sent to the server yet. Signing out deletes them.`,
    confirmLabel: 'Sign out and delete',
    cancelLabel: 'Stay signed in',
    tone: 'danger',
  })
}

const sync = useSyncStore()
async function signOut() {
  // Online, what can be sent goes first (Step 8); only what's left is lost by signing out.
  signingOut.value = true
  await sync.sync({ manual: true })
  signingOut.value = false
  if (!(await confirmLosingChanges())) return
  signingOut.value = true
  try {
    await auth.signOut() // reloads the app on the sign-in page
  } catch (err) {
    signingOut.value = false
    toast.error(`Couldn't sign out. ${err.message}`)
  }
}
</script>

<template>
  <div ref="rootRef" class="user-menu">
    <span v-if="!user" class="skeleton user-menu__skeleton" aria-label="Loading account" />

    <button
      v-else
      ref="triggerRef"
      type="button"
      class="user-menu__trigger"
      aria-haspopup="true"
      aria-controls="user-menu-panel"
      :aria-expanded="isOpen"
      @click="isOpen = !isOpen"
    >
      <span class="visually-hidden">Account menu:</span>
      <BaseAvatar :user="user" :size="32" />
      <span class="user-menu__text" aria-hidden="true">
        <span class="user-menu__name">{{ user.name }}</span>
        <span class="user-menu__role">{{ user.title }}</span>
      </span>
      <AppIcon name="chevron-down" :size="16" class="user-menu__chevron" />
    </button>

    <div v-if="isOpen" id="user-menu-panel" class="menu-panel user-menu__panel">
      <div class="user-menu__header">
        <BaseAvatar :user="user" :size="40" />
        <div class="user-menu__identity">
          <p class="user-menu__name">{{ user.name }}</p>
          <p class="user-menu__email">{{ user.email }}</p>
          <BaseBadge :tone="role.tone" class="user-menu__badge">{{ role.label }}</BaseBadge>
        </div>
      </div>

      <hr class="menu-divider" />

      <button type="button" class="menu-item" @click="openPasswordDialog">
        <AppIcon name="settings" :size="16" />
        Change password
      </button>
      <RouterLink v-if="auth.canOpenModule('team')" to="/team" class="menu-item" @click="close">
        <AppIcon name="shield" :size="16" />
        Team &amp; roles
      </RouterLink>

      <hr class="menu-divider" />

      <button type="button" class="menu-item" :disabled="signingOut" @click="signOut">
        <AppIcon name="logout" :size="16" />
        {{ signingOut ? 'Signing out…' : 'Sign out' }}
      </button>
    </div>

    <ChangePasswordDialog :open="passwordDialogOpen" @close="passwordDialogOpen = false" />
  </div>
</template>

<style scoped>
.user-menu {
  position: relative;
}

.user-menu__skeleton {
  width: 32px;
  height: 32px;
  border-radius: 50%;
}

.user-menu__trigger {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 3px;
  border: 1px solid transparent;
  border-radius: var(--radius-full);
  background: transparent;
  text-align: left;
}

.user-menu__trigger:hover,
.user-menu__trigger[aria-expanded='true'] {
  border-color: var(--color-border);
  background: var(--color-bg-subtle);
}

.user-menu__text {
  display: none;
  flex-direction: column;
  line-height: 1.2;
}

.user-menu__name {
  color: var(--color-text);
  font-size: var(--text-sm);
  font-weight: var(--weight-semibold);
}

.user-menu__role {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.user-menu__chevron {
  display: none;
  margin-right: var(--space-1);
  color: var(--color-text-muted);
}

.user-menu__panel {
  right: 0;
  width: 272px;
}

.user-menu__header {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2) var(--space-3);
}

.user-menu__identity {
  min-width: 0;
}

.user-menu__email {
  overflow: hidden;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-menu__badge {
  margin-top: var(--space-1);
}

@media (min-width: 1100px) {
  .user-menu__trigger {
    padding-right: var(--space-2);
    border-radius: var(--radius-md);
  }

  .user-menu__text {
    display: flex;
  }

  .user-menu__chevron {
    display: block;
  }
}
</style>
