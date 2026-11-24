<script setup>
/* DevFlow Demo only (AppLayout): one short line saying changes stay in this demo, with a way to its settings. */
import AppIcon from '@/components/base/AppIcon.vue'
import { DEMO_MESSAGES } from '@/demo/demoMode.js'
</script>

<template>
  <div class="demo-banner" role="note">
    <AppIcon name="play" :size="12" />
    <p class="demo-banner__text">{{ DEMO_MESSAGES.banner }}</p>
    <RouterLink :to="{ name: 'settings', query: { section: 'demo' } }" class="demo-banner__link">Demo settings</RouterLink>
  </div>
</template>

<style scoped>
.demo-banner {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  margin: 0 0 var(--space-4);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
  font-size: var(--text-xs);
}

.demo-banner :deep(svg) {
  flex-shrink: 0;
  margin-top: 3px;
}

.demo-banner__text {
  flex: 1;
  min-width: 0;
  margin: 0;
}

.demo-banner__link {
  flex-shrink: 0;
  color: inherit;
  font-weight: var(--weight-semibold);
  white-space: nowrap;
}
</style>
