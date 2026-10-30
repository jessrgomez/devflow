<script setup>
/*
 * A bug's attached files, and adding more. `upload(files)` saves them and throws
 * on failure. The API checks the same rules (type, size, count) and serves every
 * file so it can't run as a page of this site.
 */
import { computed, ref } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import { BUG_ATTACHMENTS_MAX } from '@/utils/bugValidation.js'
import { formatDateTime } from '@/utils/dates.js'
import { formatFileSize, isImageEvidence } from '@/utils/evidence.js'
import { EVIDENCE_ACCEPT, EVIDENCE_MAX_ITEMS, checkEvidenceFile } from '@/utils/testResultValidation.js'

const props = defineProps({
  attachments: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  canAdd: { type: Boolean, default: false },
  /** Why files can't be added (closed bug, viewer...), shown instead of the button. */
  readOnlyReason: { type: String, default: '' },
  upload: { type: Function, required: true },
})

const fileInput = ref(null)
const uploading = ref(false)
const error = ref('')
const remaining = computed(() => BUG_ATTACHMENTS_MAX - props.attachments.length)

async function addFiles(event) {
  const files = [...event.target.files]
  event.target.value = ''
  error.value = ''
  if (files.length === 0) return
  if (files.length > Math.min(EVIDENCE_MAX_ITEMS, remaining.value)) {
    error.value =
      remaining.value < EVIDENCE_MAX_ITEMS
        ? `This bug can take ${remaining.value} more ${remaining.value === 1 ? 'file' : 'files'}.`
        : `Attach up to ${EVIDENCE_MAX_ITEMS} files at a time.`
    return
  }
  const problem = files.map(checkEvidenceFile).find(Boolean)
  if (problem) {
    error.value = problem
    return
  }
  uploading.value = true
  try {
    await props.upload(files)
  } catch (err) {
    error.value = Object.values(err?.errors ?? {})[0] ?? err?.message ?? 'The files couldn’t be attached.'
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <div class="attachments">
    <p v-if="attachments.length === 0" class="attachments__empty">No files attached yet.</p>
    <ul v-else role="list" class="attachments__list">
      <li v-for="file in attachments" :key="file.id" class="attachments__item">
        <a :href="file.url" target="_blank" rel="noopener" class="attachments__link">
          <img v-if="isImageEvidence({ type: 'file', ...file })" :src="file.url" alt="" class="attachments__thumb" loading="lazy" />
          <span v-else class="attachments__icon"><AppIcon name="file" :size="18" /></span>
          <span class="attachments__text">
            <span class="attachments__name">{{ file.name }}</span>
            <span class="attachments__meta">
              {{ formatFileSize(file.size) }} · {{ usersById[file.uploadedById]?.name ?? 'Someone' }},
              {{ formatDateTime(file.createdAt) }}
            </span>
          </span>
          <span class="visually-hidden">(opens in a new tab)</span>
        </a>
      </li>
    </ul>

    <div v-if="error" class="form-alert attachments__error" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>{{ error }}</span>
    </div>

    <template v-if="canAdd">
      <input
        id="bug-attachment-input"
        ref="fileInput"
        class="visually-hidden"
        type="file"
        multiple
        :accept="EVIDENCE_ACCEPT"
        tabindex="-1"
        aria-hidden="true"
        @change="addFiles"
      />
      <button
        type="button"
        class="btn btn--secondary btn--sm"
        :disabled="uploading || remaining <= 0"
        @click="fileInput?.click()"
      >
        <AppIcon name="paperclip" :size="14" />
        {{ uploading ? 'Attaching…' : 'Attach files' }}
      </button>
      <p class="attachments__hint">
        Images, videos, PDFs or logs, up to 10 MB each.
        {{ remaining <= 0 ? `This bug has the maximum of ${BUG_ATTACHMENTS_MAX} files.` : '' }}
      </p>
    </template>
    <p v-else-if="readOnlyReason" class="attachments__hint">{{ readOnlyReason }}</p>
  </div>
</template>

<style scoped>
.attachments {
  display: grid;
  gap: var(--space-3);
  justify-items: start;
}

.attachments__empty,
.attachments__hint {
  color: var(--color-text-muted);
  font-size: var(--text-sm);
}

.attachments__list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 240px), 1fr));
  gap: var(--space-2);
  width: 100%;
}

.attachments__link {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-2);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  color: var(--color-text);
  text-decoration: none;
}

.attachments__link:hover {
  border-color: var(--color-primary-500);
}

.attachments__thumb,
.attachments__icon {
  flex: none;
  width: 44px;
  height: 44px;
  border-radius: var(--radius-sm);
  object-fit: cover;
}

.attachments__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  background: var(--color-gray-100);
  color: var(--color-text-muted);
}

.attachments__text {
  display: grid;
  min-width: 0;
}

.attachments__name {
  overflow: hidden;
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.attachments__meta {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.attachments__error {
  width: 100%;
  margin: 0;
}
</style>
