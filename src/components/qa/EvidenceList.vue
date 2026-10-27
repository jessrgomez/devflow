<script setup>
/*
 * Evidence saved with a test result. Images show a thumbnail; other files
 * and links are chips. Everything opens in a new tab.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import { formatFileSize, isImageEvidence, isSafeEvidenceUrl } from '@/utils/evidence.js'

defineProps({
  /** [{ id, type: 'file' | 'link', name, url, contentType?, size? }] */
  items: { type: Array, default: () => [] },
})
</script>

<template>
  <ul role="list" class="evidence" aria-label="Evidence">
    <li
      v-for="item in items"
      :key="item.id"
      class="evidence__item"
      :class="{ 'evidence__item--image': isImageEvidence(item) }"
    >
      <a
        v-if="isSafeEvidenceUrl(item)"
        :href="item.url"
        target="_blank"
        rel="noopener"
        class="evidence__link"
      >
        <img v-if="isImageEvidence(item)" :src="item.url" alt="" class="evidence__thumb" loading="lazy" />
        <AppIcon v-else :name="item.type === 'link' ? 'link' : 'file'" :size="16" class="evidence__icon" />
        <span class="evidence__text">
          <span class="evidence__name">{{ item.name }}</span>
          <span v-if="item.size" class="evidence__size">{{ formatFileSize(item.size) }}</span>
        </span>
        <span class="visually-hidden">(opens in a new tab)</span>
      </a>
      <span v-else class="evidence__link evidence__link--unavailable">
        <AppIcon name="alert" :size="16" class="evidence__icon" />
        <span class="evidence__text">
          <span class="evidence__name">{{ item.name }}</span>
          <span class="evidence__size">Link can’t be opened</span>
        </span>
      </span>
    </li>
  </ul>
</template>

<style scoped>
.evidence {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  margin: 0;
}

.evidence__item {
  min-width: 0;
  max-width: 100%;
}

.evidence__link {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  max-width: 100%;
  padding: 6px var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  color: var(--color-gray-800);
  font-size: var(--text-sm);
  text-decoration: none;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

a.evidence__link:hover {
  border-color: var(--color-border-strong);
  background: var(--color-bg-hover);
  text-decoration: none;
}

a.evidence__link:active {
  background: var(--color-gray-100);
}

.evidence__link--unavailable {
  color: var(--color-text-muted);
}

.evidence__icon {
  color: var(--color-text-muted);
}

.evidence__text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.evidence__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.evidence__size {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

/* Image evidence: thumbnail on top, name below. */
.evidence__item--image .evidence__link {
  flex-direction: column;
  align-items: stretch;
  width: 168px;
  padding: var(--space-1);
}

.evidence__item--image .evidence__text {
  padding: 2px var(--space-1) var(--space-1);
}

.evidence__thumb {
  width: 100%;
  height: 96px;
  border-radius: var(--radius-sm);
  background: var(--color-gray-100);
  object-fit: cover;
  object-position: top left;
}
</style>
