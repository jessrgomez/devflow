/*
 * Where notifications lead. Pure functions.
 *
 * Notification shape (GET /api/notifications, and "notification.created" live updates):
 *   id, userId (recipient), projectId, actorId, actor (the user, embedded), createdAt (ISO), read
 *   type: mention | discussion | assigned | review_requested | test_failed | deploy | bug_status
 *         | meeting_invite | meeting_reminder ("<target> <message>": "Daily standup starts in 10 minutes")
 *         | meeting_work (your task linked to a meeting: target is its key, excerpt the meeting's title)
 *         | meeting_action (a standup blocker you're responsible for, an approved bug review decision on your
 *           bug, a release readiness assessment in your Sprint Review: "<actor> <message> <target>")
 *         | meeting_file (files attached to a meeting you're invited to or organize: "<actor> attached 2 files to
 *           <meeting>", excerpt the file names)
 *         | meeting_minutes (a meeting's minutes published, revised or uploaded: "<actor> published the minutes
 *           of <meeting>", excerpt the date; action items assigned to you come as meeting_action)
 *         | meeting_followup (DevFlow's own reminder about an action item or standup blocker due tomorrow, or
 *           overdue: "<message>: <target>", e.g. "Action item due tomorrow: Fix the saved-card flow"; excerpt
 *           "From <meeting> (<date>)", or "For <owner> · From ..." for the organizer)
 *   message + target  rendered as "<actor> <message> <target>", e.g. "mentioned you in #general"
 *   excerpt           optional quote (the message text for mentions and discussions)
 *   subject           what the notification opens, or null:
 *     { type: 'message', conversationType: 'channel', conversationId, channelName, messageId }
 *     { type: 'message', conversationType: 'ticket', conversationId, taskKey, messageId }
 *     { type: 'task', taskKey }
 *     { type: 'bug', taskKey }           (the bug's page in Issues & Bugs)
 *     { type: 'test_case', caseKey }
 *     { type: 'meeting', meetingId }     (the meeting in Meetings)
 *     { type: 'meeting', meetingId, minutesDate }  (the meeting, with that date's minutes open)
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
  if (subject.type === 'bug') {
    return { name: 'bug', params: { bugKey: subject.taskKey } }
  }
  if (subject.type === 'test_case') {
    return { name: 'qa', params: { projectKey }, query: { case: subject.caseKey } }
  }
  if (subject.type === 'meeting') {
    const query = { meeting: subject.meetingId }
    if (subject.minutesDate) query.minutes = subject.minutesDate
    return { name: 'meetings', params: { projectKey }, query }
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
