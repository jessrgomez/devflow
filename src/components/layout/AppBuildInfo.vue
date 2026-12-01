<script setup>
/*
 * Settings > Profile in the Android apps built for an environment (DEV, UAT, production): which app,
 * environment and build this is, for bug reports. Not in the web app or the local build
 * (src/config/environment.js). No server address.
 */
import BasePanel from '@/components/base/BasePanel.vue'
import { ENVIRONMENT } from '@/config/environment.js'

const rows = [
  { label: 'Application', value: ENVIRONMENT.appName },
  { label: 'Environment', value: ENVIRONMENT.label || (ENVIRONMENT.name === 'prod' ? 'Production' : '') },
  { label: 'Version', value: ENVIRONMENT.version || 'not recorded' },
  { label: 'Build', value: ENVIRONMENT.commit || 'not recorded' },
]
</script>

<template>
  <BasePanel v-if="ENVIRONMENT.name" title="About this app" subtitle="Include this when you report a problem.">
    <dl class="build-info">
      <div v-for="row in rows" :key="row.label" class="build-info__row">
        <dt>{{ row.label }}</dt>
        <dd>{{ row.value }}</dd>
      </div>
    </dl>
  </BasePanel>
</template>

<style scoped>
.build-info {
  display: grid;
  gap: var(--space-2);
  margin: 0;
}

.build-info__row {
  display: grid;
  grid-template-columns: minmax(0, 8rem) minmax(0, 1fr);
  gap: var(--space-3);
}

.build-info dt {
  color: var(--color-text-muted);
}

.build-info dd {
  margin: 0;
  overflow-wrap: anywhere;
  font-weight: var(--weight-semibold);
}
</style>
