package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Minutes of Meeting. Demo data: Customer Portal (p-web) has "Sprint review prep" (mtg-web-review: weekly,
 * Thursdays 14:00 in Berlin, organized by Sofia, u-4, a manager; inviting Sofia, Alex, u-1, and Priya,
 * u-2; with four agenda topics). Marcus (u-3) is a member who isn't invited; Hana (u-6) is a viewer.
 * Members may schedule meetings (meetings.manage) by default; tests that need someone who only takes
 * part take it away. The dates come from the API, so the tests don't depend on today's date.
 */
class MeetingMinutesIT extends ApiIntegrationTest {

    private static final String MEETING = "/api/meetings/mtg-web-review/minutes";
    private static final String MARCUS = "u-3";
    private static final String VIEWER_MESSAGE = "Your workspace role can see your projects but not make changes.";
    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n".getBytes(StandardCharsets.US_ASCII);

    /** The latest date the review prep has met. */
    private String date;

    @BeforeEach
    void pickADate() throws Exception {
        actAs(MANAGER);
        String body = getJson(MEETING).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> dates = JsonPath.read(body, "$.dates[*].date");
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Berlin"));
        date = dates.stream().filter(day -> !LocalDate.parse(day).isAfter(today.minusDays(1))).findFirst().orElseThrow();
    }

    private static String content(String decisions, String items) {
        return """
                {"content": {"title": "Sprint review prep", "startTime": "14:00", "endTime": "14:45",
                 "organizerId": "u-4", "attendeeIds": ["u-4", "u-1", "u-2"], "objectives": "Agree what ships in 2.14",
                 "agenda": [{"title": "Review the previous sprint", "notes": "2.13 shipped"}],
                 "discussion": ["Invoice history is ready for QA"], "observations": [],
                 "decisions": [%s], "actionItems": [%s], "nextMeetingNote": ""}}""".formatted(decisions, items);
    }

    private static String item(String title, String owner) {
        return "{\"title\": \"" + title + "\", \"ownerId\": " + (owner == null ? "null" : "\"" + owner + "\"")
                + ", \"priority\": \"high\", \"dueDate\": \"2026-12-20\", \"status\": \"open\"}";
    }

    private ResultActions create(String body) throws Exception {
        return postJson(MEETING + "/" + date, body);
    }

    private String minutesId() {
        return jdbc.queryForObject("select id from meeting_minutes where meeting_id = 'mtg-web-review'"
                + " and occurrence_date = ?", String.class, date);
    }

    private long version() {
        return jdbc.queryForObject("select version from meeting_minutes where id = ?", Long.class, minutesId());
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request.with(signedIn()).with(csrf()));
    }

    private ResultActions saveDraft(String body, Long version) throws Exception {
        var request = put("/api/meeting-minutes/" + minutesId() + "/draft").contentType(MediaType.APPLICATION_JSON)
                .content(body);
        return send(version == null ? request : request.header("If-Match", "\"" + version + "\""));
    }

    private ResultActions action(String what) throws Exception {
        return send(post("/api/meeting-minutes/" + minutesId() + "/" + what).header("If-Match", "\"" + version() + "\""));
    }

    /** Created and published by Sofia, with an action item for Marcus. */
    private void published() throws Exception {
        actAs(MANAGER);
        create(content("\"Ship 2.14 on Monday\"", item("Fix the saved-card flow", MARCUS))).andExpect(status().isCreated());
        action("publish").andExpect(status().isOk());
    }

    private void restrict(String userId) {
        jdbc.update("update project_members set restrictions = 'meetings.manage' where project_id = 'p-web'"
                + " and user_id = ?", userId);
    }

    @Test
    void newMinutesStartFromTheMeeting() throws Exception {
        getJson(MEETING + "/" + date + "/template").andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Sprint review prep"))
                .andExpect(jsonPath("$.date").value(date))
                .andExpect(jsonPath("$.timeZone").value("Europe/Berlin"))
                .andExpect(jsonPath("$.startTime").value("14:00"))
                .andExpect(jsonPath("$.endTime").value("14:45"))
                .andExpect(jsonPath("$.organizerId").value(MANAGER))
                .andExpect(jsonPath("$.attendeeIds", hasItems("u-4", "u-1", "u-2")))
                .andExpect(jsonPath("$.agenda[*].title", hasItem("Review the previous sprint")))
                .andExpect(jsonPath("$.agenda", hasSize(4)));
        getJson(MEETING).andExpect(jsonPath("$.canWrite").value(true)).andExpect(jsonPath("$.canManage").value(true))
                .andExpect(jsonPath("$.dates[*].date", hasItem(date)));
    }

    @Test
    void aDraftIsPublishedAndRevisedWithoutLosingAnyVersion() throws Exception {
        create(content("\"Ship 2.14 on Monday\"", "")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("draft"))
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.draft.title").value("Sprint review prep"))
                .andExpect(jsonPath("$.draft.date").value(date))
                .andExpect(jsonPath("$.published").value(nullValue()))
                .andExpect(jsonPath("$.permissions.canPublish").value(true));
        create(content("", "")).andExpect(status().isConflict());

        // A viewer doesn't see a draft at all.
        actAs(VIEWER);
        getJson(MEETING + "/" + date).andExpect(status().isNotFound());
        getJson(MEETING).andExpect(jsonPath("$.dates[?(@.date == '" + date + "')].minutes", contains(nullValue())));

        actAs(MANAGER);
        saveDraft(content("\"Ship 2.14 on Monday\", \"Refunds move to 2.15\"", ""), version())
                .andExpect(status().isOk()).andExpect(jsonPath("$.draft.decisions", hasSize(2)));
        saveDraft(content("\"Stale\"", ""), 0L).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"));
        action("publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("published"))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.draft").value(nullValue()))
                .andExpect(jsonPath("$.published.revision").value(1))
                .andExpect(jsonPath("$.published.content.decisions", hasSize(2)))
                .andExpect(jsonPath("$.revisions", hasSize(1)));

        // A published version is never overwritten: changing it means a revision.
        saveDraft(content("\"Overwrite\"", ""), version()).andExpect(status().isConflict());
        action("revise").andExpect(status().isOk())
                .andExpect(jsonPath("$.revisionInProgress").value(true))
                .andExpect(jsonPath("$.draft.decisions", hasSize(2)))
                .andExpect(jsonPath("$.published.revision").value(1));
        action("revise").andExpect(status().isConflict());
        saveDraft(content("\"Ship 2.14 on Tuesday\"", ""), version()).andExpect(status().isOk())
                .andExpect(jsonPath("$.published.content.decisions", hasSize(2)));
        action("publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("revised"))
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.revisions[*].revision", contains(2, 1)));
        getJson("/api/meeting-minutes/" + minutesId() + "/revisions/1").andExpect(status().isOk())
                .andExpect(jsonPath("$.content.decisions", contains("Ship 2.14 on Monday", "Refunds move to 2.15")))
                .andExpect(jsonPath("$.publishedBy").value(MANAGER));
        getJson("/api/meeting-minutes/" + minutesId() + "/revisions/3").andExpect(status().isNotFound());

        // Now the viewer reads the latest, and the history.
        actAs(VIEWER);
        getJson(MEETING + "/" + date).andExpect(status().isOk())
                .andExpect(jsonPath("$.published.content.decisions", contains("Ship 2.14 on Tuesday")))
                .andExpect(jsonPath("$.draft").value(nullValue()))
                .andExpect(jsonPath("$.permissions.canRevise").value(false));
        getJson("/api/meeting-minutes/" + minutesId() + "/revisions/1").andExpect(status().isOk());
        // Publishing also updates the Decision Log (the new decision logged, the two removed ones withdrawn)
        // in the same instant: the three newest entries, in any order.
        getJson("/api/projects/p-web/activity?limit=3")
                .andExpect(jsonPath("$[*].action", hasItems("revised the minutes of",
                        "logged a decision from the minutes of", "withdrew 2 decisions removed from the minutes of")))
                .andExpect(jsonPath("$[*].target", contains("Sprint review prep", "Sprint review prep",
                        "Sprint review prep")));
    }

    @Test
    void publishingTellsPeopleOnceAndPostsTheLinkInTheProjectGroup() throws Exception {
        create(content("\"Ship\"", item("Fix the saved-card flow", MARCUS))).andExpect(status().isCreated());
        saveDraft(content("\"Ship it\"", item("Fix the saved-card flow", MARCUS)), version()).andExpect(status().isOk());
        assertThat(count("select count(*) from notifications where type in ('meeting_minutes', 'meeting_action')"))
                .as("drafts tell nobody").isZero();
        action("publish").andExpect(status().isOk());

        List<Map<String, Object>> told = jdbc.queryForList("select user_id, type, message, excerpt from notifications"
                + " where type in ('meeting_minutes', 'meeting_action') order by user_id");
        // Marcus gets his action item (not also the general one); Alex and Priya the minutes; Sofia nothing.
        assertThat(told).extracting(row -> row.get("user_id") + " " + row.get("type") + " " + row.get("message"))
                .containsExactly("u-1 meeting_minutes published the minutes of",
                        "u-2 meeting_minutes published the minutes of",
                        "u-3 meeting_action assigned you an action item in");
        assertThat(told.get(2)).containsEntry("excerpt", "Fix the saved-card flow");

        Map<String, Object> message = jdbc.queryForMap("select body, link_url, kind from messages"
                + " order by created_at desc limit 1");
        assertThat(message.get("kind")).isEqualTo("system");
        assertThat((String) message.get("body")).contains("published the minutes of “Sprint review prep”");
        assertThat(message.get("link_url")).isEqualTo("/meetings/WEB?meeting=mtg-web-review&minutes=" + date);

        // A revision: Marcus isn't told again about the same item; Priya, newly assigned, gets her item.
        action("revise").andExpect(status().isOk());
        String itemId = jdbc.queryForObject("select id from meeting_minutes_action_items", String.class);
        saveDraft(content("\"Ship it\"", "{\"id\": \"" + itemId + "\", \"title\": \"Fix the saved-card flow\","
                + " \"ownerId\": \"u-3\", \"priority\": \"high\", \"status\": \"open\"}, " + item("Retest on Safari", "u-2")),
                version()).andExpect(status().isOk());
        action("publish").andExpect(status().isOk());
        assertThat(jdbc.queryForList("select concat(user_id, ' ', message) from notifications where type in"
                + " ('meeting_minutes', 'meeting_action') order by created_at, user_id", String.class)).containsExactly(
                        "u-1 published the minutes of", "u-2 published the minutes of",
                        "u-3 assigned you an action item in", "u-1 revised the minutes of",
                        "u-2 assigned you an action item in");
    }

    @Test
    void onlyWritersWriteAndOnlyTheOrganizerOrAManagerPublishes() throws Exception {
        actAs(VIEWER);
        create(content("", "")).andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(VIEWER_MESSAGE));
        getJson(MEETING + "/" + date + "/template").andExpect(status().isForbidden());
        getJson(MEETING).andExpect(jsonPath("$.canWrite").value(false));

        // Marcus, without meetings.manage and not invited: no.
        restrict(MARCUS);
        actAs(MARCUS);
        create(content("", "")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", startsWith("Only the organizer, the people invited")));

        // Alex, invited, without meetings.manage: writes, but doesn't publish or archive.
        restrict(MEMBER);
        actAs(MEMBER);
        create(content("\"Ship\"", "")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.permissions.canEdit").value(true))
                .andExpect(jsonPath("$.permissions.canPublish").value(false));
        saveDraft(content("\"Ship it\"", ""), version()).andExpect(status().isOk());
        action("publish").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail", startsWith("Only the organizer or someone who schedules meetings")));
        assertThat(count("select count(*) from meeting_minutes_revisions")).isZero();

        actAs(MANAGER);
        action("publish").andExpect(status().isOk());
        actAs(MEMBER);
        action("archive").andExpect(status().isForbidden());
        action("revise").andExpect(status().isOk()); // writers may start a revision

        // Another project's meeting: out of reach.
        actAs(VIEWER);
        assertThat(getJson("/api/meetings/mtg-pay-sync/minutes").andReturn().getResponse().getStatus()).isIn(403, 404);
    }

    @Test
    void actionItemsLinkTasksOfTheProjectAndTrackTheirProgress() throws Exception {
        String linked = "{\"title\": \"Finish invoice history\", \"ownerId\": \"u-1\", \"priority\": \"medium\","
                + " \"status\": \"open\", \"taskId\": \"t-142\"}";
        String otherProject = "{\"title\": \"Refund rounding\", \"priority\": \"low\", \"status\": \"open\","
                + " \"taskId\": \"t-p58\"}";
        // Another project's task: Alex, who sees both projects, is told it's another project's; Sofia, who
        // doesn't see it, gets the same answer as for a task that doesn't exist.
        create(content("", otherProject)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['actionItems.0.taskId']")
                        .value("This task doesn’t exist, or you can’t see it."));
        actAs(MEMBER);
        create(content("", otherProject)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['actionItems.0.taskId']").value("Choose work from Customer Portal only."));
        actAs(MANAGER);
        int tasksBefore = count("select count(*) from tasks");
        create(content("", linked + ", " + item("Fix the saved-card flow", MARCUS))).andExpect(status().isCreated());
        action("publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.tasks['t-142'].key").value("WEB-142"))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].canUpdate").value(false)); // follows its task
        assertThat(count("select count(*) from tasks")).as("the minutes create no task").isEqualTo(tasksBefore);
        String linkedId = jdbc.queryForObject("select id from meeting_minutes_action_items where task_id = 't-142'",
                String.class);
        String ownId = jdbc.queryForObject("select id from meeting_minutes_action_items where task_id is null",
                String.class);

        // Marcus, the owner, marks his item done without a new revision; Hana can't.
        actAs(MARCUS);
        send(patch("/api/meeting-minutes/" + minutesId() + "/action-items/" + ownId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"done\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].status").value("done"))
                .andExpect(jsonPath("$.items[1].statusUpdatedBy").value(MARCUS))
                .andExpect(jsonPath("$.revision").value(1));
        send(patch("/api/meeting-minutes/" + minutesId() + "/action-items/" + ownId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"finished\"}"))
                .andExpect(status().isBadRequest());
        send(patch("/api/meeting-minutes/" + minutesId() + "/action-items/" + linkedId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"done\"}"))
                .andExpect(status().isConflict());
        actAs(VIEWER);
        send(patch("/api/meeting-minutes/" + minutesId() + "/action-items/" + ownId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"open\"}"))
                .andExpect(status().isForbidden());

        // A revision starts from the progress now.
        actAs(MANAGER);
        action("revise").andExpect(status().isOk()).andExpect(jsonPath("$.draft.actionItems[1].status").value("done"))
                .andExpect(jsonPath("$.draft.actionItems[1].id").value(ownId));
    }

    @Test
    void archivedMinutesAreReadOnlyAndStillThere() throws Exception {
        published();
        action("archive").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("archived"))
                .andExpect(jsonPath("$.permissions.canRevise").value(false))
                .andExpect(jsonPath("$.permissions.canArchive").value(false));
        action("revise").andExpect(status().isConflict());
        action("archive").andExpect(status().isConflict());
        saveDraft(content("", ""), version()).andExpect(status().isConflict());
        String itemId = jdbc.queryForObject("select id from meeting_minutes_action_items", String.class);
        actAs(MARCUS);
        send(patch("/api/meeting-minutes/" + minutesId() + "/action-items/" + itemId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"done\"}"))
                .andExpect(status().isConflict());
        actAs(VIEWER);
        getJson(MEETING + "/" + date).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("archived"));
        mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export").with(signedIn())).andExpect(status().isOk());
    }

    @Test
    void aDraftCanBeDeletedAndARevisionDiscarded() throws Exception {
        create(content("", "")).andExpect(status().isCreated());
        actAs(VIEWER);
        send(delete("/api/meeting-minutes/" + minutesId() + "/draft")).andExpect(status().isForbidden());
        actAs(MANAGER);
        send(delete("/api/meeting-minutes/" + minutesId() + "/draft").header("If-Match", "\"" + version() + "\""))
                .andExpect(status().isNoContent());
        assertThat(count("select count(*) from meeting_minutes")).isZero();

        published();
        action("revise").andExpect(status().isOk());
        send(delete("/api/meeting-minutes/" + minutesId() + "/draft").header("If-Match", "\"" + version() + "\""))
                .andExpect(status().isNoContent());
        getJson(MEETING + "/" + date).andExpect(jsonPath("$.revisionInProgress").value(false))
                .andExpect(jsonPath("$.status").value("published"))
                .andExpect(jsonPath("$.published.revision").value(1));
        send(delete("/api/meeting-minutes/" + minutesId() + "/draft").header("If-Match", "\"" + version() + "\""))
                .andExpect(status().isConflict());
        // Changes need the version they were made from.
        send(delete("/api/meeting-minutes/" + minutesId() + "/draft")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['If-Match']").exists());
        send(post("/api/meeting-minutes/" + minutesId() + "/archive")).andExpect(status().isBadRequest());
    }

    @Test
    void progressMadeDuringARevisionIsKeptWhenItsPublished() throws Exception {
        published();
        action("revise").andExpect(status().isOk());
        String itemId = jdbc.queryForObject("select id from meeting_minutes_action_items", String.class);
        actAs(MARCUS);
        send(patch("/api/meeting-minutes/" + minutesId() + "/action-items/" + itemId)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\": \"done\"}")).andExpect(status().isOk());
        actAs(MANAGER);
        // Archiving now would throw the revision away: refused.
        action("archive").andExpect(status().isConflict());
        action("publish").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("done"))
                .andExpect(jsonPath("$.items[0].statusUpdatedBy").value(MARCUS))
                .andExpect(jsonPath("$.published.content.actionItems[0].status").value("done"));
    }

    @Test
    void anItemIdFromOtherMinutesIsNotTakenOver() throws Exception {
        published();
        String foreign = jdbc.queryForObject("select id from meeting_minutes_action_items", String.class);
        String body = getJson(MEETING).andReturn().getResponse().getContentAsString();
        List<String> dates = JsonPath.read(body, "$.dates[*].date");
        String other = dates.get(dates.indexOf(date) + 1);
        postJson(MEETING + "/" + other, content("", "{\"id\": \"" + foreign + "\", \"title\": \"Copied\","
                + " \"priority\": \"low\", \"status\": \"open\"}")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.draft.actionItems[0].id", org.hamcrest.Matchers.not(foreign)));
    }

    @Test
    void peopleWhoCantWriteDontSeeARevisionInProgress() throws Exception {
        published();
        action("revise").andExpect(status().isOk());
        actAs(VIEWER);
        getJson(MEETING + "/" + date).andExpect(jsonPath("$.revisionInProgress").value(false))
                .andExpect(jsonPath("$.draft").value(nullValue()))
                .andExpect(jsonPath("$.updatedBy").value(MANAGER));
        getJson(MEETING).andExpect(jsonPath("$.dates[?(@.date == '" + date + "')].minutes.revisionInProgress",
                contains(false)));
    }

    @Test
    void minutesExportAsPdfAndWord() throws Exception {
        published();
        byte[] pdf = mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export?format=pdf").with(signedIn()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", startsWith("attachment")))
                .andExpect(header().string("Content-Disposition", containsString("Sprint review prep minutes " + date)))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        byte[] docx = mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export?format=docx").with(signedIn()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(OfficeFileCheck.isClean("docx", docx)).isTrue();
        mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export?format=xls").with(signedIn()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export?revision=5").with(signedIn()))
                .andExpect(status().isNotFound());

        // A draft: for its writers only.
        action("revise").andExpect(status().isOk());
        mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export?draft=true").with(signedIn()))
                .andExpect(status().isOk());
        actAs(VIEWER);
        mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export?draft=true").with(signedIn()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/meeting-minutes/" + minutesId() + "/export").with(signedIn())).andExpect(status().isOk());
    }

    @Test
    void minutesDocumentsAreUploadedForADateByTheOrganizerOrAManager() throws Exception {
        String documents = MEETING + "/" + date + "/documents";
        mvc.perform(multipart(documents).file(new MockMultipartFile("files", "minutes.pdf", "application/pdf", PDF))
                        .with(signedIn()).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dates[?(@.date == '" + date + "')].files[0].name", contains("minutes.pdf")))
                .andExpect(jsonPath("$.dates[?(@.date == '" + date + "')].files[0].category", contains("minutes")));
        // Listed with the minutes, not in Attachments.
        getJson("/api/meetings/mtg-web-review/attachments").andExpect(jsonPath("$.attachments").isEmpty());
        assertThat(jdbc.queryForList("select concat(user_id, ' ', message) from notifications"
                + " where type = 'meeting_minutes' order by user_id", String.class))
                .containsExactly("u-1 uploaded the minutes of", "u-2 uploaded the minutes of");

        mvc.perform(multipart(documents).file(new MockMultipartFile("files", "old.doc", "application/msword",
                        new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0})).with(signedIn()).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['files.0']").value(
                        "old.doc is an old Word file (.doc), which can’t be checked for macros. Save it as .docx or PDF."));
        mvc.perform(multipart(documents).file(new MockMultipartFile("files", "photo.png", "image/png",
                        new byte[] {(byte) 0x89, 'P', 'N', 'G'})).with(signedIn()).with(csrf()))
                .andExpect(status().isBadRequest());

        // The same file can also be one of the meeting's attachments.
        mvc.perform(multipart("/api/meetings/mtg-web-review/attachments").file(new MockMultipartFile("files", "minutes.pdf",
                        "application/pdf", PDF)).with(signedIn()).with(csrf()))
                .andExpect(status().isCreated());
        String fileId = jdbc.queryForObject("select id from meeting_attachments where category = 'minutes'", String.class);
        restrict(MEMBER);
        actAs(MEMBER); // invited, but neither the organizer nor a meetings manager
        mvc.perform(multipart(documents).file(new MockMultipartFile("files", "mine.pdf", "application/pdf",
                        "%PDF-1.4 mine".getBytes(StandardCharsets.US_ASCII))).with(signedIn()).with(csrf()))
                .andExpect(status().isForbidden());
        deleteRequest("/api/meeting-attachments/" + fileId).andExpect(status().isForbidden());
        actAs(MANAGER);
        deleteRequest("/api/meeting-attachments/" + fileId).andExpect(status().isNoContent());

        // Archived minutes keep their documents as they are.
        published();
        mvc.perform(multipart(documents).file(new MockMultipartFile("files", "signed.pdf", "application/pdf",
                        "%PDF-1.4 signed".getBytes(StandardCharsets.US_ASCII))).with(signedIn()).with(csrf()))
                .andExpect(status().isCreated());
        action("archive").andExpect(status().isOk());
        mvc.perform(multipart(documents).file(new MockMultipartFile("files", "late.pdf", "application/pdf",
                        "%PDF-1.4 late".getBytes(StandardCharsets.US_ASCII))).with(signedIn()).with(csrf()))
                .andExpect(status().isConflict());
        String signed = jdbc.queryForObject("select id from meeting_attachments where name = 'signed.pdf'", String.class);
        deleteRequest("/api/meeting-attachments/" + signed).andExpect(status().isConflict());
    }

    @Test
    void minutesBelongToADateTheMeetingMetAndACancelledMeetingsStayAsTheyAre() throws Exception {
        String notAMeetingDay = LocalDate.parse(date).plusDays(1).toString(); // a Friday
        postJson(MEETING + "/" + notAMeetingDay, content("", "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.date", containsString("doesn’t meet on")));
        postJson(MEETING + "/not-a-date", content("", "")).andExpect(status().isBadRequest());

        published();
        jdbc.update("update meetings set cancelled_at = utc_timestamp(3), cancelled_by = 'u-4'"
                + " where id = 'mtg-web-review'");
        getJson(MEETING + "/" + date).andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.canRevise").value(false));
        action("revise").andExpect(status().isConflict());
        actAs(VIEWER);
        action("revise").andExpect(status().isForbidden()); // refused before being told it was cancelled
    }
}
