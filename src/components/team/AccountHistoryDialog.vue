<script setup>
/*
 * An account's audit log (newest first): who created it, changed its role,
 * deactivated, reactivated, reset its password, removed or restored it, and when.
 */
import { ref, watch } from 'vue'
import BaseDialog from '@/components/base/BaseDialog.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import { fetchAccountHistory } from '@/services/accountService.js'
import { formatDateTime, formatRelativeTime } from '@/utils/dates.js'

const props = defineProps({
  open: { type: Boolean, default: false },
  account: { type: Object, default: null },
  usersById: { type: Object, default: () => ({}) },
})

const emit = defineEmits(['close'])

/** 'loading' | 'success' | 'error' */
const status = ref('loading')
const entries = ref([])
const total = ref(0)
const error = ref('')
let requestId = 0

async function load() {
  const current = ++requestId
  status.value = 'loading'
  try {
    const page = await fetchAccountHistory(props.account.id)
    if (current !== requestId) return
    entries.value = page.items
    total.value = page.totalItems
    status.value = 'success'
  } catch (err) {
    if (current !== requestId) return
    error.value = err.message
    status.value = 'error'
  }
}

watch(
  () => [props.open, props.account?.id],
  ([open]) => {
    if (open && props.account) load()
  },
  { immediate: true },
)

const actorName = (entry) => (entry.actorId ? (props.usersById[entry.actorId]?.name ?? 'Someone') : 'System')
</script>

<template>
  <BaseDialog :open="open" :title="account ? `History of ${account.name}` : 'History'" @close="emit('close')">
    <ul v-if="status === 'loading'" role="list" class="history" aria-label="Loading history">
      <li v-for="n in 4" :key="n" class="history__item">
        <span class="skeleton" style="width: 70%; height: 14px" />
        <span class="skeleton" style="width: 40%; height: 12px" />
      </li>
    </ul>
    <StateMessage
      v-else-if="status === 'error'"
      variant="error"
      compact
      title="Couldn't load the history"
      :description="error"
      retryable
      @retry="load"
    />
    <StateMessage
      v-else-if="entries.length === 0"
      compact
      icon="clock"
      title="Nothing recorded yet"
      description="Changes to this account are recorded from now on."
    />
    <template v-else>
      <ol role="list" class="history">
        <li v-for="entry in entries" :key="entry.id" class="history__item">
          <p class="history__summary">{{ entry.summary }}</p>
          <p class="history__meta">
            {{ actorName(entry) }} ·
            <time :datetime="entry.createdAt" :title="formatDateTime(entry.createdAt)">
              {{ formatRelativeTime(entry.createdAt) }}
            </time>
          </p>
        </li>
      </ol>
      <p v-if="total > entries.length" class="history__more">
        Showing the latest {{ entries.length }} of {{ total }} changes.
      </p>
    </template>

    <template #footer>
      <button type="button" class="btn btn--secondary" @click="emit('close')">Close</button>
    </template>
  </BaseDialog>
</template>

<style scoped>
.history {
  display: grid;
  gap: var(--space-4);
}

.history__item {
  display: grid;
  gap: var(--space-1);
  padding-left: var(--space-3);
  border-left: 2px solid var(--color-border);
}

.history__summary {
  font-weight: var(--weight-medium);
}

.history__meta,
.history__more {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.history__more {
  margin-top: var(--space-4);
}
</style>
