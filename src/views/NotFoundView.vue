<script setup>
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
</script>

<template>
  <div class="not-found">
    <h1 class="visually-hidden">Page not found</h1>
    <StateMessage
      variant="info"
      icon="search"
      title="We couldn't find that page"
      description="The link may be outdated, or the page may have moved."
    >
      <RouterLink to="/" class="btn btn--primary btn--sm">
        <AppIcon name="dashboard" :size="14" />
        Go to dashboard
      </RouterLink>
    </StateMessage>
  </div>
</template>

<style scoped>
.not-found {
  max-width: 560px;
  margin: var(--space-8) auto;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}
</style>
