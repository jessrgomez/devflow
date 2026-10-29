<script setup>
/*
 * The app's confirmation dialog (see stores/confirmStore.js). AppLayout renders
 * it once. Focus starts on Cancel, so Enter never confirms a destructive action
 * by accident; Escape and the backdrop cancel.
 */
import BaseDialog from './BaseDialog.vue'
import { useConfirmStore } from '@/stores/confirmStore.js'

const confirm = useConfirmStore()
</script>

<template>
  <BaseDialog
    :open="Boolean(confirm.request)"
    :title="confirm.request?.title ?? ''"
    size="sm"
    @close="confirm.answer(false)"
  >
    <p v-if="confirm.request?.message" class="confirm__message">{{ confirm.request.message }}</p>

    <template #footer>
      <button type="button" class="btn btn--secondary" autofocus @click="confirm.answer(false)">
        {{ confirm.request?.cancelLabel }}
      </button>
      <button
        type="button"
        class="btn"
        :class="confirm.request?.tone === 'danger' ? 'confirm__danger' : 'btn--primary'"
        @click="confirm.answer(true)"
      >
        {{ confirm.request?.confirmLabel }}
      </button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.confirm__message {
  color: var(--color-text-secondary);
  line-height: 1.55;
}

.confirm__danger {
  border-color: var(--tone-red-fg);
  background: var(--tone-red-fg);
  color: var(--color-gray-0);
}

.confirm__danger:hover {
  border-color: #912018;
  background: #912018;
}

.confirm__danger:active {
  background: #7a1a14;
}
</style>
