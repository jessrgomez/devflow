package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * Starting calls on a project's call link, and setting that link. Demo data: Customer Portal
 * (p-web) meets on Google Meet, Payments API on Zoom, Field Service App has no call link.
 */
@RecordApplicationEvents
class CallsIT extends ApiIntegrationTest {

    private static final String WEB_LINK = "https://meet.google.com/abc-defg-hij";

    @Autowired
    private ApplicationEvents events;

    @Test
    void startingACallAnnouncesItWithoutStoringNotifications() throws Exception {
        int notificationsBefore = count("select count(*) from notifications");
        postEmpty("/api/projects/p-web/calls")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectId").value("p-web"))
                .andExpect(jsonPath("$.startedBy").value(MEMBER))
                .andExpect(jsonPath("$.startedByName").value("Alex Rivera"))
                .andExpect(jsonPath("$.url").value(WEB_LINK));

        // DevFlow Bot posts it in the project group, with the link as its button.
        assertThat(jdbc.queryForMap("select kind, author_id, body, link_url from messages"
                + " where conversation_id = 'c-web-general' order by created_at desc limit 1"))
                .containsEntry("kind", "system")
                .containsEntry("author_id", MEMBER)
                .containsEntry("body", "Alex Rivera started a call.")
                .containsEntry("link_url", WEB_LINK);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("started a call"));
        // Open pages are told live; nothing is stored for people who aren't online.
        List<String> types = liveEventTypes();
        assertThat(types).contains("call.started", "message.created");
        assertThat(count("select count(*) from notifications")).isEqualTo(notificationsBefore);

        getJson("/api/projects/p-web/calls/latest")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startedByName").value("Alex Rivera"));
        getJson("/api/projects/p-pay/calls/latest").andExpect(status().isNoContent());
    }

    @Test
    void oneCallPerProjectEveryThreeMinutes() throws Exception {
        postEmpty("/api/projects/p-web/calls").andExpect(status().isCreated());

        actAs(MANAGER);
        postEmpty("/api/projects/p-web/calls")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("rate_limited"))
                .andExpect(jsonPath("$.detail").value(containsString("Alex Rivera started a call just now.")));
        assertThat(count("select count(*) from project_calls where project_id = 'p-web'")).isEqualTo(1);
        // Another project isn't held up.
        postEmpty("/api/projects/p-pay/calls").andExpect(status().isForbidden()); // Sofia isn't on Payments API
        actAs(ADMIN);
        postEmpty("/api/projects/p-pay/calls").andExpect(status().isCreated());

        jdbc.update("update project_calls set started_at = started_at - interval 4 minute where project_id = 'p-web'");
        actAs(MANAGER);
        postEmpty("/api/projects/p-web/calls").andExpect(status().isCreated());
    }

    @Test
    void viewersStartCallsUnlessRestricted() throws Exception {
        actAs(VIEWER);
        postEmpty("/api/projects/p-web/calls").andExpect(status().isCreated());

        jdbc.update("update project_calls set started_at = started_at - interval 4 minute");
        jdbc.update("update project_members set restrictions = 'meetings.start_call'"
                + " where project_id = 'p-web' and user_id = ?", VIEWER);
        postEmpty("/api/projects/p-web/calls")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("restricted"));
        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$['p-web']").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem("meetings.start_call"))));
    }

    @Test
    void withoutMeetingsOrACallLinkThereIsNoCall() throws Exception {
        postEmpty("/api/projects/p-fld/calls")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Field Service App has no call link yet. Its Project Manager, a manager or an admin can add one in Settings."));

        jdbc.update("update project_members set restrictions = 'meetings.view' where project_id = 'p-web' and user_id = ?",
                MEMBER);
        postEmpty("/api/projects/p-web/calls").andExpect(status().isForbidden());
        getJson("/api/projects/p-web/calls/latest").andExpect(status().isForbidden());
        assertThat(count("select count(*) from project_calls")).isZero();
    }

    @Test
    void theCallLinkIsAProjectSettingWithTheFormsRules() throws Exception {
        getJson("/api/projects").andExpect(jsonPath("$[?(@.id == 'p-web')].meetingUrl").value(WEB_LINK));

        actAs(MANAGER); // Sofia: manager, and Customer Portal's Project Manager
        patchJson("/api/projects/p-web", "{\"meetingUrl\": \"https://meet.google.com.evil.example/x\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.meetingUrl").value("Use a Google Meet, Microsoft Teams, Zoom or Jitsi link."));
        patchJson("/api/projects/p-web", "{\"meetingUrl\": \"http://zoom.us/j/1\"}")
                .andExpect(jsonPath("$.errors.meetingUrl").value("Enter a full link, starting with https://"));
        patchJson("/api/projects/p-web", "{\"meetingUrl\": \" https://acme.zoom.us/j/42 \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingUrl").value("https://acme.zoom.us/j/42"));
        patchJson("/api/projects/p-web", "{\"meetingUrl\": \"\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingUrl").doesNotExist());

        // A member can't set it.
        actAs(MEMBER);
        patchJson("/api/projects/p-web", "{\"meetingUrl\": \"https://meet.jit.si/alex\"}")
                .andExpect(status().isForbidden());
        assertThat(count("select count(*) from projects where id = 'p-web' and meeting_url is null")).isEqualTo(1);
    }

    /** The live event types published so far (LiveEvent is the live package's own: read from its record text). */
    private java.util.List<String> liveEventTypes() {
        return events.stream(Record.class).map(String::valueOf).filter(text -> text.startsWith("LiveEvent[type="))
                .map(text -> text.substring("LiveEvent[type=".length(), text.indexOf(','))).toList();
    }
}
