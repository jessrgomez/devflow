package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Meeting history. Demo data: Customer Portal (p-web) has "Daily standup" (mtg-web-standup, weekdays
 * 01:30 UTC from Mon, Nov 2 2026, 15 min, everyone) and "Sprint review prep" (mtg-web-review,
 * Thursdays 13:00 UTC from Nov 5, 45 min, Sofia, Alex and Priya), both scheduled by Sofia (u-4) on
 * Oct 30 before the feed named meetings. Alex (u-1) is a member; Hana (u-6, the viewer) sees Meetings
 * but takes no part (EndpointSecurityIT checks someone on no project). Past meetings are asked for
 * before a fixed date. Requests that record entries are a few milliseconds apart, so the order is certain.
 */
class MeetingHistoryIT extends ApiIntegrationTest {

    /** Entries recorded in the same millisecond would come in either order. */
    private static void pause() throws InterruptedException {
        Thread.sleep(5);
    }

    @Test
    void aMeetingsHistoryShowsWhatChangedNewestFirstAndWhenItWasScheduled() throws Exception {
        actAs(MANAGER);
        patchJson("/api/meetings/mtg-web-review", """
                {"title": "Sprint review", "attendeeIds": ["u-4", "u-1", "u-6"], "agenda": "Demo 2.14"}""")
                .andExpect(status().isOk());
        pause();
        patchJson("/api/meetings/mtg-web-review", "{\"durationMinutes\": 60}").andExpect(status().isOk());
        pause();
        postJson("/api/meetings/mtg-web-review/work-items", "{\"taskIds\": [\"t-142\"]}").andExpect(status().isOk());

        actAs(MEMBER);
        getJson("/api/meetings/mtg-web-review/history")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingId").value("mtg-web-review"))
                .andExpect(jsonPath("$.entries[*].action", contains("linked to meeting", "updated meeting",
                        "updated meeting", "scheduled meeting")))
                .andExpect(jsonPath("$.entries[0].target").value("WEB-142"))
                .andExpect(jsonPath("$.entries[1].detail").value(
                        "moved to every Thursday at 2:00 PM (Europe/Berlin) from Nov 5, 1 h"))
                .andExpect(jsonPath("$.entries[2].actorId").value(MANAGER))
                .andExpect(jsonPath("$.entries[2].detail").value(
                        "renamed from “Sprint review prep”; invited Hana Kim; uninvited Priya Natarajan; edited the agenda"))
                // Scheduled before entries named their meeting: from the meeting itself.
                .andExpect(jsonPath("$.entries[3].actorId").value(MANAGER))
                .andExpect(jsonPath("$.entries[3].target").value("Sprint review"))
                .andExpect(jsonPath("$.entries[3].createdAt").value("2026-10-30T08:05:00.000Z"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        // Another meeting's history has none of it; the project feed still has it all.
        getJson("/api/meetings/mtg-web-standup/history")
                .andExpect(jsonPath("$.entries[*].action", contains("scheduled meeting")));
        getJson("/api/projects/p-web/activity?limit=3")
                .andExpect(jsonPath("$[*].action", contains("linked to meeting", "updated meeting", "updated meeting")));
    }

    @Test
    void aNewMeetingAndItsCancellationAreEntriesOfItsOwn() throws Exception {
        actAs(MANAGER);
        String id = JsonPath.read(postJson("/api/projects/p-web/meetings", """
                {"title": "Retro", "startsAt": "2030-01-07T01:00:00Z", "timeZone": "Asia/Manila",
                 "durationMinutes": 30, "repeat": "none", "allMembers": true}""")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        pause();
        postEmpty("/api/meetings/" + id + "/cancel").andExpect(status().isOk());
        getJson("/api/meetings/" + id + "/history")
                .andExpect(jsonPath("$.entries[*].action", contains("cancelled meeting", "scheduled meeting")))
                .andExpect(jsonPath("$.entries[1].detail").value("on Mon, Jan 7 at 9:00 AM (Asia/Manila), 30 min"));
        assertThat(count("select count(*) from activity where meeting_id = ?", id)).isEqualTo(2);
    }

    @Test
    void theHistoryComesAPageAtATime() throws Exception {
        actAs(MANAGER);
        for (String title : new String[] {"One", "Two", "Three"}) {
            patchJson("/api/meetings/mtg-web-standup", "{\"title\": \"" + title + "\"}").andExpect(status().isOk());
            pause();
        }
        String first = getJson("/api/meetings/mtg-web-standup/history?limit=2")
                .andExpect(jsonPath("$.entries[*].detail", contains("renamed from “Two”", "renamed from “One”")))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(first, "$.nextCursor");
        getJson("/api/meetings/mtg-web-standup/history?limit=2&before=" + cursor)
                .andExpect(jsonPath("$.entries[*].action", contains("updated meeting", "scheduled meeting")))
                .andExpect(jsonPath("$.entries[0].detail").value("renamed from “Daily standup”"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());

        getJson("/api/meetings/mtg-web-standup/history?before=yesterday").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.before").exists());
    }

    @Test
    void entriesAboutABugAreLeftOutForPeopleWhoDontSeeIssuesAndBugs() throws Exception {
        actAs(MANAGER);
        postJson("/api/meetings/mtg-web-review/work-items", "{\"taskIds\": [\"t-147\", \"t-142\"]}")
                .andExpect(status().isOk());
        actAs(MEMBER);
        getJson("/api/meetings/mtg-web-review/history").andExpect(jsonPath("$.entries[*].target", hasItem("WEB-147")));

        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = ?",
                MEMBER);
        getJson("/api/meetings/mtg-web-review/history")
                .andExpect(jsonPath("$.entries[*].target", not(hasItem("WEB-147"))))
                .andExpect(jsonPath("$.entries[*].target", hasItem("WEB-142")));
    }

    @Test
    void onlyPeopleWhoSeeTheProjectsMeetingsSeeItsHistory() throws Exception {
        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);
        getJson("/api/meetings/mtg-web-review/history").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/meetings/past").andExpect(status().isForbidden());
        actAs(null);
        getJson("/api/meetings/mtg-web-review/history").andExpect(status().isUnauthorized());
        actAs(MEMBER);
        getJson("/api/meetings/mtg-nope/history").andExpect(status().isNotFound());
    }

    @Test
    void entriesFromBeforeTheMigrationAreLinkedOnlyWhenTheTitleIsCertain() throws Exception {
        jdbc.update("insert into meetings (id, project_id, title, starts_at, time_zone, duration_minutes, repeat_rule,"
                + " all_members, created_by, created_at, updated_at) values ('mtg-twin', 'p-web', 'Twin', '2026-11-02',"
                + " 'UTC', 30, 'weekly', true, 'u-4', '2026-10-30', '2026-10-30'), ('mtg-twin-2', 'p-web', 'Twin',"
                + " '2026-11-03', 'UTC', 30, 'weekly', true, 'u-4', '2026-10-30', '2026-10-30')");
        String insert = "insert into activity (id, project_id, type, actor_id, action, target, detail, created_at)"
                + " values (?, 'p-web', ?, 'u-4', 'updated meeting', ?, null, ?)";
        jdbc.update(insert, "a-old-1", "meeting", "Sprint review prep", "2026-11-10 09:00:00");
        jdbc.update(insert, "a-old-2", "meeting", "Sprint review prep", "2026-10-01 09:00:00"); // before it existed
        jdbc.update(insert, "a-old-3", "meeting", "Twin", "2026-11-10 09:00:00"); // two meetings have that title
        jdbc.update(insert, "a-old-4", "meeting", "WEB-142", "2026-11-10 09:00:00");
        jdbc.update(insert, "a-old-5", "status_change", "Daily standup", "2026-11-10 09:00:00");

        String migration = Files.readString(Path.of("src/main/resources/db/migration/V23__meeting_history.sql"));
        jdbc.update(migration.substring(migration.indexOf("UPDATE activity")).replace(";", ""));

        assertThat(jdbc.queryForList("select id, meeting_id from activity where id like 'a-old-%' order by id"))
                .extracting(row -> row.get("id") + "=" + row.get("meeting_id"))
                .containsExactly("a-old-1=mtg-web-review", "a-old-2=null", "a-old-3=null", "a-old-4=null",
                        "a-old-5=null");
    }

    @Test
    void pastMeetingsAreListedNewestFirstWithTheirMinutesDecisionsAndActionItems() throws Exception {
        // Published minutes for the review of Thu, Nov 12, with one open item and one done; a draft for Nov 19.
        jdbc.update("insert into meeting_minutes (id, meeting_id, occurrence_date, status, revision, draft, created_by,"
                + " created_at, updated_by, updated_at, published_by, published_at) values ('mm-h1', 'mtg-web-review',"
                + " '2026-11-12', 'revised', 2, null, 'u-4', utc_timestamp(3), 'u-4', utc_timestamp(3), 'u-4',"
                + " utc_timestamp(3)), ('mm-h2', 'mtg-web-review', '2026-11-19', 'draft', 0, '{}', 'u-4',"
                + " utc_timestamp(3), 'u-4', utc_timestamp(3), null, null)");
        jdbc.update("insert into meeting_minutes_action_items (id, minutes_id, position, title, status) values"
                + " ('ai-h1', 'mm-h1', 0, 'Open one', 'open'), ('ai-h2', 'mm-h1', 1, 'Done one', 'done')");
        jdbc.update("insert into project_decisions (id, project_id, number, title, decided_on, decider_ids, source,"
                + " meeting_id, occurrence_date, minutes_id, minutes_revision, recorded_by, recorded_at, updated_by,"
                + " updated_at) values ('dec-h1', 'p-web', 1, 'Ship on Monday', '2026-11-12', '[]', 'minutes',"
                + " 'mtg-web-review', '2026-11-12', 'mm-h1', 1, 'u-4', utc_timestamp(3), 'u-4', utc_timestamp(3))");

        // Oct 21 to Nov 20: 14 standups (weekdays from Nov 2 to Nov 19) and 3 reviews; nothing earlier.
        String url = "/api/projects/p-web/meetings/past?before=2026-11-20T00:00:00Z";
        actAs(MEMBER);
        getJson(url)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(17)))
                .andExpect(jsonPath("$.nextBefore").doesNotExist())
                .andExpect(jsonPath("$.items[0].meetingId").value("mtg-web-review"))
                .andExpect(jsonPath("$.items[0].date").value("2026-11-19"))
                .andExpect(jsonPath("$.items[0].minutes.status").value("draft"))
                .andExpect(jsonPath("$.items[0].decisions").value(0))
                .andExpect(jsonPath("$.items[1].meetingId").value("mtg-web-standup"))
                .andExpect(jsonPath("$.items[1].date").value("2026-11-19"))
                .andExpect(jsonPath("$.items[1].meetingType").value("general"))
                .andExpect(jsonPath("$.items[1].minutes").doesNotExist())
                .andExpect(jsonPath("$.items[6].date").value("2026-11-12"))
                .andExpect(jsonPath("$.items[6].meetingId").value("mtg-web-review"))
                .andExpect(jsonPath("$.items[6].startsAt").value("2026-11-12T13:00:00.000Z"))
                .andExpect(jsonPath("$.items[6].minutes.status").value("published"))
                .andExpect(jsonPath("$.items[6].minutes.revision").value(2))
                .andExpect(jsonPath("$.items[6].decisions").value(1))
                .andExpect(jsonPath("$.items[6].actionItems").value(2))
                .andExpect(jsonPath("$.items[6].openActionItems").value(1))
                .andExpect(jsonPath("$.items[16].date").value("2026-11-02"));

        // Hana doesn't write minutes: no draft for her.
        actAs(VIEWER);
        getJson(url).andExpect(jsonPath("$.items[0].minutes").doesNotExist())
                .andExpect(jsonPath("$.items[6].minutes.status").value("published"));
    }

    @Test
    void cancelledMeetingsAreListedUntilTheyWereCancelled() throws Exception {
        // The standup series was cancelled on Wed, Nov 11 at 00:00 UTC: 7 standups took place before.
        jdbc.update("update meetings set cancelled_at = '2026-11-11 00:00:00', cancelled_by = 'u-4'"
                + " where id = 'mtg-web-standup'");
        // A one-off planning session on Nov 10, cancelled the day before.
        jdbc.update("insert into meetings (id, project_id, title, starts_at, time_zone, duration_minutes, repeat_rule,"
                + " all_members, created_by, created_at, updated_at, cancelled_at, cancelled_by) values ('mtg-plan',"
                + " 'p-web', 'Planning', '2026-11-10 10:00:00', 'UTC', 60, 'none', true, 'u-4', '2026-11-01',"
                + " '2026-11-09', '2026-11-09', 'u-4')");
        actAs(MEMBER);
        getJson("/api/projects/p-web/meetings/past?before=2026-11-20T00:00:00Z")
                .andExpect(jsonPath("$.items", hasSize(11)))
                .andExpect(jsonPath("$.items[?(@.meetingId == 'mtg-plan')].cancelled", contains(true)))
                .andExpect(jsonPath("$.items[?(@.meetingId == 'mtg-web-standup')]", hasSize(7)));

        getJson("/api/projects/p-web/meetings/past?before=soon").andExpect(status().isBadRequest());
    }

    @Test
    void anEmptyMonthIsSkippedToTheMeetingsBeforeIt() throws Exception {
        jdbc.update("insert into meetings (id, project_id, title, starts_at, time_zone, duration_minutes, repeat_rule,"
                + " all_members, created_by, created_at, updated_at) values ('mtg-kickoff', 'p-web', 'Kickoff',"
                + " '2026-06-01 08:00:00', 'UTC', 60, 'none', true, 'u-4', '2026-05-20', '2026-05-20')");
        actAs(MEMBER);
        getJson("/api/projects/p-web/meetings/past?before=2026-10-15T00:00:00Z")
                .andExpect(jsonPath("$.items[*].meetingId", contains("mtg-kickoff")))
                .andExpect(jsonPath("$.nextBefore").doesNotExist());
        getJson("/api/projects/p-web/meetings/past?before=2026-11-04T00:00:00Z")
                .andExpect(jsonPath("$.items[*].date", contains("2026-11-03", "2026-11-02")))
                .andExpect(jsonPath("$.nextBefore").value("2026-10-05T00:00:00.000Z"));
    }
}
