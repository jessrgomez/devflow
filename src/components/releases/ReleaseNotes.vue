<script setup>
/*
 * Release notes generated from the release's finished tasks (Markdown), with a
 * Copy button for the changelog, the GitHub release or the team chat.
 */
import { ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BasePanel from '@/components/base/BasePanel.vue'

const props = defineProps({
  notes: { type: String, required: true },
})

/** '' | 'copied' | 'failed' */
const copyState = ref('')
let resetTimer = null

async function copy() {
  clearTimeout(resetTimer)
  try {
    await navigator.clipboard.writeText(props.notes)
    copyState.value = 'copied'
  } catch {
    copyState.value = 'failed' // e.g. no clipboard permission: the text can still be selected
  }
  resetTimer = setTimeout(() => (copyState.value = ''), 3000)
}
</script>

<template>
  <BasePanel title="Release notes" subtitle="From the finished tasks, in Markdown">
    <template #actions>
      <button type="button" class="btn btn--secondary btn--sm" @click="copy">
        <AppIcon :name="copyState === 'copied' ? 'check' : 'copy'" :size="16" />
        {{ copyState === 'copied' ? 'Copied' : 'Copy' }}
      </button>
    </template>
    <p v-if="copyState === 'failed'" class="notes__hint" role="status">
      Couldn’t copy automatically. Select the text and copy it instead.
    </p>
    <span class="visually-hidden" role="status">{{ copyState === 'copied' ? 'Release notes copied.' : '' }}</span>
    <pre class="notes" tabindex="0" aria-label="Release notes in Markdown">{{ notes }}</pre>
  </BasePanel>
</template>

<style scoped>
.notes {
  max-height: 320px;
  margin: 0;
  overflow: auto;
  padding: var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  font-family: var(--font-mono);
  font-size: var(--text-sm);
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}

.notes:focus-visible {
  outline: 2px solid var(--color-focus-ring);
  outline-offset: 2px;
}

.notes__hint {
  margin-bottom: var(--space-2);
  color: var(--tone-amber-fg);
  font-size: var(--text-sm);
}
</style>
