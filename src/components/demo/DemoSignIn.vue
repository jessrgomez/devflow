<script setup>
/*
 * DevFlow Demo only (LoginView): the demo's sign-in, and a button that signs in with it. Nothing is
 * sent anywhere: the demo answers on the phone (src/demo/mockServer.js).
 */
import AppIcon from '@/components/base/AppIcon.vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import { DEMO_EMAIL, DEMO_MESSAGES, DEMO_PASSWORD } from '@/demo/demoMode.js'

defineProps({ disabled: { type: Boolean, default: false } })
const emit = defineEmits(['enter'])
</script>

<template>
  <section class="demo-sign-in" aria-labelledby="demo-sign-in-title">
    <h2 id="demo-sign-in-title" class="demo-sign-in__title">
      <BaseBadge tone="amber" dot>Demo Mode</BaseBadge>
    </h2>
    <p class="demo-sign-in__text">{{ DEMO_MESSAGES.temporary }} Sign in with the demo account, or tap Enter Demo.</p>
    <dl class="demo-sign-in__credentials">
      <div><dt>Email</dt><dd><code>{{ DEMO_EMAIL }}</code></dd></div>
      <div><dt>Password</dt><dd><code>{{ DEMO_PASSWORD }}</code></dd></div>
    </dl>
    <button
      type="button"
      class="btn btn--secondary demo-sign-in__enter"
      :disabled="disabled"
      @click="emit('enter', { email: DEMO_EMAIL, password: DEMO_PASSWORD })"
    >
      <AppIcon name="play" :size="16" />
      Enter Demo
    </button>
  </section>
</template>

<style scoped>
.demo-sign-in {
  display: grid;
  gap: var(--space-3);
  margin-top: var(--space-6);
  padding: var(--space-4);
  border: 1px dashed var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.demo-sign-in__title {
  margin: 0;
  font-size: var(--text-sm);
}

.demo-sign-in__text {
  margin: 0;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.demo-sign-in__credentials {
  display: grid;
  gap: var(--space-1);
  margin: 0;
  font-size: var(--text-sm);
}

.demo-sign-in__credentials div {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.demo-sign-in__credentials dt {
  min-width: 5.5rem;
  color: var(--color-text-muted);
}

.demo-sign-in__credentials dd {
  margin: 0;
  overflow-wrap: anywhere;
}

.demo-sign-in__enter {
  justify-self: start;
}
</style>
