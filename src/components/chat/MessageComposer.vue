<script setup>
/*
 * Message box with @mention suggestions.
 *   Enter sends, Shift+Enter adds a line. Typing "@" suggests people on the
 *   project: arrow keys choose, Enter or Tab inserts "@Full Name", Escape closes.
 * `submit` is an async function from the parent that throws when sending fails,
 * so the text is kept. Unsent text is kept per conversation while you switch.
 */
import { computed, nextTick, reactive, ref, useId, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import { MESSAGE_MAX, findMentionQuery, suggestMentions } from '@/utils/chatMessages.js'

const MAX_INPUT_HEIGHT = 160
const COUNTER_FROM = MESSAGE_MAX - 200

const props = defineProps({
  /** Drafts are kept per conversation. */
  conversationKey: { type: String, required: true },
  /** Accessible label, e.g. "Message #general". */
  label: { type: String, required: true },
  placeholder: { type: String, default: '' },
  /** People who can be mentioned. */
  members: { type: Array, default: () => [] },
  submit: { type: Function, required: true },
  disabled: { type: Boolean, default: false },
  /** { tone: 'success' | 'error', message } shown under the box after sending. */
  feedback: { type: Object, default: null },
})

const inputId = useId()
const listboxId = useId()
const hintId = useId()

const text = ref('')
const sending = ref(false)
const error = ref('')
const inputRef = ref(null)
const drafts = new Map()

const mention = reactive({ open: false, start: 0, query: '', activeIndex: 0 })
const suggestions = ref([])

const length = computed(() => text.value.trim().length)
const canSend = computed(() => length.value > 0 && !sending.value && !props.disabled)
const suggestionStatus = computed(() => {
  if (!mention.open) return ''
  const count = suggestions.value.length
  return `${count} ${count === 1 ? 'person matches' : 'people match'}. Use the up and down arrow keys, then Enter to mention.`
})

function resize() {
  const input = inputRef.value
  if (!input) return
  input.style.height = 'auto'
  input.style.height = `${Math.min(input.scrollHeight, MAX_INPUT_HEIGHT)}px`
}

// ---------- Mention suggestions ----------
function closeMention() {
  mention.open = false
  suggestions.value = []
}

function updateMention() {
  const input = inputRef.value
  const found =
    input && input.selectionStart === input.selectionEnd ? findMentionQuery(input.value, input.selectionStart) : null
  const matches = found ? suggestMentions(props.members, found.query) : []
  if (matches.length === 0) {
    closeMention()
    return
  }
  if (!mention.open || mention.query !== found.query) mention.activeIndex = 0
  Object.assign(mention, { open: true, start: found.start, query: found.query })
  suggestions.value = matches
}

async function chooseMention(user) {
  const input = inputRef.value
  const before = text.value.slice(0, mention.start)
  const inserted = `@${user.name} `
  text.value = before + inserted + text.value.slice(input.selectionStart)
  closeMention()
  await nextTick()
  const caret = before.length + inserted.length
  input.focus()
  input.setSelectionRange(caret, caret)
  resize()
}

function handleKeydown(event) {
  if (event.isComposing) return

  if (mention.open) {
    const count = suggestions.value.length
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      const step = event.key === 'ArrowDown' ? 1 : -1
      mention.activeIndex = (mention.activeIndex + step + count) % count
      return
    }
    if (event.key === 'Enter' || event.key === 'Tab') {
      event.preventDefault()
      chooseMention(suggestions.value[mention.activeIndex])
      return
    }
    if (event.key === 'Escape') {
      event.preventDefault()
      event.stopPropagation()
      closeMention()
      return
    }
  }

  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    send()
  }
}

// Moving the caret can enter or leave an "@name" being typed.
function handleKeyup(event) {
  if (['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) updateMention()
}

function handleInput() {
  resize()
  updateMention()
}

// ---------- Sending ----------
async function send() {
  const body = text.value.trim()
  if (!canSend.value) return
  if (body.length > MESSAGE_MAX) {
    error.value = `Messages can be up to ${MESSAGE_MAX} characters (now ${body.length}).`
    return
  }

  sending.value = true
  error.value = ''
  closeMention()
  try {
    await props.submit(body)
    text.value = ''
    await nextTick()
    resize()
  } catch (err) {
    error.value = err?.message || 'Your message couldn’t be sent. Please try again.'
  } finally {
    sending.value = false
    inputRef.value?.focus()
  }
}

// Each conversation keeps its own unsent text.
watch(
  () => props.conversationKey,
  async (key, previousKey) => {
    if (previousKey) drafts.set(previousKey, text.value)
    text.value = drafts.get(key) ?? ''
    error.value = ''
    closeMention()
    await nextTick()
    resize()
  },
)
</script>

<template>
  <form class="composer" novalidate @submit.prevent="send">
    <div v-if="error" class="form-alert composer__error" role="alert">
      <AppIcon name="alert" :size="16" />
      <span>{{ error }}</span>
    </div>

    <div class="composer__box">
      <ul v-if="mention.open" :id="listboxId" role="listbox" aria-label="People to mention" class="mentions">
        <li
          v-for="(user, index) in suggestions"
          :id="`${listboxId}-${index}`"
          :key="user.id"
          role="option"
          :aria-selected="index === mention.activeIndex"
          class="mentions__option"
          :class="{ 'is-active': index === mention.activeIndex }"
          @mousedown.prevent
          @click="chooseMention(user)"
        >
          <BaseAvatar :user="user" :size="24" decorative />
          <span class="mentions__name">{{ user.name }}</span>
          <span class="mentions__title">{{ user.title }}</span>
        </li>
      </ul>

      <label :for="inputId" class="visually-hidden">{{ label }}</label>
      <textarea
        :id="inputId"
        ref="inputRef"
        v-model="text"
        class="composer__input"
        rows="1"
        :placeholder="placeholder"
        :disabled="disabled"
        aria-autocomplete="list"
        :aria-controls="mention.open ? listboxId : undefined"
        :aria-activedescendant="mention.open ? `${listboxId}-${mention.activeIndex}` : undefined"
        :aria-describedby="hintId"
        @input="handleInput"
        @keydown="handleKeydown"
        @keyup="handleKeyup"
        @click="updateMention"
        @blur="closeMention"
      />
      <button type="submit" class="btn btn--primary btn--sm composer__send" :disabled="!canSend">
        <AppIcon name="send" :size="14" />
        {{ sending ? 'Sending…' : 'Send' }}
      </button>
    </div>

    <div class="composer__footer">
      <p :id="hintId" class="composer__hint">
        <kbd>Enter</kbd> to send · <kbd>Shift</kbd>+<kbd>Enter</kbd> for a new line · <kbd>@</kbd> to mention
      </p>
      <p v-if="length > COUNTER_FROM" class="composer__count" :class="{ 'is-over': length > MESSAGE_MAX }">
        {{ length }} / {{ MESSAGE_MAX }}
      </p>
    </div>

    <!-- Always rendered, so screen readers announce changes. -->
    <p class="visually-hidden" aria-live="polite">{{ suggestionStatus }}</p>
    <p class="composer__feedback" :class="feedback ? `composer__feedback--${feedback.tone}` : ''" aria-live="polite">
      {{ feedback?.message ?? '' }}
    </p>
  </form>
</template>

<style scoped>
.composer {
  flex-shrink: 0;
  padding: var(--space-3) var(--space-5) var(--space-3);
  border-top: 1px solid var(--color-border);
  background: var(--color-bg-surface);
}

.composer__error {
  margin-bottom: var(--space-2);
}

.composer__box {
  position: relative;
  display: flex;
  align-items: flex-end;
  gap: var(--space-2);
  padding: 6px 6px 6px var(--space-3);
  border: 1px solid var(--color-border-strong);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.composer__box:hover {
  border-color: var(--color-gray-400);
}

.composer__box:focus-within {
  border-color: var(--color-primary-500);
  box-shadow: 0 0 0 3px rgba(0, 128, 211, 0.2);
}

.composer__input {
  flex: 1;
  min-width: 0;
  min-height: 30px;
  max-height: 160px;
  padding: 5px 0;
  border: 0;
  background: transparent;
  color: var(--color-text);
  line-height: 1.45;
  resize: none;
}

.composer__input:focus {
  outline: none;
}

.composer__input:disabled {
  color: var(--color-text-muted);
  cursor: not-allowed;
}

.composer__input::placeholder {
  color: var(--color-text-muted);
}

.composer__send {
  flex-shrink: 0;
}

.composer__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  margin-top: 6px;
}

.composer__hint,
.composer__count {
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.composer__count.is-over {
  color: var(--tone-red-fg);
  font-weight: var(--weight-semibold);
}

.composer__feedback {
  min-height: 1.3em;
  margin-top: 2px;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
}

.composer__feedback--success {
  color: var(--tone-teal-fg);
}

.composer__feedback--error {
  color: var(--tone-red-fg);
}

/* ---------- Mention suggestions ---------- */
.mentions {
  position: absolute;
  bottom: calc(100% + 6px);
  left: 0;
  z-index: var(--z-dropdown);
  width: min(320px, 100%);
  margin: 0;
  padding: var(--space-1);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-lg);
  list-style: none;
}

.mentions__option {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: 6px var(--space-2);
  border-radius: var(--radius-sm);
  cursor: pointer;
}

.mentions__option:hover {
  background: var(--color-bg-hover);
}

.mentions__option.is-active {
  background: var(--color-primary-50);
  box-shadow: inset 2px 0 0 var(--color-primary-600);
}

.mentions__name {
  color: var(--color-text);
  font-weight: var(--weight-semibold);
  white-space: nowrap;
}

.mentions__title {
  overflow: hidden;
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 479px) {
  .composer {
    padding: var(--space-3) var(--space-4);
  }

  .composer__hint {
    display: none;
  }
}
</style>
