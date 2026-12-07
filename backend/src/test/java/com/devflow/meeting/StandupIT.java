package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Daily Standup. Demo data: "Daily standup" (mtg-web-standup) of Customer Portal (p-web) meets every
 * weekday for the whole project (six people; Sofia, u-4, scheduled it); here it's made a Daily Standup.
 * Alex (u-1) and Marcus (u-3) are members, Hana (u-6) a viewer. WEB-142 (t-142) and WEB-138 (t-138)
 * are tasks, WEB-147 (t-147) a bug; PAY-58 (t-p58) is in Payments API (Alex is on it, Hana isn't).
 */
@RecordApplicationEvents
class StandupIT extends ApiIntegrationTest {

    @Autowired
    private ApplicationEvents events;

    private static final String STANDUP = "/api/meetings/mtg-web-standup/standup";

    @BeforeEach
    void makeItAStandup() {
        jdbc.update("update meetings set meeting_type = 'standup' where id = 'mtg-web-standup'");
    }

    /** The standup's latest day up to today, as the API picks it. */
    private String today() throws Exception {
        return JsonPath.read(getJson(STANDUP).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(), "$.date");
    }

    private String mine(String day) {
        return STANDUP + "/" + day + "/mine";
    }

    @Test
    void postsYourOwnUpdateWithRealTasksAndChangesNoTask() throws Exception {
        String day = today();
        String taskBefore = jdbc.queryForMap("select * from tasks where id = 't-142'").toString();
        putJson(mine(day), "{\"yesterday\": \"Finished the table layout\", \"today\": \"Sorting\","
                + " \"notes\": \"Waiting on the API spec\", \"needsHelp\": true, \"completedTaskIds\": [\"t-142\"],"
                + " \"todayTaskIds\": [\"t-138\", \"t-138\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(day))
                .andExpect(jsonPath("$.canSeeAll").value(true))
                .andExpect(jsonPath("$.canSubmit").value(true))
                .andExpect(jsonPath("$.updates", hasSize(1)))
                .andExpect(jsonPath("$.updates[0].userId").value(MEMBER))
                .andExpect(jsonPath("$.updates[0].yesterday").value("Finished the table layout"))
                .andExpect(jsonPath("$.updates[0].needsHelp").value(true))
                .andExpect(jsonPath("$.updates[0].completedTasks[*].key", contains("WEB-142")))
                // The task's own status, as it is.
                .andExpect(jsonPath("$.updates[0].completedTasks[0].status").value("in_progress"))
                .andExpect(jsonPath("$.updates[0].todayTasks[*].key", contains("WEB-138")))
                .andExpect(jsonPath("$.updates[0].version").value(0))
                .andExpect(jsonPath("$.summary.participants").value(6))
                .andExpect(jsonPath("$.summary.submitted").value(1))
                .andExpect(jsonPath("$.summary.pending").value(5))
                .andExpect(jsonPath("$.summary.completedTasks").value(1))
                .andExpect(jsonPath("$.summary.plannedTasks").value(1))
                .andExpect(jsonPath("$.summary.needHelp").value(1))
                .andExpect(jsonPath("$.summary.needHelpIds", contains(MEMBER)));
        // Naming a task as completed doesn't complete it.
        assertThat(jdbc.queryForMap("select * from tasks where id = 't-142'").toString()).isEqualTo(taskBefore);
        assertThat(liveEventTypes()).contains("meeting.workflow");
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("posted a standup update in"))
                .andExpect(jsonPath("$[0].target").value("Daily standup"));

        // Editing it: still one update, a new version, no tasks left over.
        putJson(mine(day), "{\"today\": \"Sorting, then pagination\", \"completedTaskIds\": []}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updates", hasSize(1)))
                .andExpect(jsonPath("$.updates[0].today").value("Sorting, then pagination"))
                .andExpect(jsonPath("$.updates[0].completedTasks").isEmpty())
                .andExpect(jsonPath("$.updates[0].needsHelp").value(false))
                .andExpect(jsonPath("$.updates[0].version").value(1));
        assertThat(count("select count(*) from standup_updates")).isEqualTo(1);
        assertThat(count("select count(*) from standup_update_tasks")).isZero();
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("edited their standup update in"));

        // An outdated edit is refused, with the day as it is.
        mvc.perform(put(mine(day)).with(signedIn()).with(csrf()).header("If-Match", "\"0\"")
                        .contentType("application/json").content("{\"today\": \"Old\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.current.updates[0].version").value(1));
    }

    @Test
    void everyoneWritesOnlyTheirOwnUpdateAndTheDatabaseKeepsOnePerDay() throws Exception {
        String day = today();
        putJson(mine(day), "{\"today\": \"Alex's plan\"}").andExpect(status().isOk());
        actAs("u-3");
        putJson(mine(day), "{\"today\": \"Marcus's plan\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.updates", hasSize(2)));
        // Each wrote their own: Alex's is as he left it.
        assertThat(jdbc.queryForObject("select today from standup_updates where user_id = 'u-1'", String.class))
                .isEqualTo("Alex's plan");
        assertThatThrownBy(() -> jdbc.update("insert into standup_updates (id, meeting_id, occurrence_date, user_id,"
                + " submitted_at, updated_at) values ('su-dup', 'mtg-web-standup', ?, 'u-1', utc_timestamp(3),"
                + " utc_timestamp(3))", LocalDate.parse(day))).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void onlyInvitedPeopleWhoMayTakePartPostAndOthersSeeCountsOnly() throws Exception {
        String day = today();
        putJson(mine(day), "{\"today\": \"Plan\"}").andExpect(status().isOk());
        // Hana is invited (the whole project is) but a viewer: no "Take part in meetings".
        actAs(VIEWER);
        putJson(mine(day), "{\"today\": \"Hana's plan\"}").andExpect(status().isForbidden());
        getJson(STANDUP).andExpect(status().isOk()).andExpect(jsonPath("$.canSubmit").value(false))
                .andExpect(jsonPath("$.canSeeAll").value(true)).andExpect(jsonPath("$.updates", hasSize(1)));

        // Only Sofia and Alex invited now: Marcus (who may not schedule meetings here) sees counts only.
        jdbc.update("update meetings set all_members = false where id = 'mtg-web-standup'");
        jdbc.update("insert into meeting_attendees (meeting_id, position, user_id) values"
                + " ('mtg-web-standup', 0, 'u-4'), ('mtg-web-standup', 1, 'u-1')");
        jdbc.update("update project_members set restrictions = 'meetings.manage' where project_id = 'p-web'"
                + " and user_id = 'u-3'");
        actAs("u-3");
        putJson(mine(day), "{\"today\": \"Plan\"}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(StandupService.NOT_INVITED));
        getJson(STANDUP).andExpect(status().isOk())
                .andExpect(jsonPath("$.canSeeAll").value(false))
                .andExpect(jsonPath("$.canSubmit").value(false))
                .andExpect(jsonPath("$.updates").isEmpty())
                .andExpect(jsonPath("$.blockers").isEmpty())
                .andExpect(jsonPath("$.summary.participants").value(2))
                .andExpect(jsonPath("$.summary.submitted").value(1))
                .andExpect(jsonPath("$.summary.pendingIds").isEmpty());
        // Sofia, the organizer, sees everything.
        actAs(MANAGER);
        getJson(STANDUP).andExpect(jsonPath("$.canSeeAll").value(true)).andExpect(jsonPath("$.updates", hasSize(1)))
                .andExpect(jsonPath("$.summary.pendingIds", contains(MANAGER)));
    }

    @Test
    void checksTheTasksAndTheDay() throws Exception {
        String day = today();
        putJson(mine(day), "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.today").exists());
        putJson(mine(day), "{\"todayTaskIds\": [\"t-p58\"]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.todayTaskIds").value("Choose work from Customer Portal only."));
        putJson(mine(day), "{\"todayTaskIds\": [\"t-nope\"]}").andExpect(status().isNotFound());
        putJson(mine(day), "{\"today\": \"" + "x".repeat(2001) + "\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.today").exists());
        // At most 20 tasks of each kind.
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < 21; i++) {
            jdbc.update("insert into tasks (id, project_id, task_number, task_key, title, type, status, priority,"
                    + " created_at, updated_at) values (?, 'p-web', ?, ?, 'Filler', 'task', 'todo', 'low',"
                    + " utc_timestamp(3), utc_timestamp(3))", "t-fill-" + i, 9000 + i, "WEB-" + (9000 + i));
            ids.append(i == 0 ? "" : ", ").append("\"t-fill-").append(i).append("\"");
        }
        putJson(mine(day), "{\"completedTaskIds\": [" + ids + "]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.completedTaskIds").value("Choose at most 20."));
        // A day the standup doesn't meet on, a day to come, and nonsense.
        putJson(mine("2026-11-01"), "{\"today\": \"x\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.date").exists());
        putJson(mine(LocalDate.parse(day).plusDays(7).toString()), "{\"today\": \"x\"}")
                .andExpect(status().isBadRequest());
        getJson(STANDUP + "?date=yesterday").andExpect(status().isBadRequest());
        // Someone who can't see bugs can't name one.
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = 'u-1'");
        putJson(mine(day), "{\"todayTaskIds\": [\"t-147\"]}").andExpect(status().isNotFound());
    }

    @Test
    void blockersAreReportedTrackedAndResolved() throws Exception {
        String day = today();
        String follow = LocalDate.parse(day).plusDays(1).toString();
        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"Address API returns duplicates\","
                + " \"taskId\": \"t-147\", \"responsibleId\": \"u-3\", \"followUpDate\": \"" + follow + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.blockers", hasSize(1)))
                .andExpect(jsonPath("$.blockers[0].task.key").value("WEB-147"))
                .andExpect(jsonPath("$.blockers[0].responsibleId").value("u-3"))
                .andExpect(jsonPath("$.blockers[0].followUpDate").value(follow))
                .andExpect(jsonPath("$.summary.activeBlockers").value(1));
        String blockerId = jdbc.queryForObject("select id from standup_blockers", String.class);
        // Marcus is told, about the bug (its key as the target: someone without Issues & Bugs isn't told).
        assertThat(jdbc.queryForList("select user_id, type, target from notifications where type = 'meeting_action'"))
                .extracting(row -> row.get("user_id"), row -> row.get("target"))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("u-3", "WEB-147"));
        // The feed says who reported a blocker in which meeting, never what it says or which task.
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("reported a blocker in"))
                .andExpect(jsonPath("$[0].target").value("Daily standup"))
                .andExpect(jsonPath("$[0].detail").doesNotExist());

        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"\", \"followUpDate\": \"2020-01-01\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.description").exists())
                .andExpect(jsonPath("$.errors.followUpDate").exists());
        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"x\", \"responsibleId\": \"u-7\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.responsibleId").exists());

        // Resolving needs how; Marcus (responsible) resolves it; a viewer can't touch it.
        actAs(VIEWER);
        patchJson("/api/standup-blockers/" + blockerId, "{\"resolved\": true, \"resolution\": \"x\"}")
                .andExpect(status().isForbidden());
        actAs("u-3");
        patchJson("/api/standup-blockers/" + blockerId, "{\"resolved\": true}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.resolution").exists());
        patchJson("/api/standup-blockers/" + blockerId, "{\"resolved\": true, \"resolution\": \"Deduplicated in the"
                + " client\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.blockers[0].resolvedBy").value("u-3"))
                .andExpect(jsonPath("$.blockers[0].resolution").value("Deduplicated in the client"))
                .andExpect(jsonPath("$.summary.activeBlockers").value(0));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("resolved a blocker in"));
        // Reopening clears it.
        patchJson("/api/standup-blockers/" + blockerId, "{\"resolved\": false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.blockers[0].resolvedAt").doesNotExist());
        assertThat(jdbc.queryForMap("select resolution, resolved_by, resolved_at from standup_blockers"))
                .containsEntry("resolution", "").containsEntry("resolved_by", null).containsEntry("resolved_at", null);
    }

    @Test
    void reportingABlockerCreatesNoTaskOrBug() throws Exception {
        String day = today();
        int tasks = count("select count(*) from tasks");
        int bugs = count("select count(*) from bug_details");
        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"Blocked by the API\", \"taskId\": \"t-142\"}")
                .andExpect(status().isOk());
        assertThat(count("select count(*) from tasks")).isEqualTo(tasks);
        assertThat(count("select count(*) from bug_details")).isEqualTo(bugs);
        // A task of another project can't be named.
        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"x\", \"taskId\": \"t-p58\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.taskId").exists());
    }

    @Test
    void aUserIdInTheBodyIsIgnored() throws Exception {
        String day = today();
        putJson(mine(day), "{\"today\": \"Alex's plan\"}").andExpect(status().isOk());
        actAs("u-3");
        putJson(mine(day), "{\"userId\": \"u-1\", \"today\": \"Marcus pretending\"}").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select today from standup_updates where user_id = 'u-1'", String.class))
                .isEqualTo("Alex's plan");
        assertThat(jdbc.queryForObject("select today from standup_updates where user_id = 'u-3'", String.class))
                .isEqualTo("Marcus pretending");
    }

    @Test
    void whoeverIsResponsibleSeesTheirBlockerAndOtherProjectsCantTouchOne() throws Exception {
        String day = today();
        // Only Sofia and Alex invited; Priya (u-2) may not schedule meetings here, and is made responsible.
        jdbc.update("update meetings set all_members = false where id = 'mtg-web-standup'");
        jdbc.update("insert into meeting_attendees (meeting_id, position, user_id) values"
                + " ('mtg-web-standup', 0, 'u-4'), ('mtg-web-standup', 1, 'u-1')");
        jdbc.update("update project_members set restrictions = 'meetings.manage' where project_id = 'p-web'"
                + " and user_id = 'u-2'");
        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"Need test data\", \"responsibleId\": \"u-2\"}")
                .andExpect(status().isOk());
        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"Someone else's\"}").andExpect(status().isOk());
        String blockerId = jdbc.queryForObject("select id from standup_blockers where responsible_id = 'u-2'", String.class);
        actAs("u-2");
        getJson(STANDUP).andExpect(jsonPath("$.canSeeAll").value(false))
                .andExpect(jsonPath("$.blockers[*].description", contains("Need test data")));
        patchJson("/api/standup-blockers/" + blockerId, "{\"resolved\": true, \"resolution\": \"Seeded it\"}")
                .andExpect(status().isOk());
        // Hana isn't on Payments API: a blocker of its standup is out of her reach.
        jdbc.update("update meetings set meeting_type = 'standup' where id = 'mtg-pay-sync'");
        jdbc.update("insert into standup_blockers (id, meeting_id, occurrence_date, reported_by, description, created_at,"
                + " updated_at) values ('sb-pay', 'mtg-pay-sync', '2026-11-30', 'u-3', 'Payments only', utc_timestamp(3),"
                + " utc_timestamp(3))");
        actAs(VIEWER);
        patchJson("/api/standup-blockers/sb-pay", "{\"resolved\": true, \"resolution\": \"x\"}")
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select resolved_at from standup_blockers where id = 'sb-pay'", Object.class))
                .isNull();
    }

    @Test
    void aBlockersBugStaysHiddenFromPeopleWithoutIssuesAndBugs() throws Exception {
        String day = today();
        postJson(STANDUP + "/" + day + "/blockers", "{\"description\": \"Blocked\", \"taskId\": \"t-147\"}")
                .andExpect(status().isOk());
        actAs("u-3");
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = 'u-3'");
        getJson(STANDUP).andExpect(jsonPath("$.blockers[0].task").doesNotExist())
                .andExpect(jsonPath("$.blockers[0].taskHidden").value(true))
                .andExpect(jsonPath("$.blockers[0].description").value("Blocked"));
    }

    @Test
    void aCancelledStandupStaysReadableButClosed() throws Exception {
        String day = today();
        putJson(mine(day), "{\"today\": \"Plan\"}").andExpect(status().isOk());
        actAs(MANAGER);
        postEmpty("/api/meetings/mtg-web-standup/cancel").andExpect(status().isOk());
        actAs(MEMBER);
        getJson(STANDUP).andExpect(status().isOk()).andExpect(jsonPath("$.canSubmit").value(false))
                .andExpect(jsonPath("$.updates", hasSize(1)));
        putJson(mine(day), "{\"today\": \"More\"}").andExpect(status().isConflict());
    }

    @Test
    void onlyAStandupHasStandupUpdatesAndOtherProjectsStayOut() throws Exception {
        getJson("/api/meetings/mtg-web-review/standup").andExpect(status().isNotFound());
        jdbc.update("update meetings set meeting_type = 'standup' where id = 'mtg-pay-sync'");
        actAs(VIEWER); // not on Payments API
        getJson("/api/meetings/mtg-pay-sync/standup").andExpect(status().isForbidden());
        putJson("/api/meetings/mtg-pay-sync/standup/2026-12-07/mine", "{\"today\": \"x\"}")
                .andExpect(status().isForbidden());
        getJson("/api/meetings/mtg-nope/standup").andExpect(status().isNotFound());
        List<Map<String, Object>> rows = jdbc.queryForList("select * from standup_updates");
        assertThat(rows).isEmpty();
    }

    /** The live event types published so far (LiveEvent is the live package's own: read from its record text). */
    private List<String> liveEventTypes() {
        return events.stream(Record.class).map(String::valueOf).filter(text -> text.startsWith("LiveEvent[type="))
                .map(text -> text.substring("LiveEvent[type=".length(), text.indexOf(','))).toList();
    }
}
