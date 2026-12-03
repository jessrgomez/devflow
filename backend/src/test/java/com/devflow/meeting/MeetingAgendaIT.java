package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Meeting agendas: ordered items (title, details, minutes) saved with their meeting, by create and
 * PATCH. Demo data (V16_1): "Sprint review prep" (mtg-web-review, Customer Portal) has four items,
 * "Payments weekly sync" (mtg-pay-sync, Payments API) two, "Daily standup" none. Hana (the viewer) is
 * on Customer Portal and Field Service App, not Payments API.
 */
@RecordApplicationEvents
class MeetingAgendaIT extends ApiIntegrationTest {

    @Autowired
    private ApplicationEvents events;

    private static final String MEETING = """
            {"title": "Sprint planning", "startsAt": "2030-01-07T01:00:00Z", "timeZone": "Asia/Manila",
             "durationMinutes": 60, "repeat": "none", "allMembers": true%s}""";

    private static String meeting(String agendaItems) {
        return MEETING.formatted(agendaItems == null ? "" : ", \"agendaItems\": " + agendaItems);
    }

    private List<Map<String, Object>> rows(String meetingId) {
        return jdbc.queryForList("select position, title, description, duration_minutes from meeting_agenda_items"
                + " where meeting_id = ? order by position", meetingId);
    }

    @Test
    void aMeetingNeedsNoAgenda() throws Exception {
        String id = idOf(postJson("/api/projects/p-web/meetings", meeting(null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agendaItems").isEmpty()));
        String emptyList = idOf(postJson("/api/projects/p-web/meetings", meeting("[]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agendaItems").isEmpty()));
        assertThat(rows(id)).isEmpty();
        assertThat(rows(emptyList)).isEmpty();
        getJson("/api/meetings/mtg-web-standup").andExpect(jsonPath("$.agendaItems").isEmpty());
    }

    @Test
    void schedulesAMeetingWithItsAgendaInOrder() throws Exception {
        String one = idOf(postJson("/api/projects/p-web/meetings", meeting("""
                [{"title": "  Review the previous sprint  ", "description": "", "durationMinutes": 10}]"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agendaItems", hasSize(1)))
                .andExpect(jsonPath("$.agendaItems[0].title").value("Review the previous sprint")));
        assertThat(rows(one)).hasSize(1);

        String id = idOf(postJson("/api/projects/p-web/meetings", meeting("""
                [{"title": "Review the previous sprint", "description": " What shipped ", "durationMinutes": 10},
                 {"title": "Discuss pending tasks", "durationMinutes": 15},
                 {"title": "Assign development tasks", "description": "Who takes what", "durationMinutes": null},
                 {"title": "Review blockers"}]"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agendaItems[*].title", contains("Review the previous sprint",
                        "Discuss pending tasks", "Assign development tasks", "Review blockers")))
                .andExpect(jsonPath("$.agendaItems[0].description").value("What shipped"))
                .andExpect(jsonPath("$.agendaItems[1].description").value(""))
                .andExpect(jsonPath("$.agendaItems[2].durationMinutes").value(nullValue()))
                .andExpect(jsonPath("$.agendaItems[3].durationMinutes").value(nullValue())));

        // Stored in that order, positions 0..3, and the same when read back (as after a refresh).
        assertThat(rows(id)).extracting(row -> row.get("position")).containsExactly(0, 1, 2, 3);
        assertThat(rows(id)).extracting(row -> row.get("duration_minutes")).containsExactly(10, 15, null, null);
        getJson("/api/meetings/" + id)
                .andExpect(jsonPath("$.agendaItems[*].title", contains("Review the previous sprint",
                        "Discuss pending tasks", "Assign development tasks", "Review blockers")));
        getJson("/api/projects/p-web/meetings?from=2030-01-07T00:00:00Z&to=2030-01-08T00:00:00Z")
                .andExpect(jsonPath("$[?(@.id == '" + id + "')].agendaItems[0].durationMinutes").value(10));
    }

    @Test
    void editsAddRemoveAndReorderItemsAsOneList() throws Exception {
        // The demo review has four items; send them reordered, one changed, one removed, one added.
        getJson("/api/meetings/mtg-web-review")
                .andExpect(jsonPath("$.agendaItems[*].title", contains("Review the previous sprint",
                        "Discuss pending tasks", "Assign development tasks", "Review blockers")));
        actAs(MANAGER);
        events.clear();
        int notificationsBefore = count("select count(*) from notifications");
        patchWithVersion("/api/meetings/mtg-web-review", "0", """
                {"agendaItems": [
                  {"title": "Review blockers", "description": "Safari saved-card flow", "durationMinutes": 5},
                  {"title": "Review the previous sprint", "description": "What shipped in 2.13", "durationMinutes": 15},
                  {"title": "Plan the demo", "description": "", "durationMinutes": 20},
                  {"title": "Discuss pending tasks", "description": "", "durationMinutes": 15}]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.agendaItems[*].title", contains("Review blockers", "Review the previous sprint",
                        "Plan the demo", "Discuss pending tasks")))
                .andExpect(jsonPath("$.agendaItems[1].durationMinutes").value(15))
                .andExpect(jsonPath("$.agendaItems[1].description").value("What shipped in 2.13"));
        assertThat(rows("mtg-web-review")).extracting(row -> row.get("position")).containsExactly(0, 1, 2, 3);
        assertThat(rows("mtg-web-review")).extracting(row -> row.get("title")).containsExactly("Review blockers",
                "Review the previous sprint", "Plan the demo", "Discuss pending tasks");

        // Changing only the agenda tells nobody; it's in the activity feed and goes out live.
        assertThat(count("select count(*) from notifications")).isEqualTo(notificationsBefore);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("updated meeting"))
                .andExpect(jsonPath("$[0].target").value("Sprint review prep"));
        assertThat(liveEventTypes()).contains("meeting.saved");

        // Other changes leave the agenda as it is.
        patchJson("/api/meetings/mtg-web-review", "{\"title\": \"Sprint review\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.agendaItems", hasSize(4)));

        // Deleting items: down to one, then none.
        patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": [{\"title\": \"Plan the demo\"}]}")
                .andExpect(jsonPath("$.agendaItems[*].title", contains("Plan the demo")));
        patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": []}").andExpect(status().isOk())
                .andExpect(jsonPath("$.agendaItems").isEmpty());
        assertThat(rows("mtg-web-review")).isEmpty();
        assertThat(count("select count(*) from meetings where id = 'mtg-web-review'")).isEqualTo(1);
    }

    @Test
    void rejectsInvalidItemsWithTheFormsMessages() throws Exception {
        postJson("/api/projects/p-web/meetings", meeting("""
                [{"title": "   ", "durationMinutes": 0},
                 {"title": "%s", "description": "%s", "durationMinutes": -5},
                 {"title": "Fine", "durationMinutes": 481},
                 {"title": "Half", "durationMinutes": 12.5},
                 {"title": "Text", "durationMinutes": "10"}]""".formatted("t".repeat(121), "d".repeat(1001))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['agendaItems.0.title']").value("Enter a title for this item."))
                .andExpect(jsonPath("$.errors['agendaItems.0.durationMinutes']").value("Use between 1 and 480 minutes."))
                .andExpect(jsonPath("$.errors['agendaItems.1.title']").value("Keep the title under 120 characters."))
                .andExpect(jsonPath("$.errors['agendaItems.1.description']")
                        .value("Keep the details under 1000 characters."))
                .andExpect(jsonPath("$.errors['agendaItems.1.durationMinutes']").value("Use between 1 and 480 minutes."))
                .andExpect(jsonPath("$.errors['agendaItems.2.durationMinutes']").value("Use between 1 and 480 minutes."))
                .andExpect(jsonPath("$.errors['agendaItems.3.durationMinutes']").value("Enter whole minutes, like 10."))
                .andExpect(jsonPath("$.errors['agendaItems.4.durationMinutes']").value("Enter whole minutes, like 10."));

        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 21; i++) {
            many.append(i == 0 ? "" : ",").append("{\"title\": \"Item ").append(i).append("\"}");
        }
        postJson("/api/projects/p-web/meetings", meeting(many + "]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.agendaItems").value("An agenda can have up to 20 items."));

        // Not a list of objects: the body itself is refused (as for any field of the wrong type).
        for (String wrong : List.of("\"Review\"", "[\"Review\"]")) {
            postJson("/api/projects/p-web/meetings", meeting(wrong))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_request"));
        }
        // Items with values of the wrong type.
        for (String wrong : List.of("[null]", "[{\"title\": 5}]", "[{\"title\": \"Ok\", \"description\": []}]")) {
            postJson("/api/projects/p-web/meetings", meeting(wrong))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.agendaItems").value("This value has the wrong type."));
            patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": " + wrong + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.agendaItems").value("This value has the wrong type."));
        }
        patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": [{\"title\": \"\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['agendaItems.0.title']").value("Enter a title for this item."));
        patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": null}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.agendaItems").value("This value has the wrong type."));

        // Nothing was saved.
        assertThat(count("select count(*) from meetings where title = 'Sprint planning'")).isZero();
        assertThat(rows("mtg-web-review")).hasSize(4);
    }

    @Test
    void acceptsItemsRightAtTheLimits() throws Exception {
        StringBuilder twenty = new StringBuilder("[");
        for (int i = 0; i < 20; i++) {
            twenty.append(i == 0 ? "" : ",").append("{\"title\": \"Item ").append(i).append("\"}");
        }
        String id = idOf(postJson("/api/projects/p-web/meetings", meeting(twenty + "]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.agendaItems", hasSize(20))));
        patchJson("/api/meetings/" + id, """
                {"agendaItems": [{"title": "%s", "description": "%s", "durationMinutes": 1},
                                 {"title": "Last", "durationMinutes": 480},
                                 {"title": "Ten", "durationMinutes": 10.0}]}"""
                .formatted("t".repeat(120), "d".repeat(1000)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agendaItems[*].durationMinutes", contains(1, 480, 10)));
        // A whole number too big for an int is out of range, as the form says; null is no agenda on create.
        patchJson("/api/meetings/" + id, "{\"agendaItems\": [{\"title\": \"Big\", \"durationMinutes\": 3000000000}]}")
                .andExpect(jsonPath("$.errors['agendaItems.0.durationMinutes']").value("Use between 1 and 480 minutes."));
        postJson("/api/projects/p-web/meetings", meeting("null")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.agendaItems").isEmpty());
    }

    @Test
    void viewersReadTheAgendaButCantChangeIt() throws Exception {
        actAs(VIEWER);
        getJson("/api/meetings/mtg-web-review")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agendaItems", hasSize(4)));
        patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": []}").andExpect(status().isForbidden());
        postJson("/api/projects/p-web/meetings", meeting("[{\"title\": \"Not mine to add\"}]"))
                .andExpect(status().isForbidden());
        assertThat(rows("mtg-web-review")).hasSize(4);
        assertThat(count("select count(*) from meetings where title = 'Sprint planning'")).isZero();
    }

    @Test
    void anotherProjectsMeetingsAndAgendasStayHidden() throws Exception {
        // Hana isn't on Payments API: its meeting (with an agenda) is neither shown nor changed.
        actAs(VIEWER);
        int read = getJson("/api/meetings/mtg-pay-sync").andReturn().getResponse().getStatus();
        assertThat(read).isIn(403, 404);
        int changed = patchJson("/api/meetings/mtg-pay-sync", "{\"agendaItems\": []}").andReturn().getResponse()
                .getStatus();
        assertThat(changed).isIn(403, 404);
        assertThat(rows("mtg-pay-sync")).hasSize(2);
        int listed = getJson("/api/projects/p-pay/meetings").andReturn().getResponse().getStatus();
        assertThat(listed).isIn(403, 404);
        getJson("/api/meetings/upcoming?from=2030-01-07T00:00:00Z&to=2030-01-08T00:00:00Z")
                .andExpect(jsonPath("$[?(@.projectId == 'p-pay')]").isEmpty());

        // A member without Meetings in their project (restricted) can't read or change it either.
        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web' and user_id = ?",
                MEMBER);
        getJson("/api/meetings/mtg-web-review").andExpect(status().isForbidden());
        patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": []}").andExpect(status().isForbidden());
        assertThat(rows("mtg-web-review")).hasSize(4);
    }

    @Test
    void aCancelledOrOutdatedMeetingKeepsItsAgenda() throws Exception {
        patchWithVersion("/api/meetings/mtg-web-review", "7", "{\"agendaItems\": []}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.agendaItems", hasSize(4)));
        postEmpty("/api/meetings/mtg-web-review/cancel").andExpect(status().isOk())
                .andExpect(jsonPath("$.agendaItems", hasSize(4)));
        patchJson("/api/meetings/mtg-web-review", "{\"agendaItems\": []}").andExpect(status().isConflict());
        assertThat(rows("mtg-web-review")).hasSize(4);
    }

    @Test
    void theDatabaseKeepsItemsWithTheirMeeting() throws Exception {
        String id = idOf(postJson("/api/projects/p-web/meetings", meeting("[{\"title\": \"One\"}, {\"title\": \"Two\"}]")));
        // Two items can't share a position, minutes stay 1 to 480, and items need their meeting.
        assertThat(insertFails(id, 1, 30)).isTrue();
        assertThat(insertFails(id, 5, 0)).isTrue();
        assertThat(insertFails("mtg-nowhere", 0, 10)).isTrue();
        // They go with their meeting.
        jdbc.update("delete from notifications where subject_meeting_id = ?", id);
        jdbc.update("delete from meetings where id = ?", id);
        assertThat(rows(id)).isEmpty();
    }

    private boolean insertFails(String meetingId, int position, int minutes) {
        try {
            jdbc.update("insert into meeting_agenda_items (meeting_id, position, title, description, duration_minutes)"
                    + " values (?, ?, 'x', '', ?)", meetingId, position, minutes);
            return false;
        } catch (org.springframework.dao.DataAccessException expected) {
            return true;
        }
    }

    private String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions patchWithVersion(String url, String version, String json) throws Exception {
        return mvc.perform(patch(url).with(signedIn()).with(csrf()).header("If-Match", "\"" + version + "\"")
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** The live event types published so far (LiveEvent is the live package's own: read from its record text). */
    private List<String> liveEventTypes() {
        return events.stream(Record.class).map(String::valueOf).filter(text -> text.startsWith("LiveEvent[type="))
                .map(text -> text.substring("LiveEvent[type=".length(), text.indexOf(','))).toList();
    }
}
