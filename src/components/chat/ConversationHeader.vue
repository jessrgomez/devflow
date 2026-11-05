<script setup>
/*
 * Title bar of the open conversation: a channel's name and purpose (the project
 * group goes by the project's name and shows its current number of members), or for a
 * ticket discussion the task's key, title, status and assignee with a link to it.
 */
import AppIcon from '@/components/base/AppIcon.vue'
import BaseAvatar from '@/components/base/BaseAvatar.vue'
import TaskStatusBadge from '@/components/tasks/TaskStatusBadge.vue'
import TaskTypeIcon from '@/components/tasks/TaskTypeIcon.vue'

const props = defineProps({
  /** Set for a channel... */
  channel: { type: Object, default: null },
  /** ...or a task for a ticket discussion. */
  task: { type: Object, default: null },
  usersById: { type: Object, default: () => ({}) },
  projectKey: { type: String, required: true },
  /** Shown as the name of the project group. */
  projectName: { type: String, default: '' },
  /** The project's current number of members: the project group's members (updated live). */
  projectMemberCount: { type: Number, default: null },
  /** Phones: a Back button to the conversation list. */
  showBack: { type: Boolean, default: false },
})

const emit = defineEmits(['back', 'members'])

const assignee = () => (props.task?.assigneeId ? props.usersById[props.task.assigneeId] : null)
</script>

<template>
  <header class="conversation-header" :class="{ 'conversation-header--group': channel?.isProjectGroup }">
    <button
      v-if="showBack"
      type="button"
      class="icon-btn conversation-header__back"
      aria-label="Back to conversations"
      @click="emit('back')"
    >
      <AppIcon name="arrow-left" :size="20" />
    </button>

    <div v-if="channel" class="conversation-header__text">
      <h2 class="conversation-header__title">
        <AppIcon
          :name="channel.isProjectGroup ? 'users' : channel.isPrivate ? 'lock' : 'hash'"
          :size="18"
          class="conversation-header__hash"
        />
        <span class="conversation-header__name">
          {{ channel.isProjectGroup && projectName ? projectName : channel.name }}
        </span>
        <span v-if="channel.isProjectGroup" class="conversation-header__private">Project group</span>
        <span v-else-if="channel.isPrivate" class="conversation-header__private">Private</span>
      </h2>
      <p v-if="channel.description" class="conversation-header__meta">{{ channel.description }}</p>
    </div>

    <button
      v-if="channel?.isPrivate"
      type="button"
      class="btn btn--secondary btn--sm conversation-header__members"
      @click="emit('members')"
    >
      <AppIcon name="users" :size="16" />
      {{ channel.memberIds.length }} {{ channel.memberIds.length === 1 ? 'member' : 'members' }}
    </button>

    <p v-else-if="channel?.isProjectGroup && projectMemberCount !== null" class="conversation-header__count">
      <AppIcon name="users" :size="16" />
      {{ projectMemberCount }} {{ projectMemberCount === 1 ? 'member' : 'members' }}
    </p>

    <div v-else-if="task" class="conversation-header__text">
      <h2 class="conversation-header__title">
        <TaskTypeIcon :type="task.type" :size="16" />
        <span class="task-key">{{ task.key }}</span>
        <span class="conversation-header__task-title">{{ task.title }}</span>
      </h2>
      <div class="conversation-header__meta">
        <TaskStatusBadge :status="task.status" />
        <span class="conversation-header__assignee">
          <BaseAvatar :user="assignee()" :size="20" decorative />
          {{ assignee()?.name ?? 'Unassigned' }}
        </span>
        <RouterLink
          :to="{ name: 'project-board', params: { projectKey }, query: { task: task.key } }"
          class="conversation-header__link"
        >
          <AppIcon name="external-link" :size="14" />
          Open task
        </RouterLink>
      </div>
    </div>
  </header>
</template>

<style scoped>
.conversation-header {
  display: flex;
  flex-shrink: 0;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-5);
  border-bottom: 1px solid var(--color-border);
}

.conversation-header__back {
  flex-shrink: 0;
  margin: -4px 0 0 calc(var(--space-2) * -1);
}

.conversation-header__text {
  flex: 1;
  min-width: 0;
}

.conversation-header__name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-header__private {
  flex-shrink: 0;
  padding: 0 var(--space-2);
  border-radius: 999px;
  background: var(--color-bg-subtle);
  color: var(--color-text-muted);
  font-size: var(--text-xs);
  font-weight: var(--weight-medium);
}

.conversation-header__members {
  flex-shrink: 0;
}

.conversation-header__count {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  gap: 6px;
  margin: 0;
  padding: 4px 0;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
  font-weight: var(--weight-medium);
  white-space: nowrap;
}

.conversation-header__title {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  color: var(--color-text);
  font-size: var(--text-md);
}

.conversation-header__hash {
  color: var(--color-text-muted);
}

.conversation-header__task-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-header__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  margin-top: 4px;
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}

.conversation-header__assignee {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.conversation-header__link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-weight: var(--weight-semibold);
}

@media (max-width: 479px) {
  .conversation-header {
    padding: var(--space-3) var(--space-4);
  }

  .conversation-header--group {
    flex-wrap: wrap;
  }

  /* Phones: the project group's count goes under its description (lined up with it, past the Back button),
     so the project's name keeps the room. */
  .conversation-header__count {
    flex-basis: 100%;
    padding: 0 0 0 calc(30px + var(--space-2));
  }
}
</style>
