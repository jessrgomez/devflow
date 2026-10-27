<script setup>
import AppIcon from '@/components/base/AppIcon.vue'

defineProps({
  label: { type: String, required: true },
  value: { type: [String, Number], default: '' },
  icon: { type: String, required: true },
  /** Icon tint: blue | violet | red | teal | amber */
  tone: { type: String, default: 'blue' },
  meta: { type: String, default: '' },
  /** Meta text color: neutral | success | warning | danger */
  metaTone: { type: String, default: 'neutral' },
  loading: { type: Boolean, default: false },
})
</script>

<template>
  <article class="stat-card" :aria-busy="loading">
    <div class="stat-card__top">
      <h2 class="stat-card__label">{{ label }}</h2>
      <span class="stat-card__icon" :class="`stat-card__icon--${tone}`">
        <AppIcon :name="icon" :size="18" />
      </span>
    </div>

    <template v-if="loading">
      <span class="skeleton stat-card__skeleton-value" />
      <span class="skeleton stat-card__skeleton-meta" />
    </template>
    <template v-else>
      <p class="stat-card__value">{{ value }}</p>
      <p class="stat-card__meta" :class="`stat-card__meta--${metaTone}`">{{ meta }}</p>
    </template>
  </article>
</template>

<style scoped>
.stat-card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  padding: var(--space-4) var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.stat-card__top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.stat-card__label {
  padding-top: 2px;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
}

.stat-card__icon {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: var(--radius-md);
}

.stat-card__icon--blue {
  background: var(--tone-blue-bg);
  color: var(--color-primary-600);
}
.stat-card__icon--violet {
  background: var(--tone-violet-bg);
  color: var(--tone-violet-fg);
}
.stat-card__icon--red {
  background: var(--tone-red-bg);
  color: var(--tone-red-fg);
}
.stat-card__icon--teal {
  background: var(--tone-teal-bg);
  color: var(--tone-teal-fg);
}
.stat-card__icon--amber {
  background: var(--tone-amber-bg);
  color: var(--tone-amber-fg);
}

.stat-card__value {
  margin-top: var(--space-1);
  color: var(--color-text);
  font-size: var(--text-3xl);
  font-weight: var(--weight-bold);
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.02em;
  line-height: 1.15;
}

.stat-card__meta {
  margin-top: var(--space-1);
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.stat-card__meta--success {
  color: var(--tone-teal-fg);
}
.stat-card__meta--warning {
  color: var(--tone-amber-fg);
}
.stat-card__meta--danger {
  color: var(--tone-red-fg);
}

@media (max-width: 479px) {
  .stat-card {
    padding: var(--space-3) var(--space-4);
  }

  .stat-card__icon {
    width: 30px;
    height: 30px;
  }

  .stat-card__value {
    font-size: var(--text-2xl);
  }

  .stat-card__meta {
    font-size: var(--text-xs);
  }
}

.stat-card__skeleton-value {
  width: 64px;
  height: 30px;
  margin-top: var(--space-2);
}

.stat-card__skeleton-meta {
  width: 70%;
  height: 14px;
  margin-top: var(--space-2);
}
</style>
