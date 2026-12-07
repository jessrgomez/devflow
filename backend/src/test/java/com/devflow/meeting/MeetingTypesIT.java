package com.devflow.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * Meeting types: a Daily Standup, Bug Review or Sprint Review is a meeting like any other (same
 * scheduling, invitations, agenda), with a type. Every meeting so far is a plain one ("general").
 */
class MeetingTypesIT extends ApiIntegrationTest {

    private static String meeting(String extra) {
        return "{\"title\": \"Team standup\", \"startsAt\": \"" + nextMonday() + "T01:30:00Z\", \"timeZone\":"
                + " \"Asia/Manila\", \"durationMinutes\": 15, \"repeat\": \"weekdays\", \"allMembers\": true" + extra
                + "}";
    }

    private static LocalDate nextMonday() {
        LocalDate day = LocalDate.now().plusDays(7);
        while (day.getDayOfWeek() != java.time.DayOfWeek.MONDAY) {
            day = day.plusDays(1);
        }
        return day;
    }

    @Test
    void existingMeetingsArePlainAndANewOneCanHaveAType() throws Exception {
        getJson("/api/projects/p-web/meetings").andExpect(status().isOk())
                .andExpect(jsonPath("$").isNotEmpty())
                .andExpect(jsonPath("$[*].meetingType", everyItem(is("general"))));
        postJson("/api/projects/p-web/meetings", meeting("")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.meetingType").value("general"))
                .andExpect(jsonPath("$.sprintId").doesNotExist());
        postJson("/api/projects/p-web/meetings", meeting(", \"meetingType\": \"standup\", \"sprintId\": \"s-web-14\""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.meetingType").value("standup"))
                // Only a Sprint Review has a sprint.
                .andExpect(jsonPath("$.sprintId").doesNotExist());
        postJson("/api/projects/p-web/meetings", meeting(", \"meetingType\": \"retro\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.meetingType").value("Choose the kind of meeting."));
    }

    @Test
    void changingTheTypeKeepsTheAgendaAndWhatTheOldTypeRecorded() throws Exception {
        String id = com.jayway.jsonpath.JsonPath.read(postJson("/api/projects/p-web/meetings", meeting(
                ", \"meetingType\": \"standup\", \"agendaItems\": [{\"title\": \"Our own first item\"},"
                        + " {\"title\": \"Demo\", \"description\": \"Five minutes\", \"durationMinutes\": 5}]"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        String agendaBefore = jdbc.queryForList("select * from meeting_agenda_items where meeting_id = ? order by"
                + " position", id).toString();
        jdbc.update("insert into standup_updates (id, meeting_id, occurrence_date, user_id, today, submitted_at,"
                + " updated_at) values ('su-keep', ?, ?, 'u-1', 'Kept', utc_timestamp(3), utc_timestamp(3))", id,
                nextMonday());

        patchJson("/api/meetings/" + id, "{\"meetingType\": \"bug_review\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.meetingType").value("bug_review"))
                .andExpect(jsonPath("$.agendaItems[*].title", contains("Our own first item", "Demo")));
        assertThat(jdbc.queryForList("select * from meeting_agenda_items where meeting_id = ? order by position", id)
                .toString()).isEqualTo(agendaBefore);
        assertThat(count("select count(*) from standup_updates where id = 'su-keep'")).isEqualTo(1);
        getJson("/api/meetings/" + id + "/standup").andExpect(status().isNotFound());
        getJson("/api/meetings/" + id + "/bug-review").andExpect(status().isOk());
    }

    @Test
    void listsTheProjectsSprints() throws Exception {
        getJson("/api/projects/p-web/sprints").andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains("s-web-14")))
                .andExpect(jsonPath("$[0].name").value("Sprint 14"));
        getJson("/api/projects/p-fld/sprints").andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }
}
