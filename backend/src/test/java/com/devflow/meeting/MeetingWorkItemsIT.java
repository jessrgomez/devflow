package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Meeting-to-task linking. Demo data: Customer Portal (p-web) has the meetings "Daily standup"
 * (mtg-web-standup) and "Sprint review prep", the story WEB-142 (t-142), the task WEB-136 (t-136) and the bug WEB-147 (t-147,
 * assigned to Marcus, u-3); Payments API (p-pay) has PAY-58 (t-p58). Alex (u-1, a member) is on both;
 * Hana (u-6, a viewer) is on Customer Portal only.
 */
@RecordApplicationEvents
class MeetingWorkItemsIT extends ApiIntegrationTest {

    private static final String ITEMS = "/api/meetings/mtg-web-standup/work-items";

    @Autowired
    private ApplicationEvents events;

    private String link(String... taskIds) {
        return "{\"taskIds\": [" + java.util.Arrays.stream(taskIds).map(id -> "\"" + id + "\"")
                .collect(Collectors.joining(", ")) + "]}";
    }

    private List<String> linkedIds(String meetingId) {
        return jdbc.queryForList("select task_id from meeting_work_items where meeting_id = ? order by task_id",
                String.class, meetingId);
    }

    @Test
    void linksTasksAndBugsAndListsThem() throws Exception {
        postJson(ITEMS, link("t-142", "t-147"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].key", contains("WEB-142", "WEB-147")))
                .andExpect(jsonPath("$[0].type").value("story"))
                .andExpect(jsonPath("$[0].bugStatus").value(nullValue()))
                .andExpect(jsonPath("$[0].severity").value(nullValue()))
                .andExpect(jsonPath("$[1].type").value("bug"))
                .andExpect(jsonPath("$[1].bugStatus").exists())
                .andExpect(jsonPath("$[1].severity").exists())
                .andExpect(jsonPath("$[1].assigneeId").value("u-3"))
                .andExpect(jsonPath("$[1].dueDate").exists())
                .andExpect(jsonPath("$[1].linkedBy").value(MEMBER))
                .andExpect(jsonPath("$[1].linkedAt").exists());
        getJson(ITEMS).andExpect(status().isOk()).andExpect(jsonPath("$[*].key", contains("WEB-142", "WEB-147")));
        assertThat(linkedIds("mtg-web-standup")).containsExactly("t-142", "t-147");

        // One activity entry per item, its key as the target (so the feed can leave bugs out).
        getJson("/api/projects/p-web/activity?limit=2")
                .andExpect(jsonPath("$[*].action", contains("linked to meeting", "linked to meeting")))
                .andExpect(jsonPath("$[*].target", hasItem("WEB-147")))
                .andExpect(jsonPath("$[*].target", hasItem("WEB-142")))
                .andExpect(jsonPath("$[0].detail").value("Daily standup"));
        // Live: only the meeting's id goes out.
        assertThat(liveEventTypes()).contains("meeting.work_items");
        assertThat(events.stream(Record.class).map(String::valueOf)
                .filter(text -> text.startsWith("LiveEvent[type=meeting.work_items")))
                .allMatch(text -> text.contains("data={meetingId=mtg-web-standup}"));

        // Each item's assignee is told (not Alex about his own), once.
        List<Map<String, Object>> told = jdbc.queryForList("select user_id, target, excerpt from notifications"
                + " where type = 'meeting_work' order by target");
        assertThat(told).extracting(row -> row.get("target")).contains("WEB-147");
        assertThat(told).filteredOn(row -> "WEB-147".equals(row.get("target")))
                .extracting(row -> row.get("user_id"), row -> row.get("excerpt")).containsExactly(
                        org.assertj.core.groups.Tuple.tuple("u-3", "Daily standup"));
        // WEB-142 is Alex's own: nobody is told about their own action.
        assertThat(jdbc.queryForObject("select assignee_id from tasks where id = 't-142'", String.class))
                .isEqualTo(MEMBER);
        assertThat(told).noneMatch(row -> MEMBER.equals(row.get("user_id")));
        assertThat(told).noneMatch(row -> "WEB-142".equals(row.get("target")));
    }

    @Test
    void neverLinksTheSameItemTwice() throws Exception {
        postJson(ITEMS, link("t-142")).andExpect(status().isOk());
        int activityBefore = count("select count(*) from activity");
        int notificationsBefore = count("select count(*) from notifications");
        postJson(ITEMS, link("t-142", "t-142", " t-142 ")).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
        assertThat(linkedIds("mtg-web-standup")).containsExactly("t-142");
        assertThat(count("select count(*) from activity")).isEqualTo(activityBefore);
        assertThat(count("select count(*) from notifications")).isEqualTo(notificationsBefore);
    }

    @Test
    void aTaskAndABugListTheirMeetings() throws Exception {
        postJson(ITEMS, link("t-142", "t-147")).andExpect(status().isOk());
        postJson("/api/meetings/mtg-web-review/work-items", link("t-147")).andExpect(status().isOk());
        getJson("/api/tasks/t-142/meetings").andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mtg-web-standup")));
        getJson("/api/tasks/t-147/meetings").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].title", hasItem("Sprint review prep")))
                .andExpect(jsonPath("$[0].occurrences").isNotEmpty());
        getJson("/api/tasks/t-136/meetings").andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void unlinkingRemovesOnlyTheLink() throws Exception {
        postJson(ITEMS, link("t-142", "t-147")).andExpect(status().isOk());
        String taskBefore = jdbc.queryForMap("select * from tasks where id = 't-142'").toString();
        String bugBefore = jdbc.queryForMap("select * from bug_details where task_id = 't-147'").toString()
                + jdbc.queryForMap("select * from tasks where id = 't-147'");
        int messagesBefore = count("select count(*) from messages");
        int bugEventsBefore = count("select count(*) from bug_events");

        deleteRequest(ITEMS + "/t-142").andExpect(status().isNoContent());
        deleteRequest(ITEMS + "/t-147").andExpect(status().isNoContent());
        assertThat(linkedIds("mtg-web-standup")).isEmpty();
        assertThat(jdbc.queryForMap("select * from tasks where id = 't-142'").toString()).isEqualTo(taskBefore);
        assertThat(jdbc.queryForMap("select * from bug_details where task_id = 't-147'").toString()
                + jdbc.queryForMap("select * from tasks where id = 't-147'")).isEqualTo(bugBefore);
        assertThat(count("select count(*) from messages")).isEqualTo(messagesBefore);
        assertThat(count("select count(*) from bug_events")).isEqualTo(bugEventsBefore);
        getJson("/api/tasks/t-142").andExpect(status().isOk());
        getJson("/api/bugs/WEB-147").andExpect(status().isOk());
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("unlinked from meeting"))
                .andExpect(jsonPath("$[0].target").value("WEB-147"))
                .andExpect(jsonPath("$[0].detail").value("Daily standup"));
        assertThat(liveEventTypes().stream().filter("meeting.work_items"::equals).count()).isEqualTo(3);

        // Not linked (any more): 404.
        deleteRequest(ITEMS + "/t-142").andExpect(status().isNotFound());
    }

    @Test
    void rejectsUnknownMeetingsTasksAndBadRequests() throws Exception {
        getJson("/api/meetings/mtg-nowhere/work-items").andExpect(status().isNotFound());
        postJson("/api/meetings/mtg-nowhere/work-items", link("t-142")).andExpect(status().isNotFound());
        deleteRequest("/api/meetings/mtg-nowhere/work-items/t-142").andExpect(status().isNotFound());
        postJson(ITEMS, link("t-nowhere")).andExpect(status().isNotFound());
        deleteRequest(ITEMS + "/t-nowhere").andExpect(status().isNotFound());
        getJson("/api/tasks/t-nowhere/meetings").andExpect(status().isNotFound());

        postJson(ITEMS, "{\"taskIds\": []}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.taskIds").value("Choose at least one task or bug."));
        postJson(ITEMS, "{}").andExpect(status().isBadRequest());
        postJson(ITEMS, "{\"taskIds\": \"t-142\"}").andExpect(status().isBadRequest());
        String many = IntStream.range(0, 51).mapToObj(i -> "\"t-" + i + "\"").collect(Collectors.joining(","));
        postJson(ITEMS, "{\"taskIds\": [" + many + "]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.taskIds").value("Link at most 50 at a time."));
        assertThat(linkedIds("mtg-web-standup")).isEmpty();
    }

    @Test
    void linksAllOrNothing() throws Exception {
        // One unknown or other-project item: nothing of the request is linked.
        postJson(ITEMS, link("t-142", "t-nowhere")).andExpect(status().isNotFound());
        postJson(ITEMS, link("t-142", "t-p58")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.taskIds").value("Link work from Customer Portal only."));
        assertThat(linkedIds("mtg-web-standup")).isEmpty();
        assertThat(count("select count(*) from notifications where type = 'meeting_work'")).isZero();
    }

    @Test
    void viewersSeeLinkedWorkButDontChangeIt() throws Exception {
        postJson(ITEMS, link("t-142")).andExpect(status().isOk());
        actAs(VIEWER);
        getJson(ITEMS).andExpect(status().isOk()).andExpect(jsonPath("$[*].key", contains("WEB-142")));
        getJson("/api/tasks/t-142/meetings").andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("mtg-web-standup")));
        postJson(ITEMS, link("t-136")).andExpect(status().isForbidden());
        deleteRequest(ITEMS + "/t-142").andExpect(status().isForbidden());
        assertThat(linkedIds("mtg-web-standup")).containsExactly("t-142");
    }

    @Test
    void anotherProjectsWorkStaysOutOfReach() throws Exception {
        // Someone who can't see Payments API: its task is as good as unknown, and its meetings too.
        jdbc.update("delete from project_members where project_id = 'p-pay' and user_id = ?", MEMBER);
        // Members are an ordered list (position 0..n-1): close the gap Alex leaves.
        jdbc.update("update project_members set position = position - 1 where project_id = 'p-pay' order by position");
        postJson(ITEMS, link("t-p58")).andExpect(status().isNotFound());
        getJson("/api/tasks/t-p58/meetings").andExpect(status().isNotFound());
        postJson("/api/meetings/mtg-pay-sync/work-items", link("t-p58")).andExpect(status().isForbidden());
        getJson("/api/meetings/mtg-pay-sync/work-items").andExpect(status().isForbidden());
        assertThat(linkedIds("mtg-pay-sync")).isEmpty();
    }

    @Test
    void bugsStayHiddenFromPeopleWithoutIssuesAndBugs() throws Exception {
        postJson(ITEMS, link("t-142", "t-147")).andExpect(status().isOk());
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = ?",
                MEMBER);
        getJson(ITEMS).andExpect(jsonPath("$[*].key", contains("WEB-142")))
                .andExpect(jsonPath("$[*].key", not(hasItem("WEB-147"))));
        getJson("/api/tasks/t-147/meetings").andExpect(status().isNotFound());
        deleteRequest(ITEMS + "/t-147").andExpect(status().isNotFound());
        postJson("/api/meetings/mtg-web-review/work-items", link("t-147")).andExpect(status().isNotFound());
        assertThat(linkedIds("mtg-web-standup")).containsExactly("t-142", "t-147");

        // The activity feed leaves the bug's entries out too (its key is the entry's target).
        getJson("/api/projects/p-web/activity?limit=50")
                .andExpect(jsonPath("$[*].target", hasItem("WEB-142")))
                .andExpect(jsonPath("$[*].target", not(hasItem("WEB-147"))));

        // Without Meetings: no list, and a task shows no meetings.
        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);
        getJson(ITEMS).andExpect(status().isForbidden());
        getJson("/api/tasks/t-142/meetings").andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void aCancelledMeetingsLinksStayAsTheyAre() throws Exception {
        postJson(ITEMS, link("t-142")).andExpect(status().isOk());
        postEmpty("/api/meetings/mtg-web-standup/cancel").andExpect(status().isOk());
        postJson(ITEMS, link("t-136")).andExpect(status().isConflict());
        deleteRequest(ITEMS + "/t-142").andExpect(status().isConflict());
        getJson(ITEMS).andExpect(jsonPath("$[*].key", contains("WEB-142")));
        getJson("/api/tasks/t-142/meetings").andExpect(jsonPath("$[0].cancelledAt").exists());
    }

    @Test
    void theAssigneeCanTurnTheseNotificationsOff() throws Exception {
        jdbc.update("insert into notification_preferences (user_id, assigned, mentions, discussions, bug_updates,"
                + " meetings) values ('u-3', true, true, true, true, false)"
                + " on duplicate key update meetings = false");
        postJson(ITEMS, link("t-147")).andExpect(status().isOk());
        assertThat(count("select count(*) from notifications where type = 'meeting_work' and user_id = 'u-3'"))
                .isZero();
    }

    @Test
    void aBugsAssigneeWhoCantSeeBugsIsntTold() throws Exception {
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = 'u-3'");
        postJson(ITEMS, link("t-147")).andExpect(status().isOk());
        assertThat(count("select count(*) from notifications where type = 'meeting_work' and user_id = 'u-3'"))
                .isZero();
    }

    @Test
    void aMemberWhoMayNotScheduleMeetingsCantLinkWork() throws Exception {
        jdbc.update("update project_members set restrictions = 'meetings.manage' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);
        getJson(ITEMS).andExpect(status().isOk());
        postJson(ITEMS, link("t-142")).andExpect(status().isForbidden());
        deleteRequest(ITEMS + "/t-142").andExpect(status().isForbidden());
        assertThat(linkedIds("mtg-web-standup")).isEmpty();
    }

    @Test
    void aMeetingHoldsAtMostAHundredLinks() throws Exception {
        // 100 more tasks in Customer Portal, linked straight in the database.
        for (int i = 0; i < 100; i++) {
            jdbc.update("insert into tasks (id, project_id, task_number, task_key, title, type, status, priority,"
                    + " created_at, updated_at) values (?, 'p-web', ?, ?, 'Filler', 'task', 'todo', 'low',"
                    + " utc_timestamp(3), utc_timestamp(3))", "t-fill-" + i, 9000 + i, "WEB-" + (9000 + i));
            jdbc.update("insert into meeting_work_items (meeting_id, task_id, linked_by, linked_at)"
                    + " values ('mtg-web-standup', ?, 'u-1', utc_timestamp(3))", "t-fill-" + i);
        }
        postJson(ITEMS, link("t-142")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.taskIds").value("A meeting can have up to 100 linked items."));
        // Already linked ones still go through (nothing new).
        postJson(ITEMS, link("t-fill-0")).andExpect(status().isOk());
        assertThat(count("select count(*) from meeting_work_items where meeting_id = 'mtg-web-standup'")).isEqualTo(100);
    }

    @Test
    void theDatabaseKeepsOneLinkPerMeetingAndTask() throws Exception {
        postJson(ITEMS, link("t-142")).andExpect(status().isOk());
        boolean duplicateRefused;
        try {
            jdbc.update("insert into meeting_work_items (meeting_id, task_id, linked_by, linked_at)"
                    + " values ('mtg-web-standup', 't-142', 'u-1', utc_timestamp(3))");
            duplicateRefused = false;
        } catch (org.springframework.dao.DataAccessException expected) {
            duplicateRefused = true;
        }
        assertThat(duplicateRefused).isTrue();
    }

    /** The live event types published so far (LiveEvent is the live package's own: read from its record text). */
    private List<String> liveEventTypes() {
        return events.stream(Record.class).map(String::valueOf).filter(text -> text.startsWith("LiveEvent[type="))
                .map(text -> text.substring("LiveEvent[type=".length(), text.indexOf(','))).toList();
    }
}
