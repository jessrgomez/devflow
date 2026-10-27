<script setup>
import { computed } from 'vue'
import BaseBadge from '@/components/base/BaseBadge.vue'
import { getStatusMeta } from '@/constants/taskMeta.js'

const props = defineProps({
  status: { type: String, required: true },
})

const meta = computed(() => getStatusMeta(props.status))
</script>

<template>
  <BaseBadge :tone="meta.tone" dot>{{ meta.label }}</BaseBadge>
</template>
