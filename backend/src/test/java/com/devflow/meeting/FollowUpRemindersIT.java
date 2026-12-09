package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.devflow.ApiIntegrationTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Follow-up reminders. Demo data: Customer Portal (p-web) has "Sprint review prep" (mtg-web-review,
 * Europe/Berlin) and "Daily standup" (mtg-web-standup, Asia/Manila), both organized by Sofia (u-4). Alex
 * (u-1) is a member; Leo (u-7) is on no project. The job is off in tests: each test calls sendDue with
 * its own clock. Here the review prep met on Thu, Dec 3 2026 and its published minutes give Alex an
 * action item due Sun, Dec 20.
 */
class FollowUpRemindersIT extends ApiIntegrationTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final ZoneId MANILA = ZoneId.of("Asia/Manila");

    @Autowired
    private FollowUpReminders reminders;

    @BeforeEach
    void publishedMinutesWithAnActionItem() {
        jdbc.update("insert into meeting_minutes (id, meeting_id, occurrence_date, status, revision, draft, created_by,"
                + " created_at, updated_by, updated_at, published_by, published_at) values ('mm-fu', 'mtg-web-review',"
                + " '2026-12-03', 'published', 1, null, 'u-4', utc_timestamp(3), 'u-4', utc_timestamp(3), 'u-4',"
                + " utc_timestamp(3))");
        item("ai-fu-1", "Fix the saved-card flow on Safari", MEMBER, "2026-12-20", "open", null);
    }

    private void item(String id, String title, String owner, String due, String status, String taskId) {
        jdbc.update("insert into meeting_minutes_action_items (id, minutes_id, position, title, owner_id, due_date,"
                + " status, task_id) values (?, 'mm-fu', 0, ?, ?, ?, ?, ?)", id, title, owner, due, status, taskId);
    }

    private static Instant at(ZoneId zone, String date, int hour, int minute) {
        return ZonedDateTime.of(LocalDate.parse(date).atTime(hour, minute), zone).toInstant();
    }

    private List<Map<String, Object>> followUps(String userId) {
        return jdbc.queryForList("select message, target, excerpt, actor_id, subject_type, subject_meeting_id,"
                + " subject_minutes_date from notifications where user_id = ? and type = 'meeting_followup'"
                + " order by created_at", userId);
    }

    @Test
    void anActionItemIsRemindedTheDayBeforeAndWhenOverdueOnceEach() throws Exception {
        // The day before, but before 9:00 in Berlin: not yet.
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 8, 30))).isZero();
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 9, 5))).isEqualTo(1);
        List<Map<String, Object>> alex = followUps(MEMBER);
        assertThat(alex).hasSize(1);
        assertThat(alex.get(0)).containsEntry("message", "Action item due tomorrow")
                .containsEntry("target", "Fix the saved-card flow on Safari")
                .containsEntry("excerpt", "From Sprint review prep (Thu, Dec 3)")
                .containsEntry("actor_id", MANAGER)
                .containsEntry("subject_type", "meeting")
                .containsEntry("subject_meeting_id", "mtg-web-review");
        assertThat(alex.get(0).get("subject_minutes_date").toString()).isEqualTo("2026-12-03");
        // Once: later runs that day send nothing; the organizer isn't told before it's overdue.
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 18, 0))).isZero();
        assertThat(followUps(MANAGER)).isEmpty();

        // On the day itself: nothing. The day after, from 9:00: the owner and the organizer.
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-20", 12, 0))).isZero();
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-21", 8, 59))).isZero();
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-21", 9, 0))).isEqualTo(2);
        assertThat(followUps(MEMBER)).hasSize(2);
        assertThat(followUps(MEMBER).get(1)).containsEntry("message", "Action item overdue since Sun, Dec 20");
        assertThat(followUps(MANAGER)).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("excerpt", "For Alex Rivera · From Sprint review prep (Thu, Dec 3)"));
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-22", 9, 0))).isZero();

        // The owner sees it in their notifications, opening the minutes.
        actAs(MEMBER);
        getJson("/api/notifications").andExpect(jsonPath("$[0].type").value("meeting_followup"))
                .andExpect(jsonPath("$[0].subject.minutesDate").value("2026-12-03"));
    }

    @Test
    void aMissedOverdueReminderIsCaughtUpForAWeekOnly() {
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-30", 10, 0))).isZero();
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-26", 10, 0))).isEqualTo(2);
    }

    @Test
    void finishedFollowUpsAreLeftAlone() {
        jdbc.update("update meeting_minutes_action_items set status = 'done' where id = 'ai-fu-1'");
        item("ai-fu-2", "Cancelled one", MEMBER, "2026-12-20", "cancelled", null);
        item("ai-fu-3", "Nobody owns this", null, "2026-12-20", "open", null);
        // Linked to WEB-142: it follows the task, whatever its own status says.
        item("ai-fu-4", "Ship the invoice table", MEMBER, "2026-12-20", "open", "t-142");
        jdbc.update("update tasks set status = 'done' where id = 't-142'");
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 10, 0))).isZero();

        jdbc.update("update tasks set status = 'in_progress' where id = 't-142'");
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 10, 0))).isEqualTo(1);
        assertThat(followUps(MEMBER)).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("target", "Ship the invoice table"));
    }

    @Test
    void archivedMinutesAndCancelledMeetingsAreLeftAlone() {
        jdbc.update("update meeting_minutes set status = 'archived' where id = 'mm-fu'");
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 10, 0))).isZero();
        jdbc.update("update meeting_minutes set status = 'published' where id = 'mm-fu'");
        jdbc.update("update meetings set cancelled_at = utc_timestamp(3) where id = 'mtg-web-review'");
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 10, 0))).isZero();
    }

    @Test
    void peopleWhoTurnedMeetingNotificationsOffOrCantSeeMeetingsAreNotTold() {
        jdbc.update("insert into notification_preferences (user_id, meetings) values (?, false)", MEMBER);
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 10, 0))).isZero();
        // Claimed all the same: turning them back on doesn't bring the old one back.
        jdbc.update("update notification_preferences set meetings = true where user_id = ?", MEMBER);
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 11, 0))).isZero();

        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-21", 10, 0))).isEqualTo(1);
        assertThat(followUps(MEMBER)).isEmpty();
        assertThat(followUps(MANAGER)).hasSize(1);
    }

    @Test
    void aFollowUpMovedToAnotherDateIsRemindedAgain() {
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-19", 10, 0))).isEqualTo(1);
        jdbc.update("update meeting_minutes_action_items set due_date = '2026-12-23' where id = 'ai-fu-1'");
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-21", 10, 0))).isZero();
        assertThat(reminders.sendDue(at(BERLIN, "2026-12-22", 10, 0))).isEqualTo(1);
        assertThat(followUps(MEMBER)).hasSize(2);
    }

    @Test
    void anOpenStandupBlockerIsRemindedToWhoeverIsResponsible() {
        jdbc.update("update meetings set meeting_type = 'standup' where id = 'mtg-web-standup'");
        jdbc.update("insert into standup_blockers (id, meeting_id, occurrence_date, reported_by, description,"
                + " responsible_id, follow_up_date, created_at, updated_at) values ('sb-fu-1', 'mtg-web-standup',"
                + " '2026-12-14', 'u-1', 'Waiting on the payments API keys', null, '2026-12-16', utc_timestamp(3),"
                + " utc_timestamp(3))");
        jdbc.update("insert into standup_blockers (id, meeting_id, occurrence_date, reported_by, description,"
                + " responsible_id, follow_up_date, resolution, resolved_by, resolved_at, created_at, updated_at) values"
                + " ('sb-fu-2', 'mtg-web-standup', '2026-12-14', 'u-1', 'Already sorted', 'u-3', '2026-12-16',"
                + " 'Done', 'u-3', utc_timestamp(3), utc_timestamp(3), utc_timestamp(3))");

        // 9:00 in Manila is 1:00 UTC: the standup's own time zone decides.
        assertThat(reminders.sendDue(at(MANILA, "2026-12-15", 9, 0))).isEqualTo(1);
        assertThat(followUps(MEMBER)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("message", "Blocker follow-up due tomorrow")
                .containsEntry("target", "Waiting on the payments API keys")
                .containsEntry("subject_meeting_id", "mtg-web-standup")
                .containsEntry("subject_minutes_date", null));

        jdbc.update("update standup_blockers set responsible_id = 'u-2' where id = 'sb-fu-1'");
        assertThat(reminders.sendDue(at(MANILA, "2026-12-17", 9, 0))).isEqualTo(2);
        assertThat(followUps("u-2")).singleElement()
                .satisfies(row -> assertThat(row).containsEntry("message", "Blocker follow-up overdue since Wed, Dec 16"));
        assertThat(followUps(MANAGER)).hasSize(1);
        assertThat(followUps("u-3")).isEmpty();
    }

    @Test
    void theStageDependsOnTheLocalDayAndTime() {
        LocalDate due = LocalDate.parse("2026-12-20");
        assertThat(FollowUpReminders.stage(due, ZonedDateTime.of(due.minusDays(1).atTime(9, 0), BERLIN)))
                .isEqualTo(FollowUpReminders.DUE_SOON);
        assertThat(FollowUpReminders.stage(due, ZonedDateTime.of(due.minusDays(2).atTime(12, 0), BERLIN))).isNull();
        assertThat(FollowUpReminders.stage(due, ZonedDateTime.of(due.atTime(23, 0), BERLIN))).isNull();
        assertThat(FollowUpReminders.stage(due, ZonedDateTime.of(due.plusDays(2).atTime(1, 0), BERLIN)))
                .isEqualTo(FollowUpReminders.OVERDUE);
        assertThat(FollowUpReminders.stage(due, ZonedDateTime.of(due.plusDays(8).atTime(12, 0), BERLIN))).isNull();
    }
}
