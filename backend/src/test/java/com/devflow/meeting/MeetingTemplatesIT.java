package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Meeting templates. Demo data: Customer Portal (p-web) has Sofia (u-4, manager), Alex (u-1, member),
 * Priya (u-2) and Hana (u-6, viewer: sees Meetings, schedules none). Payments API (p-pay) has Alex and
 * Daniel (u-5), not Sofia or Hana.
 */
class MeetingTemplatesIT extends ApiIntegrationTest {

    private static final String LIST = "/api/projects/p-web/meeting-templates";
    private static final String CLIENT_SYNC = """
            {"name": "Weekly client sync", "purpose": "Show the client what shipped.", "meetingType": "general",
             "title": "Client sync", "agenda": "Demo and questions.",
             "agendaItems": [{"title": "Demo", "description": "What shipped", "durationMinutes": 20},
                             {"title": "Questions", "description": ""}],
             "durationMinutes": 45, "repeat": "weekly", "startTime": "15:30", "timeZone": "Europe/Berlin",
             "allMembers": false, "attendeeIds": ["u-4", "u-1", "u-1"], "url": "https://meet.google.com/abc-defg-hij"}""";

    private String create(String body) throws Exception {
        String json = postJson(LIST, body).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        return JsonPath.read(json, "$.id");
    }

    private long version(String id) {
        return jdbc.queryForObject("select version from meeting_templates where id = ?", Long.class, id);
    }

    private ResultActions replace(String id, String body, Long version) throws Exception {
        var request = put("/api/meeting-templates/" + id).contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform((version == null ? request : request.header("If-Match", "\"" + version + "\""))
                .with(signedIn()).with(csrf()));
    }

    private ResultActions remove(String id, long version) throws Exception {
        return mvc.perform(delete("/api/meeting-templates/" + id).header("If-Match", "\"" + version + "\"")
                .with(signedIn()).with(csrf()));
    }

    @Test
    void aTemplateKeepsAMeetingsWholeSetup() throws Exception {
        actAs(MANAGER);
        String id = create(CLIENT_SYNC);
        create("""
                {"name": "Daily standup", "meetingType": "standup", "title": "Daily standup",
                 "agendaItems": [{"title": "Blockers"}], "durationMinutes": 15, "repeat": "weekdays",
                 "timeZone": "Asia/Manila"}""");

        actAs(MEMBER);
        getJson(LIST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canManage").value(true))
                .andExpect(jsonPath("$.items[*].name", contains("Daily standup", "Weekly client sync")))
                .andExpect(jsonPath("$.items[0].allMembers").value(true))
                .andExpect(jsonPath("$.items[0].startTime").doesNotExist());
        getJson("/api/meeting-templates/" + id)
                .andExpect(jsonPath("$.projectId").value("p-web"))
                .andExpect(jsonPath("$.purpose").value("Show the client what shipped."))
                .andExpect(jsonPath("$.title").value("Client sync"))
                .andExpect(jsonPath("$.agendaItems", hasSize(2)))
                .andExpect(jsonPath("$.agendaItems[0].durationMinutes").value(20))
                .andExpect(jsonPath("$.agendaItems[1].durationMinutes").doesNotExist())
                .andExpect(jsonPath("$.durationMinutes").value(45))
                .andExpect(jsonPath("$.repeat").value("weekly"))
                .andExpect(jsonPath("$.startTime").value("15:30"))
                .andExpect(jsonPath("$.timeZone").value("Europe/Berlin"))
                .andExpect(jsonPath("$.attendeeIds", contains("u-4", "u-1")))
                .andExpect(jsonPath("$.url").value("https://meet.google.com/abc-defg-hij"))
                .andExpect(jsonPath("$.createdBy").value(MANAGER))
                .andExpect(jsonPath("$.version").value(0));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("created meeting template"))
                .andExpect(jsonPath("$[0].target").value("Daily standup"));
    }

    @Test
    void theMeetingFormsRulesApply() throws Exception {
        postJson(LIST, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").value("Enter a name for the template."))
                .andExpect(jsonPath("$.errors.title").value("Enter a title."))
                .andExpect(jsonPath("$.errors.durationMinutes").exists())
                .andExpect(jsonPath("$.errors.repeat").exists())
                .andExpect(jsonPath("$.errors.timeZone").exists());
        postJson(LIST, """
                {"name": "Odd one", "meetingType": "retro", "title": "OK title", "durationMinutes": 30,
                 "repeat": "none", "startTime": "9:30am", "timeZone": "+08:00", "allMembers": false,
                 "attendeeIds": ["u-1", "u-nobody"], "url": "javascript:alert(1)",
                 "agendaItems": [{"title": "", "durationMinutes": 900}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.meetingType").exists())
                .andExpect(jsonPath("$.errors.startTime").value("Enter a time like 09:30, or leave it empty."))
                .andExpect(jsonPath("$.errors.timeZone").exists())
                .andExpect(jsonPath("$.errors.attendeeIds").value("Choose people from this project."))
                .andExpect(jsonPath("$.errors.url").exists())
                .andExpect(jsonPath("$.errors['agendaItems.0.title']").exists())
                .andExpect(jsonPath("$.errors['agendaItems.0.durationMinutes']").exists());
        assertThat(count("select count(*) from meeting_templates")).isZero();
    }

    @Test
    void aNameIsUsedOnceInAProject() throws Exception {
        create(CLIENT_SYNC);
        postJson(LIST, CLIENT_SYNC.replace("Weekly client sync", "WEEKLY CLIENT SYNC"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").value("This project already has a template with this name."));
        // Another project may use it (Alex works in Payments API too).
        postJson("/api/projects/p-pay/meeting-templates", CLIENT_SYNC.replace("\"u-4\", \"u-1\", \"u-1\"", "\"u-5\""))
                .andExpect(status().isCreated());
    }

    @Test
    void editingNeedsTheLatestVersionAndDeletingLeavesMeetingsAlone() throws Exception {
        actAs(MANAGER);
        String id = create(CLIENT_SYNC);
        replace(id, CLIENT_SYNC.replace("Weekly client sync", "Client sync (weekly)").replace("45", "60"), 0L)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Client sync (weekly)"))
                .andExpect(jsonPath("$.durationMinutes").value(60))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.updatedBy").value(MANAGER));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("edited meeting template"))
                .andExpect(jsonPath("$[0].detail").value("renamed from “Weekly client sync”"));

        replace(id, CLIENT_SYNC, 0L).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("version_conflict"))
                .andExpect(jsonPath("$.current.name").value("Client sync (weekly)"));
        remove(id, 0L).andExpect(status().isConflict());

        long meetings = count("select count(*) from meetings");
        remove(id, version(id)).andExpect(status().isNoContent());
        getJson("/api/meeting-templates/" + id).andExpect(status().isNotFound());
        assertThat(count("select count(*) from meetings")).isEqualTo(meetings);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("deleted meeting template"));
    }

    @Test
    void onlyPeopleWhoScheduleMeetingsChangeTemplates() throws Exception {
        String id = create(CLIENT_SYNC);
        actAs(VIEWER);
        getJson(LIST).andExpect(status().isOk()).andExpect(jsonPath("$.canManage").value(false))
                .andExpect(jsonPath("$.items", hasSize(1)));
        postJson(LIST, CLIENT_SYNC.replace("Weekly", "Viewer's")).andExpect(status().isForbidden());
        replace(id, CLIENT_SYNC, null).andExpect(status().isForbidden());
        remove(id, 0L).andExpect(status().isForbidden());

        // Someone who doesn't see the project's Meetings sees no template either.
        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web'"
                + " and user_id = ?", MEMBER);
        getJson(LIST).andExpect(status().isForbidden());
        getJson("/api/meeting-templates/" + id).andExpect(status().isForbidden());

        // Nor someone outside the project (Payments API isn't Hana's).
        jdbc.update("update project_members set restrictions = '' where project_id = 'p-web' and user_id = ?", MEMBER);
        String payments = JsonPath.read(postJson("/api/projects/p-pay/meeting-templates",
                CLIENT_SYNC.replace("\"u-4\", \"u-1\", \"u-1\"", "\"u-5\"")).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        actAs(VIEWER);
        assertThat(getJson("/api/meeting-templates/" + payments).andReturn().getResponse().getStatus())
                .isIn(403, 404);
        assertThat(getJson("/api/projects/p-pay/meeting-templates").andReturn().getResponse().getStatus())
                .isIn(403, 404);
    }

    @Test
    void aProjectKeepsUpToFiftyTemplates() throws Exception {
        for (int i = 0; i < MeetingTemplateService.MAX_PER_PROJECT; i++) {
            jdbc.update("insert into meeting_templates (id, project_id, name, meeting_type, title, agenda_items,"
                    + " duration_minutes, repeat_rule, time_zone, all_members, attendee_ids, created_by, created_at,"
                    + " updated_by, updated_at) values (?, 'p-web', ?, 'general', 'Title', '[]', 30, 'none', 'UTC',"
                    + " true, '[]', 'u-4', utc_timestamp(3), 'u-4', utc_timestamp(3))", "mtpl-" + i, "Template " + i);
        }
        postJson(LIST, CLIENT_SYNC).andExpect(status().isConflict());
    }
}
