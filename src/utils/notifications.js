/*
 * Where notifications lead. Pure functions; the notification shape is
 * documented in src/mocks/notifications.js.
 */

/** The page a notification opens, as a router location, or null if it has none (e.g. deploys). */
export function notificationLink(notification, projectKey) {
  const subject = notification.subject
  if (!subject || !projectKey) return null

  if (subject.type === 'message' && subject.conversationType === 'channel') {
    return {
      name: 'chat',
      params: { projectKey, channelName: subject.channelName },
      query: { message: subject.messageId },
    }
  }
  if (subject.type === 'message' && subject.conversationType === 'ticket') {
    return {
      name: 'chat-ticket',
      params: { projectKey, taskKey: subject.taskKey },
      query: { message: subject.messageId },
    }
  }
  if (subject.type === 'task') {
    return { name: 'project-board', params: { projectKey }, query: { task: subject.taskKey } }
  }
  if (subject.type === 'test_case') {
    return { name: 'qa', params: { projectKey }, query: { case: subject.caseKey } }
  }
  return null
}

/** True if the notification is about a message in this conversation ({ type, id }). */
export function isAboutConversation(notification, conversation) {
  const subject = notification.subject
  return (
    subject?.type === 'message' &&
    subject.conversationType === conversation.type &&
    subject.conversationId === conversation.id
  )
}
