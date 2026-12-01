<script setup>
/*
 * "DEV" or "UAT" in the DevFlow DEV and UAT apps (src/config/environment.js), so nobody mistakes test
 * data for real work. Nothing in the web app, the local build, production or the demo (which has its
 * own banner). Information only: it keeps nothing apart.
 */
import BaseBadge from '@/components/base/BaseBadge.vue'
import { ENVIRONMENT } from '@/config/environment.js'

const tone = ENVIRONMENT.name === 'uat' ? 'amber' : 'violet'
</script>

<template>
  <BaseBadge
    v-if="ENVIRONMENT.label"
    :tone="tone"
    class="environment-badge"
    role="note"
    :aria-label="`Environment: ${ENVIRONMENT.label}`"
    :title="`${ENVIRONMENT.appName}: test data only`"
  >
    {{ ENVIRONMENT.label }}
  </BaseBadge>
</template>

<style scoped>
.environment-badge {
  flex-shrink: 0;
  letter-spacing: 0.04em;
}
</style>
