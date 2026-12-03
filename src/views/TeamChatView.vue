<script setup>
/*
 * Team Chat for one project:
 *   /chat/:projectKey/:channelName       a channel (/chat opens the selected project)
 *   /chat/:projectKey/tickets/:taskKey   the discussion of one task
 *   ?message=m-12                        scrolls to and highlights a message (from notifications)
 * Tablet and wider: conversations on the left, the open one on the right
 * (the project group, else #general, opens by default). Phones: the list, or the open conversation with a Back button.
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/base/AppIcon.vue'
import StateMessage from '@/components/base/StateMessage.vue'
import ChannelFormDialog from '@/components/chat/ChannelFormDialog.vue'
import ChannelMembersDialog from '@/components/chat/ChannelMembersDialog.vue'
import ChatSidebar from '@/components/chat/ChatSidebar.vue'
import ConversationHeader from '@/components/chat/ConversationHeader.vue'
import ProjectCallBar from '@/components/meetings/ProjectCallBar.vue'
import MessageComposer from '@/components/chat/MessageComposer.vue'
import MessageList from '@/components/chat/MessageList.vue'
import { useAsyncData } from '@/composables/useAsyncData.js'
import { useConversation } from '@/composables/useConversation.js'
import { useLiveEvents } from '@/composables/useLiveEvents.js'
import { MEDIA_QUERIES, useMediaQuery } from '@/composables/useMediaQuery.js'
import { createChannel, fetchProjectChat, markConversationRead, updateChannelMembers } from '@/services/chatService.js'
import { PROJECT_PERMISSIONS } from '@/constants/roles.js'
import { usePermissions } from '@/composables/usePermissions.js'
import { useNotificationStore } from '@/stores/notificationStore.js'
import { useToastStore } from '@/stores/toastStore.js'
import { useWorkspaceStore } from '@/stores/workspaceStore.js'
import { canSeeChannel } from '@/utils/channelValidation.js'
import { channelLabel, conversationKey, formatNameList, sortChannels } from '@/utils/chatMessages.js'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()
const notifications = useNotificationStore()
const toast = useToastStore()
const isTabletUp = useMediaQuery(MEDIA_QUERIES.tabletUp)

// ---------- Project (from the URL) ----------
const project = computed(() => workspace.findProjectByKey(route.params.projectKey))

// Posting needs chat.send, adding channels and changing who is in one chat.manage_channels (the API checks the same).
const perms = usePermissions(project)
const canPost = computed(() => perms.canIn(PROJECT_PERMISSIONS.CHAT))
const canManageChannels = computed(() => perms.canIn(PROJECT_PERMISSIONS.MANAGE_CHANNELS))
const currentUserId = computed(() => workspace.currentUser?.id ?? null)
const isWorkspaceLoading = computed(() => workspace.status === 'idle' || workspace.status === 'loading')
const hasNoProjects = computed(() => workspace.status === 'ready' && workspace.projects.length === 0)
const projectNotFound = computed(
  () => workspace.status === 'ready' && Boolean(route.params.projectKey) && !project.value,
)

// /chat has no project in the URL yet: open the selected project's chat.
watch(
  () => [workspace.status, route.params.projectKey],
  () => {
    if (workspace.status !== 'ready' || route.params.projectKey || !workspace.currentProject) return
    router.replace({ name: 'chat', params: { projectKey: workspace.currentProject.key }, query: route.query })
  },
  { immediate: true },
)

// Opening a project's chat also makes it the selected project in the top bar.
watch(project, (current) => {
  if (current) workspace.selectProject(current.id)
}, { immediate: true })

const members = computed(() => workspace.membersOf(project.value))
// Deactivated people can't be mentioned or added to a channel (the API refuses them too).
const activeMembers = computed(() => workspace.activeMembersOf(project.value))
// In a private channel only its members can be mentioned (the API ignores anyone else).
const mentionableMembers = computed(() =>
  activeMembers.value.filter(
    (user) =>
      user.id !== currentUserId.value && (!activeChannel.value?.isPrivate || activeChannel.value.memberIds.includes(user.id)),
  ),
)

// ---------- Channels, discussions and tasks ----------
const {
  data: chat,
  status: chatStatus,
  error: chatError,
  reload: reloadChat,
  refresh: refreshChat,
} = useAsyncData(() => project.value?.id, (projectId) => fetchProjectChat(projectId))

const isChatLoading = computed(
  () => isWorkspaceLoading.value || chatStatus.value === 'idle' || chatStatus.value === 'loading',
)
const channels = computed(() => sortChannels(chat.value?.channels ?? []))
const tasks = computed(() => chat.value?.tasks ?? [])
const tasksById = computed(() => Object.fromEntries(tasks.value.map((task) => [task.id, task])))
const tasksByKey = computed(() => Object.fromEntries(tasks.value.map((task) => [task.key, task])))

// ---------- The open conversation (from the URL) ----------
const hasConversationInUrl = computed(() => route.name === 'chat-ticket' || Boolean(route.params.channelName))
const activeChannel = computed(() =>
  route.name === 'chat' && route.params.channelName
    ? (channels.value.find((channel) => channel.name === route.params.channelName) ?? null)
    : null,
)
const activeTask = computed(() =>
  route.name === 'chat-ticket' ? (tasksByKey.value[String(route.params.taskKey).toUpperCase()] ?? null) : null,
)
const activeConversation = computed(() => {
  if (activeChannel.value) return { type: 'channel', id: activeChannel.value.id }
  if (activeTask.value) return { type: 'ticket', id: activeTask.value.id }
  return null
})
const activeKey = computed(() => (activeConversation.value ? conversationKey(activeConversation.value) : null))
const conversationNotFound = computed(
  () => chatStatus.value === 'success' && hasConversationInUrl.value && !activeConversation.value,
)
const conversationLabel = computed(() => {
  if (activeChannel.value) return channelLabel(activeChannel.value, project.value?.name)
  if (activeTask.value) return `${activeTask.value.key} discussion`
  return ''
})

// With room for both panes, open the project group (or #general, or the first channel) instead of an empty pane.
watch(
  () => [chatStatus.value, route.fullPath, isTabletUp.value],
  () => {
    if (route.name !== 'chat' || !route.params.projectKey || route.params.channelName) return
    if (!isTabletUp.value || chatStatus.value !== 'success') return
    const first =
      channels.value.find((channel) => channel.isProjectGroup) ??
      channels.value.find((channel) => channel.name === 'general') ??
      channels.value[0]
    if (first) router.replace({ name: 'chat', params: { projectKey: route.params.projectKey, channelName: first.name } })
  },
  { immediate: true },
)

// The view sets the title itself (the routes have no meta.title, which would overwrite it on every query change).
watch(
  () => [project.value?.name, conversationLabel.value],
  ([projectName, label]) => {
    if (!projectName) return
    document.title = [label, `Team Chat · ${projectName}`, 'DevFlow'].filter(Boolean).join(' · ')
  },
  { immediate: true },
)

// Discussions with messages, newest first. The open ticket is listed even before its first message.
const discussions = computed(() => {
  const list = (chat.value?.discussions ?? [])
    .map((discussion) => ({ ...discussion, task: tasksById.value[discussion.taskId] }))
    .filter((discussion) => discussion.task)
  if (activeTask.value && !list.some((discussion) => discussion.taskId === activeTask.value.id)) {
    list.push({ taskId: activeTask.value.id, task: activeTask.value, lastMessageAt: null, unreadCount: 0, unreadMentionCount: 0 })
  }
  const newestFirst = (discussion) => (discussion.lastMessageAt ? Date.parse(discussion.lastMessageAt) : Infinity)
  return list.sort((a, b) => newestFirst(b) - newestFirst(a))
})

/** Updates one conversation's summary in the list, e.g. after reading or posting. */
function updateSummary(conversation, changes) {
  if (!chat.value) return
  if (conversation.type === 'channel') {
    chat.value = {
      ...chat.value,
      channels: chat.value.channels.map((channel) => (channel.id === conversation.id ? { ...channel, ...changes } : channel)),
    }
    return
  }
  const exists = chat.value.discussions.some((discussion) => discussion.taskId === conversation.id)
  chat.value = {
    ...chat.value,
    discussions: exists
      ? chat.value.discussions.map((discussion) =>
          discussion.taskId === conversation.id ? { ...discussion, ...changes } : discussion,
        )
      : [...chat.value.discussions, { taskId: conversation.id, unreadCount: 0, unreadMentionCount: 0, ...changes }],
  }
}

// ---------- Messages ----------
const conversation = useConversation(activeConversation)
const isConversationLoading = computed(
  () => conversation.status.value === 'idle' || conversation.status.value === 'loading',
)
const highlightId = computed(() => (typeof route.query.message === 'string' ? route.query.message : null))

// Once a conversation has loaded it counts as read (your notifications about it too).
watch(
  () => [conversation.key.value, conversation.status.value],
  ([key, status]) => {
    if (!key || status !== 'success') return
    const opened = activeConversation.value
    updateSummary(opened, { unreadCount: 0, unreadMentionCount: 0 })
    notifications.applyConversationRead(opened)
    // A failed save only means it shows as unread again next time, so it isn't reported.
    markConversationRead(opened).catch(() => {})
  },
  { immediate: true },
)

const composerFeedback = ref(null)
watch(activeKey, () => {
  composerFeedback.value = null
})

/** Called by MessageComposer. Throws on failure so the composer keeps the text. */
async function sendMessage(body) {
  const sentTo = activeConversation.value
  const projectId = project.value.id
  const { message, notifiedUserIds } = await conversation.send(body)
  if (project.value?.id !== projectId) return

  updateSummary(sentTo, { lastMessageAt: message.createdAt })
  const names = notifiedUserIds.map((id) => workspace.usersById[id]?.name).filter(Boolean)
  composerFeedback.value = names.length
    ? { tone: 'success', message: `Sent. Notified ${formatNameList(names)}.` }
    : { tone: 'success', message: 'Sent.' }
}

// ---------- Live updates ----------
function summaryOf(target) {
  if (target.type === 'channel') return chat.value?.channels.find((channel) => channel.id === target.id)
  return chat.value?.discussions.find((discussion) => discussion.taskId === target.id)
}

/** A message posted by anyone (you too, from another tab) in this project. */
function receiveMessage(message) {
  const target = { type: message.conversationType, id: message.conversationId }
  const isMine = message.authorId === currentUserId.value
  if (conversation.receive(message)) {
    updateSummary(target, { lastMessageAt: message.createdAt })
    if (!isMine) markReadWhenSeen()
    return
  }
  if (conversationKey(target) === activeKey.value) return // already shown (your own message)

  const summary = summaryOf(target)
  const mentionsMe = !isMine && message.mentionIds.includes(currentUserId.value)
  updateSummary(target, {
    lastMessageAt: message.createdAt,
    messageCount: (summary?.messageCount ?? 0) + 1,
    unreadCount: (summary?.unreadCount ?? 0) + (isMine ? 0 : 1),
    unreadMentionCount: (summary?.unreadMentionCount ?? 0) + (mentionsMe ? 1 : 0),
  })
}

function receiveChannel(channel) {
  if (!chat.value || chat.value.channels.some((existing) => existing.id === channel.id)) return
  chat.value = {
    ...chat.value,
    channels: [...chat.value.channels, { ...channel, messageCount: 0, lastMessageAt: null, unreadCount: 0, unreadMentionCount: 0 }],
  }
}

/** Ticket discussions show the task's key and title, so keep the tasks current. */
function receiveTask(task) {
  if (!chat.value) return
  const exists = chat.value.tasks.some((existing) => existing.id === task.id)
  chat.value = {
    ...chat.value,
    tasks: exists ? chat.value.tasks.map((existing) => (existing.id === task.id ? task : existing)) : [...chat.value.tasks, task],
  }
}

/*
 * New messages in the open conversation count as read once you can see them:
 * right away (after a short pause, so a burst is one request), or when you
 * come back to this tab.
 */
let readTimer = null
let unreadWhileHidden = false

function markReadWhenSeen() {
  clearTimeout(readTimer)
  if (document.visibilityState !== 'visible') {
    unreadWhileHidden = true
    return
  }
  readTimer = setTimeout(() => {
    const opened = activeConversation.value
    if (!opened) return
    notifications.applyConversationRead(opened)
    markConversationRead(opened).catch(() => {}) // as when opening: shows as unread next time at worst
  }, 1000)
}

function handleVisibilityChange() {
  if (document.visibilityState === 'visible' && unreadWhileHidden) {
    unreadWhileHidden = false
    markReadWhenSeen()
  }
}

onMounted(() => document.addEventListener('visibilitychange', handleVisibilityChange))
onBeforeUnmount(() => {
  clearTimeout(readTimer)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})

useLiveEvents((event) => {
  if (event.type === 'resync') {
    refreshChat()
    conversation.refresh()
    return
  }
  if (!project.value || event.projectId !== project.value.id) return
  if (event.type === 'message.created') receiveMessage(event.data)
  else if (event.type === 'channel.created') receiveChannel(event.data)
  else if (event.type === 'channel.saved') applyChannel(event.data)
  else if (event.type === 'channel.removed') dropChannel(event.data.id)
  else if (event.type === 'task.saved') receiveTask(event.data)
  // You read it in another tab (a discussion with no messages yet isn't listed, so it's skipped).
  else if (event.type === 'conversation.read' && summaryOf(event.data)) {
    updateSummary(event.data, { unreadCount: 0, unreadMentionCount: 0 })
  }
})

const composerPlaceholder = computed(() => {
  if (activeChannel.value) return `Message ${channelLabel(activeChannel.value, project.value?.name)}`
  if (activeTask.value) return `Discuss ${activeTask.value.key}. @mention someone to notify them`
  return ''
})

function backToList() {
  router.push({ name: 'chat', params: { projectKey: project.value.key } })
}

// ---------- New channel ----------
const channelDialog = reactive({ open: false })
const channelNames = computed(() => channels.value.map((channel) => channel.name))

/** Called by ChannelFormDialog. Throws on failure so the form can show the error. */
async function submitChannel(values) {
  const created = await createChannel(project.value.id, values)
  if (chat.value && created.projectId === project.value?.id) {
    chat.value = {
      ...chat.value,
      channels: [...chat.value.channels, { ...created, messageCount: 0, lastMessageAt: null, unreadCount: 0, unreadMentionCount: 0 }],
    }
    router.push({ name: 'chat', params: { projectKey: project.value.key, channelName: created.name } })
  }
  toast.success(`Created #${created.name}.`)
}

// ---------- Private channel members ----------
const membersDialog = reactive({ open: false })

/** Called by ChannelMembersDialog. Throws on failure so the dialog can show the error. */
async function submitChannelMembers(memberIds) {
  const saved = await updateChannelMembers(activeChannel.value.id, memberIds)
  const left = !canSeeChannel(saved, currentUserId.value)
  applyChannel(saved)
  toast.success(left ? `You left #${saved.name}.` : `Saved the members of #${saved.name}.`)
}

/** A channel was saved (its members changed): show it if you're in it, otherwise drop it. */
function applyChannel(channel) {
  if (!chat.value) return
  if (!canSeeChannel(channel, currentUserId.value)) {
    dropChannel(channel.id)
    return
  }
  const existing = chat.value.channels.find((item) => item.id === channel.id)
  chat.value = {
    ...chat.value,
    channels: existing
      ? chat.value.channels.map((item) => (item.id === channel.id ? { ...item, ...channel } : item))
      : [...chat.value.channels, { ...channel, messageCount: 0, lastMessageAt: null, unreadCount: 0, unreadMentionCount: 0 }],
  }
}

/** You're no longer in a private channel: it disappears, and if it was open you go back to the list. */
function dropChannel(channelId) {
  if (!chat.value) return
  const dropped = chat.value.channels.find((item) => item.id === channelId)
  if (!dropped) return
  const wasOpen = activeChannel.value?.id === channelId
  chat.value = { ...chat.value, channels: chat.value.channels.filter((item) => item.id !== channelId) }
  if (wasOpen) {
    membersDialog.open = false
    router.replace({ name: 'chat', params: { projectKey: project.value.key } })
  }
}
</script>

<template>
  <div class="chat-page">
    <div v-if="isWorkspaceLoading || (!route.params.projectKey && !hasNoProjects)" class="chat-page__header-skeleton" aria-label="Loading Team Chat">
      <span class="skeleton" style="width: 220px; height: 26px" />
    </div>

    <StateMessage
      v-else-if="hasNoProjects"
      icon="folder"
      title="No projects yet"
      description="Channels belong to a project. Create one to start chatting with your team."
      class="chat-page__state"
    >
      <RouterLink to="/projects" class="btn btn--secondary btn--sm">Go to Projects</RouterLink>
    </StateMessage>

    <StateMessage
      v-else-if="projectNotFound"
      icon="folder"
      title="Project not found"
      :description="`There's no project with the key “${route.params.projectKey}”.`"
      class="chat-page__state"
    >
      <RouterLink to="/chat" class="btn btn--secondary btn--sm">Open Team Chat</RouterLink>
    </StateMessage>

    <template v-else-if="project">
      <h1 class="chat-page__title">
        Team Chat <span class="chat-page__project">· {{ project.name }}</span>
      </h1>

      <StateMessage
        v-if="chatStatus === 'error'"
        variant="error"
        title="We couldn't load Team Chat"
        :description="chatError?.message"
        retryable
        class="chat-page__state"
        @retry="reloadChat"
      />

      <div v-else class="chat" :class="{ 'chat--conversation-open': hasConversationInUrl }">
        <ChatSidebar
          class="chat__sidebar"
          :project-key="project.key"
          :project-name="project.name"
          :channels="channels"
          :discussions="discussions"
          :active-key="activeKey"
          :loading="isChatLoading"
          :can-create-channel="canManageChannels"
          @create-channel="channelDialog.open = true"
        />

        <section class="chat__pane" :aria-label="conversationLabel || 'Conversation'">
          <div v-if="isChatLoading" class="chat__pane-loading" aria-label="Loading conversation">
            <span class="skeleton" style="width: 40%; height: 18px" />
            <span class="skeleton" style="width: 70%; height: 14px" />
          </div>

          <StateMessage
            v-else-if="conversationNotFound"
            icon="search"
            :title="route.name === 'chat-ticket' ? `We couldn't find ${route.params.taskKey}` : `There's no #${route.params.channelName} channel`"
            description="It may belong to another project, or the link may be out of date."
            class="chat__pane-state"
          >
            <button type="button" class="btn btn--secondary btn--sm" @click="backToList">See all conversations</button>
          </StateMessage>

          <StateMessage
            v-else-if="!activeConversation"
            icon="chat"
            title="Pick a conversation"
            description="Choose a channel or a ticket discussion on the left."
            class="chat__pane-state"
          />

          <template v-else>
            <ConversationHeader
              :channel="activeChannel"
              :task="activeTask"
              :users-by-id="workspace.usersById"
              :project-key="project.key"
              :project-name="project.name"
              :project-member-count="project.memberIds.length"
              :show-back="!isTabletUp"
              @back="backToList"
              @members="membersDialog.open = true"
            />
            <ProjectCallBar v-if="activeChannel || activeTask" :project="project" :task="activeTask" />

            <StateMessage
              v-if="conversation.status.value === 'error'"
              variant="error"
              title="We couldn't load these messages"
              :description="conversation.error.value?.message"
              retryable
              class="chat__pane-state"
              @retry="conversation.reload"
            />

            <MessageList
              v-else
              :conversation-key="activeKey"
              :label="`Messages in ${conversationLabel}`"
              :messages="conversation.messages.value"
              :users-by-id="workspace.usersById"
              :current-user-id="currentUserId"
              :tasks-by-key="tasksByKey"
              :project-key="project.key"
              :project-member-count="project.memberIds.length"
              :unread-after="conversation.lastReadAt.value"
              :highlight-id="highlightId"
              :loading="isConversationLoading"
            >
              <template #empty>
                <StateMessage
                  v-if="activeChannel"
                  compact
                  icon="hash"
                  :title="`No messages in #${activeChannel.name} yet`"
                  description="Say hello, or @mention someone to bring them in."
                />
                <StateMessage
                  v-else
                  compact
                  icon="message"
                  :title="`No discussion about ${activeTask.key} yet`"
                  description="Ask a question or share an update. The assignee is notified when you post."
                />
              </template>
            </MessageList>

            <MessageComposer
              v-if="canPost"
              :conversation-key="activeKey"
              :label="`Message ${conversationLabel}`"
              :placeholder="composerPlaceholder"
              :members="mentionableMembers"
              :submit="sendMessage"
              :disabled="conversation.status.value !== 'success'"
              :feedback="composerFeedback"
            />
            <p v-else class="chat__read-only" role="note">
              <AppIcon name="shield" :size="16" />
              {{ perms.whyNot(PROJECT_PERMISSIONS.CHAT) }} You can still read the conversation.
            </p>
          </template>
        </section>
      </div>

      <ChannelFormDialog
        :open="channelDialog.open"
        :project-name="project.name"
        :existing-names="channelNames"
        :members="activeMembers"
        :current-user-id="currentUserId"
        :submit="submitChannel"
        @close="channelDialog.open = false"
      />

      <ChannelMembersDialog
        :open="membersDialog.open && Boolean(activeChannel?.isPrivate)"
        :channel="activeChannel"
        :members="members"
        :users-by-id="workspace.usersById"
        :current-user-id="currentUserId"
        :can-edit="canManageChannels"
        :can-leave="canPost"
        :submit="submitChannelMembers"
        @close="membersDialog.open = false"
      />
    </template>
  </div>
</template>

<style scoped>
/*
 * Chat fills the window below the top bar so only the message list scrolls.
 * The negative bottom margin takes back most of the page's bottom padding.
 */
.chat-page {
  display: flex;
  flex-direction: column;
  height: calc(100dvh - var(--topbar-height) - var(--space-6) - var(--space-6));
  min-height: 440px;
  margin-bottom: calc(var(--space-6) - var(--space-12));
}

.chat-page__header-skeleton {
  margin-bottom: var(--space-4);
}

.chat-page__title {
  flex-shrink: 0;
  margin-bottom: var(--space-3);
  color: var(--color-text);
  font-size: var(--text-xl);
  font-weight: var(--weight-bold);
  letter-spacing: -0.01em;
}

.chat-page__project {
  color: var(--color-text-muted);
  font-weight: var(--weight-medium);
}

.chat-page__state {
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
}

.chat {
  display: grid;
  flex: 1;
  grid-template-columns: minmax(0, 1fr);
  min-height: 0;
  overflow: hidden;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
}

.chat__sidebar {
  background: var(--color-bg-subtle);
}

.chat__pane {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

.chat__pane-loading {
  display: grid;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-5);
}

.chat__pane-state {
  margin: auto 0;
}

/* Phones: the list, or the open conversation. */
@media (max-width: 767.98px) {
  .chat:not(.chat--conversation-open) .chat__pane,
  .chat--conversation-open .chat__sidebar {
    display: none;
  }
}

@media (min-width: 768px) {
  .chat {
    grid-template-columns: 232px minmax(0, 1fr);
  }

  .chat__sidebar {
    border-right: 1px solid var(--color-border);
  }
}

@media (min-width: 1280px) {
  .chat {
    grid-template-columns: 272px minmax(0, 1fr);
  }
}

.chat__read-only {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border-top: 1px solid var(--color-border);
  background: var(--color-bg-subtle);
  color: var(--color-text-secondary);
  font-size: var(--text-sm);
}
</style>
