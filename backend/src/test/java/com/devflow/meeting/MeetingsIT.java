package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Scheduled meetings. Demo data (V15_1): Customer Portal's "Daily standup" (weekdays at 9:30 in
 * Manila, the whole project) and "Sprint review prep" (Thursdays at 14:00 in Berlin, for Sofia, Alex
 * and Priya, on its own link); Payments API's "Payments weekly sync" (Mondays at 10:00 in Manila).
 * Dates are in 2030 so they're always in the future: Monday 7 January 2030 is a weekday.
 */
@RecordApplicationEvents
class MeetingsIT extends ApiIntegrationTest {

    private static final String WEB_LINK = "https://meet.google.com/abc-defg-hij";

    @Autowired
    private ApplicationEvents events;

    @Autowired
    private MeetingReminders reminders;

    private static final String DESIGN_REVIEW = """
            {"title": " Design review ", "agenda": "Checkout flow", "startsAt": "2030-01-07T01:00:00Z",
             "timeZone": "Asia/Manila", "durationMinutes": 45, "repeat": "none", "allMembers": true}""";

    @Test
    void membersScheduleMeetingsForTheWholeProject() throws Exception {
        postJson("/api/projects/p-web/meetings", DESIGN_REVIEW)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Design review"))
                .andExpect(jsonPath("$.startsAt").value("2030-01-07T01:00:00.000Z"))
                .andExpect(jsonPath("$.timeZone").value("Asia/Manila"))
                .andExpect(jsonPath("$.repeat").value("none"))
                .andExpect(jsonPath("$.allMembers").value(true))
                .andExpect(jsonPath("$.url").doesNotExist())
                .andExpect(jsonPath("$.joinUrl").value(WEB_LINK))
                .andExpect(jsonPath("$.createdBy").value(MEMBER))
                .andExpect(jsonPath("$.version").value(0));

        // Everyone else on Customer Portal is invited, the viewer too (she sees Meetings).
        assertThat(jdbc.queryForList("select user_id from notifications where type = 'meeting_invite'"
                + " and message = 'invited you to' and target = 'Design review' order by user_id", String.class))
                .containsExactly("u-2", "u-3", "u-4", "u-5", "u-6");
        assertThat(jdbc.queryForMap("select kind, body, link_url from messages where conversation_id = 'c-web-general'"
                + " order by created_at desc limit 1"))
                .containsEntry("kind", "system")
                .containsEntry("body", "Alex Rivera scheduled “Design review”\n"
                        + "On Mon, Jan 7 at 9:00 AM (Asia/Manila), 45 min\nEveryone on the project is invited.")
                .containsEntry("link_url", WEB_LINK);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("scheduled meeting"))
                .andExpect(jsonPath("$[0].target").value("Design review"));
        assertThat(liveEventTypes()).contains("meeting.saved");
    }

    @Test
    void rejectsInvalidMeetingsWithTheFormsMessages() throws Exception {
        postJson("/api/projects/p-web/meetings", "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").value("Enter a title."))
                .andExpect(jsonPath("$.errors.startsAt").value("Choose a date and time."))
                .andExpect(jsonPath("$.errors.timeZone").value("Choose a time zone."))
                .andExpect(jsonPath("$.errors.durationMinutes").value("Choose a length between 5 minutes and 8 hours."))
                .andExpect(jsonPath("$.errors.repeat").value("Choose how often it repeats."));
        postJson("/api/projects/p-web/meetings", """
                {"title": "Hi", "startsAt": "2020-01-06T01:00:00Z", "timeZone": "+08:00", "durationMinutes": 600,
                 "repeat": "daily", "allMembers": false, "attendeeIds": [], "url": "https://evil.example/meet"}""")
                .andExpect(jsonPath("$.errors.title").value("Use at least 3 characters."))
                .andExpect(jsonPath("$.errors.startsAt").value("Choose a time that hasn’t passed."))
                .andExpect(jsonPath("$.errors.timeZone").value("Choose a time zone."))
                .andExpect(jsonPath("$.errors.repeat").value("Choose how often it repeats."))
                .andExpect(jsonPath("$.errors.attendeeIds").value("Choose who’s invited."))
                .andExpect(jsonPath("$.errors.url").value("Use a Google Meet, Microsoft Teams, Zoom or Jitsi link."));
        // Saturday 5 January 2030, 9:00 in Manila; and someone who isn't on the project.
        postJson("/api/projects/p-web/meetings", """
                {"title": "Standup", "startsAt": "2030-01-05T01:00:00Z", "timeZone": "Asia/Manila",
                 "durationMinutes": 15, "repeat": "weekdays", "allMembers": false, "attendeeIds": ["u-1", "u-7"]}""")
                .andExpect(jsonPath("$.errors.startsAt").value("A weekday meeting starts on a weekday."))
                .andExpect(jsonPath("$.errors.attendeeIds").value("Choose people from this project."));
        postJson("/api/projects/p-web/meetings", """
                {"title": "Standup", "startsAt": "next monday", "timeZone": "Asia/Manila", "durationMinutes": 15,
                 "repeat": "none"}""")
                .andExpect(jsonPath("$.errors.startsAt").value("Enter a valid date and time."));
        assertThat(count("select count(*) from meetings where project_id = 'p-web'")).isEqualTo(2);
    }

    @Test
    void viewersSeeMeetingsButDontScheduleThem() throws Exception {
        actAs(VIEWER);
        getJson("/api/projects/p-web/meetings?from=2030-01-07T00:00:00Z&to=2030-01-08T00:00:00Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mtg-web-standup")));
        postJson("/api/projects/p-web/meetings", DESIGN_REVIEW).andExpect(status().isForbidden());
        patchJson("/api/meetings/mtg-web-standup", "{\"title\": \"Changed\"}").andExpect(status().isForbidden());
        postEmpty("/api/meetings/mtg-web-standup/cancel").andExpect(status().isForbidden());

        // Without Meetings in a project (restricted), nothing of it.
        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web' and user_id = ?",
                MEMBER);
        getJson("/api/projects/p-web/meetings").andExpect(status().isForbidden());
        getJson("/api/meetings/mtg-web-standup").andExpect(status().isForbidden());
        getJson("/api/meetings/upcoming?from=2030-01-07T00:00:00Z&to=2030-01-08T00:00:00Z")
                .andExpect(jsonPath("$[*].projectId", not(hasItem("p-web"))));
    }

    @Test
    void listsOccurrencesInTheRangeAskedFor() throws Exception {
        getJson("/api/projects/p-web/meetings?from=2030-01-07T00:00:00Z&to=2030-01-09T00:00:00Z")
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("mtg-web-standup"))
                .andExpect(jsonPath("$[0].occurrences", contains("2030-01-07T01:30:00.000Z", "2030-01-08T01:30:00.000Z")));
        // Thursday: the review is at 14:00 in Berlin, 13:00 UTC in winter; sorted by time.
        getJson("/api/projects/p-web/meetings?from=2030-01-10T00:00:00Z&to=2030-01-11T00:00:00Z")
                .andExpect(jsonPath("$[*].id", contains("mtg-web-standup", "mtg-web-review")))
                .andExpect(jsonPath("$[1].occurrences", contains("2030-01-10T13:00:00.000Z")))
                .andExpect(jsonPath("$[1].joinUrl").value("https://meet.google.com/xyz-review-abc"))
                .andExpect(jsonPath("$[1].attendeeIds", contains("u-4", "u-1", "u-2")));

        getJson("/api/projects/p-web/meetings?from=2030-01-01T00:00:00Z&to=2030-04-01T00:00:00Z")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.to").value("Ask for at most 62 days at a time."));
        getJson("/api/projects/p-web/meetings?from=yesterday")
                .andExpect(jsonPath("$.errors.from").value("Use a date and time like 2026-12-07T00:00:00Z."));
        getJson("/api/meetings/mtg-web-standup")
                .andExpect(jsonPath("$.title").value("Daily standup"))
                .andExpect(jsonPath("$.occurrences").isNotEmpty());
    }

    @Test
    void upcomingListsYourMeetingsAcrossProjects() throws Exception {
        // Monday: Alex has the standup (Customer Portal) and the weekly sync (Payments API).
        getJson("/api/meetings/upcoming?from=2030-01-07T00:00:00Z&to=2030-01-08T00:00:00Z")
                .andExpect(jsonPath("$[*].id", contains("mtg-web-standup", "mtg-pay-sync")))
                .andExpect(jsonPath("$[1].occurrences", contains("2030-01-07T02:00:00.000Z")));
        // Thursday: the review is his too, not Marcus's (not invited).
        getJson("/api/meetings/upcoming?from=2030-01-10T00:00:00Z&to=2030-01-11T00:00:00Z")
                .andExpect(jsonPath("$[*].id", contains("mtg-web-standup", "mtg-web-review")));
        actAs("u-3");
        getJson("/api/meetings/upcoming?from=2030-01-10T00:00:00Z&to=2030-01-11T00:00:00Z")
                .andExpect(jsonPath("$[*].id", contains("mtg-web-standup")));
        getJson("/api/meetings/upcoming?from=2030-01-01T00:00:00Z&to=2030-01-20T00:00:00Z")
                .andExpect(jsonPath("$.errors.to").value("Ask for at most 14 days at a time."));
    }

    @Test
    void editsNotifyNewPeopleAndTimeChangesEveryone() throws Exception {
        actAs(MANAGER);
        patchWithVersion("/api/meetings/mtg-web-review", "0",
                "{\"attendeeIds\": [\"u-4\", \"u-1\", \"u-2\", \"u-3\"], \"startsAt\": \"2030-01-03T14:00:00Z\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.attendeeIds", contains("u-4", "u-1", "u-2", "u-3")))
                .andExpect(jsonPath("$.startsAt").value("2030-01-03T14:00:00.000Z"));
        assertThat(jdbc.queryForList("select user_id from notifications where type = 'meeting_invite'"
                + " and message = 'invited you to'", String.class)).containsExactly("u-3");
        assertThat(jdbc.queryForList("select user_id from notifications where type = 'meeting_invite'"
                + " and message = 'changed the time of' order by user_id", String.class)).containsExactly("u-1", "u-2");

        // Saved from an old version: refused, with the meeting as it is now.
        patchWithVersion("/api/meetings/mtg-web-review", "0", "{\"title\": \"Review prep\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.version").value(1));
        // Only the time can't be in the past; an old repeating meeting keeps its first start.
        patchJson("/api/meetings/mtg-web-standup", "{\"title\": \"Standup\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value("2026-11-02T01:30:00.000Z"));
        patchJson("/api/meetings/mtg-web-standup", "{\"startsAt\": \"2026-11-03T01:30:00Z\"}")
                .andExpect(jsonPath("$.errors.startsAt").value("Choose a time that hasn’t passed."));
    }

    @Test
    void cancellingEndsEveryOccurrence() throws Exception {
        postEmpty("/api/meetings/mtg-web-standup/cancel")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelledAt").exists())
                .andExpect(jsonPath("$.cancelledBy").value(MEMBER))
                .andExpect(jsonPath("$.occurrences").isEmpty());
        getJson("/api/projects/p-web/meetings?from=2030-01-07T00:00:00Z&to=2030-01-08T00:00:00Z")
                .andExpect(jsonPath("$").isEmpty());
        assertThat(jdbc.queryForObject("select body from messages where conversation_id = 'c-web-general'"
                + " order by created_at desc limit 1", String.class))
                .isEqualTo("Alex Rivera cancelled “Daily standup”, every occurrence of it.");
        assertThat(count("select count(*) from notifications where type = 'meeting_invite' and message = 'cancelled'"))
                .isEqualTo(5);

        patchJson("/api/meetings/mtg-web-standup", "{\"title\": \"Back again\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("“Daily standup” was cancelled, so it can’t be changed."));
        postEmpty("/api/meetings/mtg-web-standup/cancel").andExpect(status().isOk()); // nothing changes
        assertThat(reminders.sendDue(Instant.parse("2030-01-07T01:21:00Z"))).isZero();
    }

    @Test
    void remindersGoOutOnceTenMinutesBefore() throws Exception {
        // 9 minutes before Monday's standup: all six people on Customer Portal, its creator too.
        assertThat(reminders.sendDue(Instant.parse("2030-01-07T01:21:00Z"))).isEqualTo(6);
        assertThat(jdbc.queryForList("select distinct message from notifications where type = 'meeting_reminder'",
                String.class)).containsExactly("starts in 9 minutes");
        // Once only, however often the job runs.
        assertThat(reminders.sendDue(Instant.parse("2030-01-07T01:21:00Z"))).isZero();
        assertThat(reminders.sendDue(Instant.parse("2030-01-07T01:25:00Z"))).isZero();
        assertThat(count("select count(*) from meeting_reminders")).isEqualTo(1);
        // The occurrence has started: no late reminder (the 10:00 sync is still too far off).
        assertThat(reminders.sendDue(Instant.parse("2030-01-07T01:31:00Z"))).isZero();

        // Turned off in Settings > Notifications, or without Meetings: no reminder.
        actAs("u-2");
        patchJson("/api/me/preferences", "{\"meetings\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetings").value(false));
        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web' and user_id = 'u-3'");
        assertThat(reminders.sendDue(Instant.parse("2030-01-08T01:20:00Z"))).isEqualTo(4);
        assertThat(count("select count(*) from notifications where type = 'meeting_reminder' and user_id = 'u-2'"))
                .isEqualTo(1); // Monday's only
        assertThat(count("select count(*) from notifications where type = 'meeting_reminder' and user_id = 'u-3'"))
                .isEqualTo(1);
    }

    @Test
    void notificationPreferencesIncludeMeetings() throws Exception {
        getJson("/api/me/preferences").andExpect(jsonPath("$.meetings").value(true));
    }

    private ResultActions patchWithVersion(String url, String version, String json) throws Exception {
        return mvc.perform(patch(url).with(signedIn()).with(csrf()).header("If-Match", "\"" + version + "\"")
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** The live event types published so far (LiveEvent is the live package's own: read from its record text). */
    private java.util.List<String> liveEventTypes() {
        return events.stream(Record.class).map(String::valueOf).filter(text -> text.startsWith("LiveEvent[type="))
                .map(text -> text.substring("LiveEvent[type=".length(), text.indexOf(','))).toList();
    }
}
