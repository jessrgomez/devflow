<script setup>
/*
 * The checklist before shipping: tasks done, no open bugs, tests passing,
 * deployed for testing (staging or UAT). Each line says what's left, not just a red mark.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import BasePanel from '@/components/base/BasePanel.vue'

defineProps({
  /** releaseReadiness(): { items: [{ key, label, state, detail }], ready } */
  readiness: { type: Object, required: true },
  released: { type: Boolean, default: false },
})

const STATE_ICONS = {
  ok: { icon: 'check-circle', label: 'Done' },
  problem: { icon: 'alert', label: 'Needs attention' },
  none: { icon: 'circle-dashed', label: 'Nothing to check' },
}
</script>

<template>
  <BasePanel title="Readiness" :subtitle="released ? 'How the release looked when it shipped' : 'What has to be true before shipping'">
    <p class="readiness__summary" :class="readiness.ready ? 'is-ready' : 'is-blocked'" role="status">
      <AppIcon :name="readiness.ready ? 'check-circle' : 'alert'" :size="18" />
      {{ readiness.ready ? 'Ready to ship.' : 'Not ready yet.' }}
    </p>
    <ul role="list" class="readiness__list">
      <li v-for="item in readiness.items" :key="item.key" class="readiness__item" :class="`is-${item.state}`">
        <span class="readiness__icon">
          <AppIcon :name="STATE_ICONS[item.state].icon" :size="16" />
          <span class="visually-hidden">{{ STATE_ICONS[item.state].label }}:</span>
        </span>
        <span>
          <span class="readiness__label">{{ item.label }}</span>
          <span class="readiness__detail">{{ item.detail }}</span>
        </span>
      </li>
    </ul>
  </BasePanel>
</template>

<style scoped>
.readiness__summary {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  margin-bottom: var(--space-3);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-md);
  font-weight: var(--weight-semibold);
}

.readiness__summary.is-ready {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}

.readiness__summary.is-blocked {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.readiness__list {
  display: grid;
  gap: var(--space-3);
}

.readiness__item {
  display: grid;
  grid-template-columns: 20px 1fr;
  gap: var(--space-2);
}

.readiness__icon {
  padding-top: 2px;
}

.is-ok .readiness__icon {
  color: var(--tone-teal-fg);
}

.is-problem .readiness__icon {
  color: var(--tone-amber-fg);
}

.is-none .readiness__icon {
  color: var(--color-text-muted);
}

.readiness__label {
  display: block;
  font-weight: var(--weight-medium);
}

.readiness__detail {
  display: block;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}
</style>
