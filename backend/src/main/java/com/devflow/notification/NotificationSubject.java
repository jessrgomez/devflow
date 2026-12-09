package com.devflow.notification;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * What a notification opens (see src/utils/notifications.js):
 *   { type: 'message', conversationType: 'channel', conversationId, channelName, messageId }
 *   { type: 'message', conversationType: 'ticket', conversationId, taskKey, messageId }
 *   { type: 'task', taskKey }
 *   { type: 'bug', taskKey }       opens the bug's page in Issues & Bugs
 *   { type: 'test_case', caseKey }
 *   { type: 'meeting', meetingId }  opens the meeting in Meetings
 *   { type: 'meeting', meetingId, minutesDate }  opens the meeting and that date's minutes
 * Fields that don't apply are left out of the JSON.
 */
@Embeddable
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotificationSubject(
        @Column(name = "subject_type") String type,
        @Column(name = "subject_conversation_type") String conversationType,
        @Column(name = "subject_conversation_id") String conversationId,
        @Column(name = "subject_channel_name") String channelName,
        @Column(name = "subject_task_key") String taskKey,
        @Column(name = "subject_message_id") String messageId,
        @Column(name = "subject_case_key") String caseKey,
        @Column(name = "subject_meeting_id") String meetingId,
        @Column(name = "subject_minutes_date") java.time.LocalDate minutesDate) {

    public static final String MESSAGE = "message";

    public static NotificationSubject channelMessage(String channelId, String channelName, String messageId) {
        return new NotificationSubject(MESSAGE, "channel", channelId, channelName, null, messageId, null, null, null);
    }

    public static NotificationSubject ticketMessage(String taskId, String taskKey, String messageId) {
        return new NotificationSubject(MESSAGE, "ticket", taskId, null, taskKey, messageId, null, null, null);
    }

    public static NotificationSubject task(String taskKey) {
        return new NotificationSubject("task", null, null, null, taskKey, null, null, null, null);
    }

    public static NotificationSubject bug(String taskKey) {
        return new NotificationSubject("bug", null, null, null, taskKey, null, null, null, null);
    }

    public static NotificationSubject meeting(String meetingId) {
        return new NotificationSubject("meeting", null, null, null, null, null, null, meetingId, null);
    }

    /** The meeting, with the minutes of this date open. */
    public static NotificationSubject minutes(String meetingId, java.time.LocalDate date) {
        return new NotificationSubject("meeting", null, null, null, null, null, null, meetingId, date);
    }
}
