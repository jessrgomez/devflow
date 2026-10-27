<script setup>
import { computed } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { getTypeMeta } from '@/constants/taskMeta.js'

const props = defineProps({
  type: { type: String, required: true },
  size: { type: Number, default: 16 },
})

const meta = computed(() => getTypeMeta(props.type))
</script>

<template>
  <span class="task-type" :style="{ color: meta.color }" :title="meta.label">
    <AppIcon :name="meta.icon" :size="size" />
    <span class="visually-hidden">{{ meta.label }}</span>
  </span>
</template>

<style scoped>
.task-type {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
}
</style>
