package com.devflow.decision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The Project Decision Log. Demo data: Customer Portal (p-web) with Alex (u-1, a member, who may schedule
 * meetings by default), Sofia (u-4, a manager) and Hana (u-6, a viewer); Payments (p-pay) has its own
 * tasks (t-p58) and meeting (mtg-pay-sync); Leo (u-7) is on no project. WEB-142 (t-142) is a story,
 * WEB-147 (t-147) a bug. "Sprint review prep" (mtg-web-review) is a weekly meeting of Customer Portal.
 */
class DecisionLogIT extends ApiIntegrationTest {

    private static final String LOG = "/api/projects/p-web/decisions";

    private static String decision(String title, String extra) {
        return "{\"title\": \"" + title + "\", \"decidedOn\": \"2026-11-26\"" + (extra.isEmpty() ? "" : ", " + extra)
                + "}";
    }

    private String record(String body) throws Exception {
        String json = postJson(LOG, body).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        return JsonPath.read(json, "$.id");
    }

    private long version(String id) {
        return jdbc.queryForObject("select version from project_decisions where id = ?", Long.class, id);
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(signedIn()).with(csrf()));
    }

    private ResultActions edit(String id, String body, Long version) throws Exception {
        var request = put("/api/decisions/" + id).contentType(MediaType.APPLICATION_JSON).content(body);
        return send(version == null ? request : request.header("If-Match", "\"" + version + "\""));
    }

    private ResultActions changeStatus(String id, String body) throws Exception {
        return send(post("/api/decisions/" + id + "/status").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("If-Match", "\"" + version(id) + "\""));
    }

    @Test
    void aDecisionIsRecordedWithItsContextAndListed() throws Exception {
        String id = record(decision("Use Stripe for card payments", "\"rationale\": \"Lower fees, better SDK\","
                + " \"deciderIds\": [\"u-4\", \"u-1\"], \"taskIds\": [\"t-142\"], \"meetingId\": \"mtg-web-review\""));

        getJson("/api/decisions/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value(1))
                .andExpect(jsonPath("$.title").value("Use Stripe for card payments"))
                .andExpect(jsonPath("$.rationale").value("Lower fees, better SDK"))
                .andExpect(jsonPath("$.decidedOn").value("2026-11-26"))
                .andExpect(jsonPath("$.deciderIds", contains("u-4", "u-1")))
                .andExpect(jsonPath("$.source").value("manual"))
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.meetingTitle").value("Sprint review prep"))
                .andExpect(jsonPath("$.tasks[0].key").value("WEB-142"))
                .andExpect(jsonPath("$.recordedBy").value(MEMBER))
                .andExpect(jsonPath("$.canEdit").value(true))
                .andExpect(jsonPath("$.canEditText").value(true));
        record(decision("Freeze the release branch on Fridays", ""));

        getJson(LOG).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.canManage").value(true))
                .andExpect(jsonPath("$.items[*].number", contains(2, 1)));
        assertThat(count("select count(*) from activity where project_id = 'p-web' and type = 'meeting'"
                + " and action = 'recorded decision' and target = '#1'")).isEqualTo(1);
    }

    @Test
    void whatIsRecordedIsChecked() throws Exception {
        postJson(LOG, "{\"title\": \" \", \"decidedOn\": \"2999-01-01\", \"deciderIds\": [\"u-7\"],"
                + " \"meetingId\": \"mtg-pay-sync\", \"rationale\": \"" + "x".repeat(4001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").value("Say what was decided."))
                .andExpect(jsonPath("$.errors.decidedOn").value("A decision can’t be dated in the future."))
                .andExpect(jsonPath("$.errors.deciderIds").value("Choose people on this project."))
                .andExpect(jsonPath("$.errors.meetingId").value("Choose a meeting of Customer Portal."))
                .andExpect(jsonPath("$.errors.rationale").exists());
        postJson(LOG, decision("Ship it", "\"taskIds\": [\"t-p58\"]")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.taskIds").value("Link work from Customer Portal only."));
        postJson(LOG, decision("Ship it", "\"taskIds\": [\"t-nope\"]")).andExpect(status().isNotFound());
        postJson(LOG, "{\"title\": \"No date\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.decidedOn").value("Choose the date it was decided."));
        assertThat(count("select count(*) from project_decisions")).isZero();
    }

    @Test
    void onlyPeopleWhoScheduleMeetingsChangeTheLog() throws Exception {
        String id = record(decision("Use Stripe", ""));
        actAs(VIEWER);
        getJson(LOG).andExpect(status().isOk()).andExpect(jsonPath("$.canManage").value(false))
                .andExpect(jsonPath("$.items[0].canEdit").value(false));
        postJson(LOG, decision("Sneaky", "")).andExpect(status().isForbidden());
        edit(id, decision("Sneaky", ""), version(id)).andExpect(status().isForbidden());

        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'meetings.manage' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);
        postJson(LOG, decision("Sneaky", "")).andExpect(status().isForbidden());
        changeStatus(id, "{\"status\": \"reversed\", \"reason\": \"no\"}").andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select status from project_decisions where id = ?", String.class, id))
                .isEqualTo("active");
    }

    @Test
    void editsNeedTheVersionTheyStartedFrom() throws Exception {
        String id = record(decision("Use Stripe", ""));
        long loaded = version(id);
        edit(id, decision("Use Stripe Connect", "\"rationale\": \"Payouts too\""), null)
                .andExpect(status().isBadRequest());
        edit(id, decision("Use Stripe Connect", "\"rationale\": \"Payouts too\""), loaded)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Use Stripe Connect"))
                .andExpect(jsonPath("$.version").value(loaded + 1));
        edit(id, decision("Use Adyen", ""), loaded).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.title").value("Use Stripe Connect"));
    }

    @Test
    void aNewDecisionCanReplaceAnOlderOne() throws Exception {
        String old = record(decision("Release every two weeks", ""));
        String replacing = record(decision("Release every week", "\"supersedesId\": \"" + old + "\""));

        getJson("/api/decisions/" + old).andExpect(jsonPath("$.status").value("superseded"))
                .andExpect(jsonPath("$.supersededBy.number").value(2));
        getJson("/api/decisions/" + replacing).andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.supersedes[*].number", contains(1)));
        // Only an active decision can be replaced.
        postJson(LOG, decision("Release daily", "\"supersedesId\": \"" + old + "\"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.supersedesId").value("#1 is no longer active, so nothing can replace it."));
    }

    @Test
    void statusChangesFollowTheRules() throws Exception {
        String first = record(decision("Release every two weeks", ""));
        String second = record(decision("Release every week", ""));

        changeStatus(first, "{\"status\": \"reversed\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.reason").value("Say why the decision was reversed."));
        changeStatus(first, "{\"status\": \"withdrawn\"}").andExpect(status().isBadRequest());
        changeStatus(first, "{\"status\": \"nonsense\"}").andExpect(status().isBadRequest());
        changeStatus(first, "{\"status\": \"superseded\", \"supersededById\": \"" + first + "\"}")
                .andExpect(status().isBadRequest());
        changeStatus(first, "{\"status\": \"active\"}").andExpect(status().isConflict());

        changeStatus(first, "{\"status\": \"superseded\", \"supersededById\": \"" + second + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("superseded"))
                .andExpect(jsonPath("$.supersededBy.number").value(2));
        // No loops: #2 can't be replaced by the decision it replaced.
        changeStatus(second, "{\"status\": \"superseded\", \"supersededById\": \"" + first + "\"}")
                .andExpect(status().isBadRequest());
        changeStatus(second, "{\"status\": \"reversed\", \"reason\": \"The QA team can’t keep up\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("reversed"))
                .andExpect(jsonPath("$.statusReason").value("The QA team can’t keep up"))
                .andExpect(jsonPath("$.statusChangedBy").value(MEMBER));
        changeStatus(second, "{\"status\": \"active\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.statusReason").value(""));
    }

    @Test
    void theListIsFilteredOnTheServer() throws Exception {
        record(decision("Use Stripe for card payments", "\"rationale\": \"Lower fees\""));
        String reversed = record(decision("Release every week", ""));
        changeStatus(reversed, "{\"status\": \"reversed\", \"reason\": \"Too often\"}").andExpect(status().isOk());

        getJson(LOG + "?q=fees").andExpect(jsonPath("$.items[*].number", contains(1)));
        getJson(LOG + "?q=100%25").andExpect(jsonPath("$.items", hasSize(0)));
        getJson(LOG + "?status=reversed").andExpect(jsonPath("$.items[*].number", contains(2)));
        getJson(LOG + "?status=active,superseded").andExpect(jsonPath("$.items[*].number", contains(1)));
        getJson(LOG + "?source=minutes").andExpect(jsonPath("$.total").value(0));
        getJson(LOG + "?from=2026-11-27").andExpect(jsonPath("$.total").value(0));
        getJson(LOG + "?status=deleted").andExpect(status().isBadRequest());
        getJson(LOG + "?source=chat").andExpect(status().isBadRequest());
        getJson(LOG + "?from=yesterday").andExpect(status().isBadRequest());
    }

    @Test
    void linkedBugsStayHiddenFromPeopleWithoutIssuesAndBugsAndSurviveTheirEdits() throws Exception {
        assertThat(jdbc.queryForObject("select type from tasks where id = 't-147'", String.class)).isEqualTo("bug");
        String id = record(decision("Fix autocomplete before 2.14", "\"taskIds\": [\"t-142\", \"t-147\"]"));
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);

        getJson("/api/decisions/" + id).andExpect(jsonPath("$.tasks[*].key", contains("WEB-142")))
                .andExpect(jsonPath("$.hiddenTaskCount").value(1));
        postJson(LOG, decision("Sneaky", "\"taskIds\": [\"t-147\"]")).andExpect(status().isNotFound());
        edit(id, decision("Fix autocomplete before 2.14", "\"taskIds\": []"), version(id)).andExpect(status().isOk());
        assertThat(jdbc.queryForList("select task_id from project_decision_links where decision_id = ?", String.class,
                id)).containsExactly("t-147");
    }

    // ---------- From the minutes ----------

    private static final String MINUTES = "/api/meetings/mtg-web-review/minutes";

    /** The latest date the review prep has met (from the API, so the test doesn't depend on today). */
    private String meetingDate() throws Exception {
        String body = getJson(MINUTES).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> dates = JsonPath.read(body, "$.dates[*].date");
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Berlin"));
        return dates.stream().filter(day -> !LocalDate.parse(day).isAfter(today.minusDays(1))).findFirst()
                .orElseThrow();
    }

    private static String minutes(String decisions) {
        return """
                {"content": {"title": "Sprint review prep", "organizerId": "u-4", "attendeeIds": ["u-4", "u-1"],
                 "agenda": [], "discussion": [], "observations": [], "decisions": [%s], "actionItems": []}}"""
                .formatted(decisions);
    }

    private String minutesId(String date) {
        return jdbc.queryForObject("select id from meeting_minutes where meeting_id = 'mtg-web-review'"
                + " and occurrence_date = ?", String.class, date);
    }

    private ResultActions minutesAction(String date, String what) throws Exception {
        long version = jdbc.queryForObject("select version from meeting_minutes where id = ?", Long.class,
                minutesId(date));
        return send(post("/api/meeting-minutes/" + minutesId(date) + "/" + what).header("If-Match", "\"" + version + "\""));
    }

    private void saveDraft(String date, String body) throws Exception {
        long version = jdbc.queryForObject("select version from meeting_minutes where id = ?", Long.class,
                minutesId(date));
        send(put("/api/meeting-minutes/" + minutesId(date) + "/draft").contentType(MediaType.APPLICATION_JSON)
                .content(body).header("If-Match", "\"" + version + "\"")).andExpect(status().isOk());
    }

    private String idOf(int number) {
        return jdbc.queryForObject("select id from project_decisions where project_id = 'p-web' and number = ?",
                String.class, number);
    }

    @Test
    void publishedMinutesKeepTheLogInStep() throws Exception {
        actAs(MANAGER);
        String date = meetingDate();
        postJson(MINUTES + "/" + date, minutes("\"Ship 2.14 on Monday\", \"Freeze the branch on Friday\""))
                .andExpect(status().isCreated());
        // A draft isn't in the log.
        assertThat(count("select count(*) from project_decisions")).isZero();
        minutesAction(date, "publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.decisionNumbers", contains(1, 2)));

        getJson(LOG + "?source=minutes").andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[1].title").value("Ship 2.14 on Monday"))
                .andExpect(jsonPath("$.items[1].decidedOn").value(date))
                .andExpect(jsonPath("$.items[1].occurrenceDate").value(date))
                .andExpect(jsonPath("$.items[1].meetingTitle").value("Sprint review prep"))
                .andExpect(jsonPath("$.items[1].minutesRevision").value(1))
                .andExpect(jsonPath("$.items[1].deciderIds", contains("u-4", "u-1")))
                .andExpect(jsonPath("$.items[1].canEditText").value(false));

        // The minutes' text stays theirs; the rest can be added here.
        String ship = idOf(1);
        edit(ship, "{\"title\": \"Ship on Tuesday\"}", version(ship)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").exists());
        edit(ship, "{\"rationale\": \"Marketing launch\", \"deciderIds\": [\"u-4\"]}", version(ship))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Ship 2.14 on Monday"))
                .andExpect(jsonPath("$.rationale").value("Marketing launch"));

        // A revision drops one decision and adds another: dropped is withdrawn, never deleted.
        minutesAction(date, "revise").andExpect(status().isOk());
        saveDraft(date, minutes("\"Ship 2.14 on Monday\", \"Hotfix the date picker first\""));
        minutesAction(date, "publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.decisionNumbers", contains(1, 3)));
        String freeze = idOf(2);
        getJson("/api/decisions/" + freeze).andExpect(jsonPath("$.status").value("withdrawn"))
                .andExpect(jsonPath("$.statusReason").value("Removed in revision 2 of the minutes."))
                .andExpect(jsonPath("$.canEdit").value(false));
        getJson("/api/decisions/" + idOf(1)).andExpect(jsonPath("$.rationale").value("Marketing launch"));
        getJson("/api/decisions/" + idOf(3)).andExpect(jsonPath("$.minutesRevision").value(2));
        changeStatus(freeze, "{\"status\": \"active\"}").andExpect(status().isConflict());
        edit(freeze, "{\"rationale\": \"x\"}", version(freeze)).andExpect(status().isConflict());

        // Back in a later revision: the same entry is active again (no duplicate).
        minutesAction(date, "revise").andExpect(status().isOk());
        saveDraft(date, minutes("\"Ship 2.14 on Monday\", \"Hotfix the date picker first\","
                + " \"Freeze the branch on Friday\""));
        minutesAction(date, "publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.decisionNumbers", contains(1, 3, 2)));
        getJson("/api/decisions/" + freeze).andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.statusReason").value(""));
        assertThat(count("select count(*) from project_decisions")).isEqualTo(3);
        assertThat(count("select count(*) from activity where action like 'logged % from the minutes of'"
                + " or action like 'logged a decision from the minutes of'")).isEqualTo(3);
        assertThat(count("select count(*) from activity where action = 'withdrew a decision removed from the minutes of'"))
                .isEqualTo(1);
    }

    @Test
    void minutesWithoutDecisionsLeaveTheLogAlone() throws Exception {
        actAs(MANAGER);
        String date = meetingDate();
        postJson(MINUTES + "/" + date, minutes("")).andExpect(status().isCreated());
        minutesAction(date, "publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.decisionNumbers", hasSize(0)));
        getJson(MINUTES + "/" + date).andExpect(jsonPath("$.published.content.decisions", hasSize(0)));
        assertThat(count("select count(*) from project_decisions")).isZero();
        getJson("/api/decisions/dec-nope").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("This decision doesn’t exist."));
    }
}
