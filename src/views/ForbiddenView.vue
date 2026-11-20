<script setup>
/* Shown when someone opens a page their role doesn't allow (the router sends them here). */
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { getRoleMeta } from '@/constants/roles.js'
import { useAuthStore } from '@/stores/authStore.js'

const auth = useAuthStore()
const roleLabel = computed(() => getRoleMeta(auth.user?.role).label.toLowerCase())
</script>

<template>
  <div class="forbidden">
    <h1 class="visually-hidden">No access</h1>
    <StateMessage
      variant="info"
      icon="shield"
      title="You do not have permission to access this module."
      :description="`Your role (${roleLabel}) can't open it. If you need it, ask a workspace admin.`"
    >
      <RouterLink to="/" class="btn btn--primary btn--sm">
        <AppIcon name="dashboard" :size="14" />
        Go to dashboard
      </RouterLink>
    </StateMessage>
  </div>
</template>

<style scoped>
.forbidden {
  max-width: 560px;
  margin: var(--space-8) auto;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}
</style>
