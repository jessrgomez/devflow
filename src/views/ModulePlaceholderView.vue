<script setup>
/*
 * Shown for modules that are on the roadmap but not built yet,
 * so navigation works and nobody mistakes a mock-up for a feature.
 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import { formatPhase, getModule } from '@/constants/modules.js'

const route = useRoute()
const appModule = computed(() => getModule(route.meta.moduleName))
</script>

<template>
  <section v-if="appModule" class="placeholder" aria-labelledby="placeholder-title">
    <span class="placeholder__icon">
      <AppIcon :name="appModule.icon" :size="26" />
    </span>
    <BaseBadge :tone="appModule.phase ? 'blue' : 'neutral'" class="placeholder__phase">
      Planned · {{ formatPhase(appModule.phase) }}
    </BaseBadge>
    <h1 id="placeholder-title" class="placeholder__title">{{ appModule.label }}</h1>
    <p class="placeholder__summary">{{ appModule.summary }}</p>

    <div v-if="appModule.planned?.length" class="placeholder__planned">
      <h2 class="placeholder__planned-title">What this module will include</h2>
      <ul role="list" class="placeholder__list">
        <li v-for="item in appModule.planned" :key="item">
          <AppIcon name="check" :size="16" />
          {{ item }}
        </li>
      </ul>
    </div>

    <RouterLink to="/" class="btn btn--secondary">
      <AppIcon name="dashboard" :size="16" />
      Back to dashboard
    </RouterLink>
  </section>
</template>

<style scoped>
.placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  max-width: 560px;
  margin: var(--space-8) auto;
  padding: var(--space-10) var(--space-6);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
  text-align: center;
}

.placeholder__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 56px;
  height: 56px;
  margin-bottom: var(--space-4);
  border-radius: var(--radius-lg);
  background: var(--color-primary-50);
  color: var(--color-primary-600);
}

.placeholder__title {
  margin-top: var(--space-3);
  font-size: var(--text-2xl);
  font-weight: var(--weight-bold);
}

.placeholder__summary {
  max-width: 44ch;
  margin-top: var(--space-2);
  color: var(--color-text-secondary);
}

.placeholder__planned {
  width: 100%;
  margin: var(--space-6) 0;
  padding: var(--space-4) var(--space-5);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  text-align: left;
}

.placeholder__planned-title {
  margin-bottom: var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.placeholder__list {
  display: grid;
  gap: var(--space-2);
  margin: 0;
}

.placeholder__list li {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--color-gray-700);
}

.placeholder__list :deep(.app-icon) {
  color: var(--color-teal-700);
}

@media (max-width: 479px) {
  .placeholder {
    margin: var(--space-2) 0;
    padding: var(--space-8) var(--space-4);
  }
}
</style>
