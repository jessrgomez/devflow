<script setup>
/*
 * One sidebar link. Active on its own page and pages below it
 * (/projects/WEB highlights Projects). Shows a tooltip only in the
 * tablet icon rail, where the label is hidden.
 */
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'

const props = defineProps({
  to: { type: String, required: true },
  label: { type: String, required: true },
  icon: { type: String, required: true },
  /** True when the sidebar is the collapsed icon rail. */
  compact: { type: Boolean, default: false },
})

const route = useRoute()
const isActive = computed(
  () => route.path === props.to || (props.to !== '/' && route.path.startsWith(`${props.to}/`)),
)
</script>

<template>
  <RouterLink v-slot="{ href, navigate }" :to="to" custom>
    <a
      :href="href"
      class="nav-link"
      :class="{ 'is-active': isActive }"
      :aria-current="isActive ? 'page' : undefined"
      :title="compact ? label : undefined"
      @click="navigate"
    >
      <AppIcon :name="icon" :size="18" />
      <span class="nav-link__label">{{ label }}</span>
    </a>
  </RouterLink>
</template>

<style scoped>
.nav-link {
  position: relative;
  display: flex;
  align-items: center;
  gap: var(--space-3);
  height: 40px;
  padding: 0 var(--space-3);
  border-radius: var(--radius-md);
  color: var(--sidebar-text);
  font-weight: var(--weight-medium);
  text-decoration: none;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.nav-link:hover {
  background: var(--sidebar-hover-bg);
  color: var(--sidebar-text-strong);
  text-decoration: none;
}

.nav-link:active {
  background: var(--sidebar-pressed-bg);
}

.nav-link:focus-visible {
  outline-color: var(--color-brand-teal);
  outline-offset: -2px;
}

/* Current page */
.nav-link.is-active {
  background: var(--sidebar-active-bg);
  color: var(--sidebar-text-strong);
}

.nav-link.is-active::before {
  content: '';
  position: absolute;
  top: 8px;
  bottom: 8px;
  left: calc(var(--space-3) * -1);
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--color-brand-teal);
}

.nav-link.is-active :deep(.app-icon) {
  color: var(--color-brand-teal);
}

.nav-link__label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* Tablet icon rail: keep the label for screen readers, hide it visually. */
@media (min-width: 768px) and (max-width: 1023.98px) {
  .nav-link {
    justify-content: center;
    padding: 0;
  }

  .nav-link__label {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip: rect(0, 0, 0, 0);
    white-space: nowrap;
  }
}
</style>
