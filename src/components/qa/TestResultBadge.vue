<script setup>
import { computed } from 'vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import { getResultMeta } from '@/constants/qaMeta.js'

const props = defineProps({
  /** passed | failed | blocked | not_run */
  status: { type: String, required: true },
})

const meta = computed(() => getResultMeta(props.status))
</script>

<template>
  <BaseBadge :tone="meta.tone" :icon="meta.icon">{{ meta.label }}</BaseBadge>
</template>
