<script setup>
/*
 * Card container with an optional header (title, subtitle, actions slot).
 * Used by every dashboard section so they share spacing and borders.
 */
defineProps({
  title: { type: String, default: '' },
  subtitle: { type: String, default: '' },
  /** Removes body padding, e.g. for edge-to-edge tables and lists. */
  flush: { type: Boolean, default: false },
  /** Heading level for the title, so pages keep a correct outline. */
  headingLevel: { type: Number, default: 2 },
})
</script>

<template>
  <section class="panel">
    <header v-if="title || $slots.actions" class="panel__header">
      <div class="panel__heading">
        <component :is="`h${headingLevel}`" class="panel__title">{{ title }}</component>
        <p v-if="subtitle" class="panel__subtitle">{{ subtitle }}</p>
      </div>
      <div v-if="$slots.actions" class="panel__actions">
        <slot name="actions" />
      </div>
    </header>
    <div class="panel__body" :class="{ 'panel__body--flush': flush }">
      <slot />
    </div>
    <footer v-if="$slots.footer" class="panel__footer">
      <slot name="footer" />
    </footer>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.panel__header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-4) var(--space-5);
  border-bottom: 1px solid var(--color-border);
}

.panel__heading {
  min-width: 0;
}

.panel__title {
  font-size: var(--text-md);
  font-weight: var(--weight-semibold);
  color: var(--color-text);
}

.panel__subtitle {
  margin-top: 2px;
  font-size: var(--text-sm);
  color: var(--color-text-muted);
}

.panel__actions {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  max-width: 100%;
}

.panel__body {
  flex: 1;
  padding: var(--space-5);
}

.panel__body--flush {
  padding: 0;
}

.panel__footer {
  padding: var(--space-3) var(--space-5);
  border-top: 1px solid var(--color-border);
}

@media (max-width: 479px) {
  .panel__header {
    padding: var(--space-4);
  }

  .panel__body:not(.panel__body--flush) {
    padding: var(--space-4);
  }

  .panel__footer {
    padding: var(--space-3) var(--space-4);
  }
}
</style>
