<script setup>
/*
 * Kanban board: one column per status. Dragging a card to another column
 * emits `move-task`; the page saves it. Cards inside a column are sorted
 * by priority and due date (manual ordering isn't supported yet).
 *
 * The columns are a carousel at every size: one row, scrolled sideways
 * (swipe, trackpad, Shift+wheel, the arrow keys once the board has focus, or
 * the ‹ › buttons). When there's more to the side, the buttons show and that
 * edge fades out, so a column is never just cut off.
 */
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AppIcon from '@/components/base/AppIcon.vue'
import KanbanColumn from './KanbanColumn.vue'
import { TASK_STATUSES } from '@/constants/taskMeta.js'
import { groupTasksByStatus } from '@/utils/taskFilters.js'

const props = defineProps({
  tasks: { type: Array, default: () => [] },
  usersById: { type: Object, default: () => ({}) },
  projectsById: { type: Object, default: null },
  taskLink: { type: Function, required: true },
  loading: { type: Boolean, default: false },
  /** (task) => boolean: may this person change the task's status? Others can't be dragged. */
  canMove: { type: Function, default: () => true },
})

const emit = defineEmits(['move-task'])

const draggingTask = ref(null)
const columns = computed(() => groupTasksByStatus(props.tasks))

function handleDrop(statusKey) {
  const task = draggingTask.value
  draggingTask.value = null
  if (task && task.status !== statusKey && props.canMove(task)) emit('move-task', { task, status: statusKey })
}

// ---------- Carousel ----------
const boardRef = ref(null)
const canScrollLeft = ref(false)
const canScrollRight = ref(false)

function updateScrollState() {
  const board = boardRef.value
  if (!board) return
  canScrollLeft.value = board.scrollLeft > 1
  canScrollRight.value = board.scrollLeft + board.clientWidth < board.scrollWidth - 1
}

/** Scrolls by one column (its width plus the gap). */
function scrollByColumn(direction) {
  const board = boardRef.value
  const column = board?.querySelector('.kanban-column')
  if (!board || !column) return
  const gap = Number.parseFloat(getComputedStyle(board).columnGap) || 0
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  board.scrollBy({ left: direction * (column.getBoundingClientRect().width + gap), behavior: reduceMotion ? 'auto' : 'smooth' })
}

// The board's size or content changes: the window, the sidebar, filters, loading.
let resizeObserver = null
onMounted(() => {
  resizeObserver = new ResizeObserver(updateScrollState)
  watch(
    boardRef,
    (board, previous) => {
      if (previous) resizeObserver.unobserve(previous)
      if (board) resizeObserver.observe(board)
      updateScrollState()
    },
    { immediate: true },
  )
})
watch(() => props.tasks, () => nextTick(updateScrollState))
onBeforeUnmount(() => resizeObserver?.disconnect())
</script>

<template>
  <div class="kanban-wrap" :class="{ 'can-scroll-left': canScrollLeft, 'can-scroll-right': canScrollRight }">
    <div v-if="!loading && (canScrollLeft || canScrollRight)" class="kanban-nav">
      <button
        type="button"
        class="icon-btn kanban-nav__button"
        aria-label="Scroll the board left"
        :disabled="!canScrollLeft"
        @click="scrollByColumn(-1)"
      >
        <AppIcon name="chevron-left" :size="18" />
      </button>
      <button
        type="button"
        class="icon-btn kanban-nav__button"
        aria-label="Scroll the board right"
        :disabled="!canScrollRight"
        @click="scrollByColumn(1)"
      >
        <AppIcon name="chevron-right" :size="18" />
      </button>
    </div>

    <div class="kanban-viewport">
      <div v-if="loading" class="kanban" aria-label="Loading board">
        <div v-for="status in TASK_STATUSES" :key="status.key" class="kanban-skeleton">
          <span class="skeleton" style="width: 90px; height: 22px" />
          <span v-for="n in 3" :key="n" class="skeleton" style="height: 88px" />
        </div>
      </div>

      <div
        v-else
        ref="boardRef"
        class="kanban"
        role="region"
        aria-label="Task board"
        tabindex="0"
        @scroll.passive="updateScrollState"
      >
        <KanbanColumn
          v-for="column in columns"
          :key="column.key"
          :column="column"
          :users-by-id="usersById"
          :projects-by-id="projectsById"
          :task-link="taskLink"
          :dragging-task="draggingTask"
          :can-move="canMove"
          @dragstart="draggingTask = $event"
          @dragend="draggingTask = null"
          @drop="handleDrop"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
/*
 * A carousel at every size. Columns are at least 260px (84% of the board on
 * phones, so the next column peeks in) and share the space when all five fit.
 */
.kanban-viewport {
  position: relative;
}

.kanban {
  /* Containing block for absolutely positioned children (e.g. screen-reader-only
     text), so columns off to the side can't widen the whole page. */
  position: relative;
  display: grid;
  grid-auto-columns: minmax(min(84%, 260px), 1fr);
  grid-auto-flow: column;
  align-items: start;
  gap: var(--space-3);
  overflow-x: auto;
  padding-bottom: var(--space-3);
  scroll-snap-type: x mandatory;
  scroll-padding-inline: var(--space-1);
}

.kanban:focus-visible {
  outline-offset: 4px;
}

/* Fade the edge that has more columns behind it. */
.kanban-viewport::before,
.kanban-viewport::after {
  position: absolute;
  top: 0;
  bottom: var(--space-3);
  z-index: 1;
  width: 40px;
  content: '';
  opacity: 0;
  pointer-events: none;
  transition: opacity var(--duration-fast) ease;
}

.kanban-viewport::before {
  left: 0;
  background: linear-gradient(to right, var(--color-bg-app), transparent);
}

.kanban-viewport::after {
  right: 0;
  background: linear-gradient(to left, var(--color-bg-app), transparent);
}

.can-scroll-left .kanban-viewport::before,
.can-scroll-right .kanban-viewport::after {
  opacity: 1;
}

.kanban-nav {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-1);
  margin-bottom: var(--space-2);
}

.kanban-nav__button {
  border: 1px solid var(--color-border);
  background: var(--color-bg-surface);
}

.kanban-nav__button:disabled {
  opacity: 0.4;
  cursor: default;
}

.kanban-skeleton {
  display: grid;
  gap: var(--space-2);
  padding: var(--space-3);
  border-radius: var(--radius-lg);
  background: var(--color-gray-100);
}

.kanban-skeleton .skeleton {
  background: var(--color-gray-200);
}
</style>
