<script setup>
/*
 * Global search in the top bar: tasks, bugs, projects, people, test cases and
 * releases (GET /api/search), grouped by category with the matched text marked.
 *
 * - Searches 300 ms after typing stops; a newer search cancels the older request.
 * - Keyboard: Ctrl+K (Cmd+K on Mac) focuses it, arrows move through the results,
 *   Enter opens one, Escape clears the text, then closes.
 * - Accessible as a combobox: the input owns a listbox of grouped options.
 * - Narrow screens (under 900px): a search button opens a full-width panel.
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import { useMediaQuery } from '@/composables/useMediaQuery.js'
import { search } from '@/services/searchService.js'
import { useAuthStore } from '@/stores/authStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { SEARCH_MIN_LENGTH, groupResults, highlightParts, resultBadge, resultRoute } from '@/utils/search.js'

const DEBOUNCE_MS = 300
const LISTBOX_ID = 'global-search-results'

const router = useRouter()
const auth = useAuthStore()
const workspace = useWorkspaceStore()
const isWide = useMediaQuery('(min-width: 900px)')
const isMac = /Mac|iPhone|iPad/.test(navigator.platform || navigator.userAgent)

const rootRef = ref(null)
const inputRef = ref(null)
const query = ref('')
const open = ref(false)
/** Narrow screens: the full-width search panel is showing. */
const panelOpen = ref(false)
/** 'idle' | 'loading' | 'success' | 'error' */
const status = ref('idle')
const response = ref(null)
const errorMessage = ref('')
const activeIndex = ref(-1)

const trimmed = computed(() => query.value.trim())
const isSearchable = computed(() => trimmed.value.length >= SEARCH_MIN_LENGTH)
const groups = computed(() => (response.value ? groupResults(response.value.results, response.value.truncated) : []))

/** Every result in display order, with its option id and the page it opens. */
const options = computed(() => {
  const context = { isAdmin: auth.isAdmin, projects: workspace.projects, currentProjectId: workspace.currentProjectId }
  let index = 0
  return groups.value.flatMap((group) =>
    group.results.map((result) => ({ ...result, index: index++, route: resultRoute(result, context) })),
  )
})
const optionsByGroup = computed(() =>
  groups.value.map((group) => ({ ...group, options: options.value.filter((option) => option.type === group.type) })),
)
const activeOption = computed(() => options.value[activeIndex.value] ?? null)

/** What a screen reader says for a result: "WEB-142, Build responsive invoice history table, Customer Portal · Alex Rivera, In progress". */
function optionLabel(option) {
  const key = option.type === 'release' ? null : option.key
  return [key, option.title, option.subtitle, resultBadge(option)].filter(Boolean).join(', ')
}
const showPopup = computed(() => open.value && isSearchable.value)

/** Read out by screen readers when results change. */
const announcement = computed(() => {
  if (!showPopup.value) return ''
  if (status.value === 'loading') return 'Searching…'
  if (status.value === 'error') return errorMessage.value
  if (status.value === 'success') {
    return options.value.length ? `${options.value.length} results. Use the arrow keys to move through them.` : 'No matching results found.'
  }
  return ''
})

// ---------- Searching ----------
let timer = null
let controller = null

async function runSearch() {
  clearTimeout(timer)
  controller?.abort()
  if (!isSearchable.value) return
  controller = new AbortController()
  const current = controller
  status.value = 'loading'
  try {
    const result = await search(trimmed.value, { signal: current.signal })
    if (current !== controller) return // a newer search started
    response.value = result
    activeIndex.value = -1
    status.value = 'success'
  } catch (err) {
    if (err?.name === 'AbortError' || current !== controller) return
    errorMessage.value = err?.message || 'Search failed. Try again.'
    status.value = 'error'
  }
}

watch(query, () => {
  clearTimeout(timer)
  if (!isSearchable.value) {
    controller?.abort()
    controller = null
    status.value = 'idle'
    response.value = null
    activeIndex.value = -1
    return
  }
  open.value = true
  status.value = 'loading' // "Searching…" right away, the request follows the pause
  timer = setTimeout(runSearch, DEBOUNCE_MS)
})

// ---------- Choosing and closing ----------
function choose(option) {
  if (!option?.route) return
  router.push(option.route)
  query.value = ''
  close()
  inputRef.value?.blur()
}

function close() {
  open.value = false
  activeIndex.value = -1
  panelOpen.value = false
}

function clear() {
  query.value = ''
  inputRef.value?.focus()
}

function moveActive(step) {
  const count = options.value.length
  if (!count) return
  open.value = true
  activeIndex.value = activeIndex.value < 0 ? (step > 0 ? 0 : count - 1) : (activeIndex.value + step + count) % count
  nextTick(() => document.getElementById(`global-search-option-${activeIndex.value}`)?.scrollIntoView({ block: 'nearest' }))
}

function handleKeydown(event) {
  switch (event.key) {
    case 'ArrowDown':
      event.preventDefault()
      moveActive(1)
      break
    case 'ArrowUp':
      event.preventDefault()
      moveActive(-1)
      break
    case 'Enter':
      if (!showPopup.value || status.value !== 'success') return
      event.preventDefault()
      choose(activeOption.value ?? options.value[0]) // Enter without moving opens the best match
      break
    case 'Escape':
      event.preventDefault()
      if (open.value && query.value) query.value = ''
      else close()
      break
    default:
  }
}

// Clicking anywhere else closes the results (not the search box on narrow screens: it has a close button).
function handlePointerDown(event) {
  if (rootRef.value && !rootRef.value.contains(event.target) && isWide.value) open.value = false
}

// Ctrl+K / Cmd+K from anywhere.
function handleShortcut(event) {
  if (event.key.toLowerCase() !== 'k' || !(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey) return
  event.preventDefault()
  if (!isWide.value) panelOpen.value = true
  nextTick(() => {
    inputRef.value?.focus()
    inputRef.value?.select()
  })
}

async function openPanel() {
  panelOpen.value = true
  await nextTick()
  inputRef.value?.focus()
}

// Growing past the breakpoint turns the panel back into the bar.
watch(isWide, (wide) => {
  if (wide) panelOpen.value = false
})

onMounted(() => {
  document.addEventListener('keydown', handleShortcut)
  document.addEventListener('pointerdown', handlePointerDown)
})

onBeforeUnmount(() => {
  clearTimeout(timer)
  controller?.abort()
  document.removeEventListener('keydown', handleShortcut)
  document.removeEventListener('pointerdown', handlePointerDown)
})
</script>

<template>
  <div ref="rootRef" class="global-search" :class="{ 'is-panel': panelOpen && !isWide, 'is-collapsed': !isWide && !panelOpen }">
    <button
      v-if="!isWide && !panelOpen"
      type="button"
      class="icon-btn global-search__open"
      aria-label="Search tasks, issues and people"
      @click="openPanel"
    >
      <AppIcon name="search" :size="20" />
    </button>

    <template v-else>
      <div class="global-search__field" role="search">
        <AppIcon name="search" :size="16" class="global-search__icon" />
        <label for="global-search-input" class="visually-hidden">Search tasks, issues and people</label>
        <input
          id="global-search-input"
          ref="inputRef"
          v-model="query"
          class="global-search__input"
          type="text"
          role="combobox"
          placeholder="Search tasks, issues and people..."
          autocomplete="off"
          spellcheck="false"
          maxlength="100"
          aria-autocomplete="list"
          :aria-expanded="showPopup ? 'true' : 'false'"
          :aria-controls="LISTBOX_ID"
          :aria-activedescendant="activeOption ? `global-search-option-${activeOption.index}` : undefined"
          @focus="open = true"
          @keydown="handleKeydown"
        />
        <button v-if="query" type="button" class="global-search__clear" aria-label="Clear search" @click="clear">
          <AppIcon name="close" :size="14" />
        </button>
        <kbd v-else-if="isWide" class="global-search__shortcut" aria-hidden="true">{{ isMac ? '⌘K' : 'Ctrl K' }}</kbd>
        <button
          v-if="!isWide"
          type="button"
          class="btn btn--ghost btn--sm global-search__cancel"
          @click="close"
        >
          Cancel
        </button>
      </div>

      <div v-show="showPopup" class="global-search__popup">
        <p v-if="status === 'loading'" class="global-search__state">
          <span class="global-search__spinner" aria-hidden="true" />
          Searching...
        </p>
        <div v-else-if="status === 'error'" class="global-search__state is-error">
          <AppIcon name="alert" :size="16" />
          <span>{{ errorMessage }}</span>
          <button type="button" class="btn btn--secondary btn--sm" @click="runSearch">Try again</button>
        </div>
        <p v-else-if="status === 'success' && options.length === 0" class="global-search__state">
          No matching results found.
        </p>

        <div
          :id="LISTBOX_ID"
          role="listbox"
          aria-label="Search results"
          class="global-search__results"
          :hidden="status !== 'success' || options.length === 0"
        >
          <div
            v-for="group in optionsByGroup"
            :key="group.type"
            role="group"
            :aria-labelledby="`global-search-group-${group.type}`"
            class="global-search__group"
          >
            <p :id="`global-search-group-${group.type}`" class="global-search__group-title">
              <AppIcon :name="group.icon" :size="14" />
              {{ group.label }}
            </p>
            <div
              v-for="option in group.options"
              :id="`global-search-option-${option.index}`"
              :key="`${option.type}-${option.id}`"
              role="option"
              class="global-search__option"
              :class="{ 'is-active': option.index === activeIndex, 'is-disabled': !option.route }"
              :aria-selected="option.index === activeIndex ? 'true' : 'false'"
              :aria-label="optionLabel(option)"
              :aria-disabled="option.route ? undefined : 'true'"
              @mousedown.prevent
              @mousemove="activeIndex = option.index"
              @click="choose(option)"
            >
              <span class="global-search__option-main">
                <span class="global-search__option-title">
                  <span v-if="option.key && option.type !== 'release'" class="global-search__key">
                    <template v-for="(part, i) in highlightParts(option.key, trimmed)" :key="i">
                      <mark v-if="part.match">{{ part.text }}</mark><template v-else>{{ part.text }}</template>
                    </template>
                  </span>
                  <span>
                    <template v-for="(part, i) in highlightParts(option.title, trimmed)" :key="i">
                      <mark v-if="part.match">{{ part.text }}</mark><template v-else>{{ part.text }}</template>
                    </template>
                  </span>
                </span>
                <span v-if="option.subtitle" class="global-search__option-subtitle">
                  <template v-for="(part, i) in highlightParts(option.subtitle, trimmed)" :key="i">
                    <mark v-if="part.match">{{ part.text }}</mark><template v-else>{{ part.text }}</template>
                  </template>
                </span>
              </span>
              <span v-if="resultBadge(option)" class="global-search__badge">{{ resultBadge(option) }}</span>
            </div>
            <p v-if="group.more" class="global-search__more">Showing the top {{ group.options.length }}. Type more to narrow it down.</p>
          </div>
        </div>
      </div>

      <span class="visually-hidden" role="status" aria-live="polite">{{ announcement }}</span>
    </template>
  </div>
</template>

<style scoped>
.global-search {
  position: relative;
  display: flex;
  flex: 1;
  min-width: 0;
  max-width: 460px;
  margin-left: var(--space-2);
}

/* Narrow screens: just the button, next to the notifications. */
.global-search.is-collapsed {
  justify-content: flex-end;
}

.global-search__field {
  display: flex;
  flex: 1;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
  height: 38px;
  padding: 0 var(--space-2) 0 var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
  color: var(--color-text-muted);
}

.global-search__field:focus-within {
  border-color: var(--color-primary-600);
  background: var(--color-bg-surface);
  box-shadow: 0 0 0 3px var(--color-focus-ring);
}

.global-search__input {
  flex: 1;
  min-width: 0;
  height: 100%;
  border: 0;
  background: transparent;
  color: var(--color-text);
  font-size: var(--text-base);
  outline: none;
}

.global-search__input::placeholder {
  color: var(--color-text-muted);
}

.global-search__clear {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border: 0;
  border-radius: var(--radius-full);
  background: transparent;
  color: var(--color-text-muted);
  cursor: pointer;
}

.global-search__clear:hover {
  background: var(--color-bg-hover);
  color: var(--color-text);
}

.global-search__clear:focus-visible {
  outline: 2px solid var(--color-focus-ring);
}

.global-search__shortcut {
  flex-shrink: 0;
  padding: 1px 6px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  background: var(--color-bg-surface);
  color: var(--color-text-muted);
  font-family: var(--font-sans);
  font-size: var(--text-xs);
}

/* ---------- Results ---------- */
.global-search__popup {
  position: absolute;
  top: calc(100% + var(--space-2));
  right: 0;
  left: 0;
  z-index: var(--z-dropdown);
  overflow: hidden;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-lg);
}

.global-search__results {
  max-height: min(70vh, 520px);
  overflow-y: auto;
  padding: var(--space-2);
  overscroll-behavior: contain;
}

.global-search__state {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-4);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.global-search__state.is-error {
  color: var(--tone-red-fg);
}

.global-search__spinner {
  width: 14px;
  height: 14px;
  border: 2px solid var(--color-border);
  border-top-color: var(--color-primary-600);
  border-radius: 50%;
  animation: global-search-spin 0.8s linear infinite;
}

@keyframes global-search-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (prefers-reduced-motion: reduce) {
  .global-search__spinner {
    animation: none;
  }
}

.global-search__group + .global-search__group {
  margin-top: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px solid var(--color-gray-100);
}

.global-search__group-title {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-1) var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-semibold);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.global-search__option {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-2);
  border-radius: var(--radius-md);
  cursor: pointer;
}

.global-search__option.is-active {
  background: var(--color-primary-50);
  box-shadow: inset 3px 0 0 var(--color-primary-600);
}

.global-search__option.is-disabled {
  cursor: default;
  opacity: 0.7;
}

.global-search__option-main {
  display: grid;
  flex: 1;
  min-width: 0;
}

.global-search__option-title {
  display: flex;
  gap: var(--space-2);
  overflow: hidden;
  color: var(--color-text);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.global-search__key {
  flex-shrink: 0;
  color: var(--color-link);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  line-height: 1.7;
}

.global-search__option-subtitle {
  overflow: hidden;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.global-search__badge {
  flex-shrink: 0;
  padding: 1px 8px;
  border-radius: var(--radius-full);
  background: var(--color-bg-subtle);
  color: var(--color-text-secondary);
  font-size: var(--text-xs);
}

.global-search mark {
  border-radius: 2px;
  background: var(--tone-teal-bg);
  color: inherit;
  font-weight: var(--weight-semibold);
}

.global-search__more {
  padding: var(--space-1) var(--space-2);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

/* ---------- Narrow screens: a full-width panel over the top bar ---------- */
.global-search.is-panel {
  position: fixed;
  inset: 0 0 auto;
  z-index: var(--z-overlay);
  flex-direction: column;
  max-width: none;
  margin: 0;
  padding: var(--space-3);
  border-bottom: 1px solid var(--color-border);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-lg);
}

.global-search.is-panel .global-search__popup {
  position: static;
  margin-top: var(--space-3);
  border: 0;
  box-shadow: none;
}

.global-search.is-panel .global-search__results {
  max-height: calc(100dvh - 140px);
  padding: 0;
}

.global-search__cancel {
  flex-shrink: 0;
}
</style>
