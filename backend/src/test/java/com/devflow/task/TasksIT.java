package com.devflow.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class TasksIT extends ApiIntegrationTest {

    private static final String ISO_MILLIS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z";

    private static String newTask(String assigneeId, String dueDate) {
        return """
                {"title": " Add CSV export ", "description": "", "type": "story", "status": "todo",
                 "priority": "medium", "assigneeId": %s, "dueDate": %s, "storyPoints": 3}"""
                .formatted(assigneeId == null ? "null" : "\"" + assigneeId + "\"",
                        dueDate == null ? "null" : "\"" + dueDate + "\"");
    }

    @Test
    void createsTheNextKeyRecordsActivityAndNotifiesTheAssignee() throws Exception {
        actAs(MANAGER); // Sofia, the Project Manager: may assign work to others
        postJson("/api/projects/p-web/tasks", newTask("u-3", LocalDate.now(ZoneOffset.UTC).plusDays(3).toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.key").value("WEB-153"))
                .andExpect(jsonPath("$.title").value("Add CSV export"))
                .andExpect(jsonPath("$.sprintId").value(nullValue()))
                .andExpect(jsonPath("$.reporterId").value(MANAGER))
                .andExpect(jsonPath("$.createdAt", matchesPattern(ISO_MILLIS)));

        assertThat(count("select count(*) from notifications where user_id = 'u-3' and type = 'assigned'"
                + " and target = 'WEB-153' and subject_type = 'task' and subject_task_key = 'WEB-153'")).isEqualTo(1);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("created"))
                .andExpect(jsonPath("$[0].target").value("WEB-153"))
                .andExpect(jsonPath("$[0].detail").value("“Add CSV export”"));

        postJson("/api/projects/p-web/tasks", newTask(MANAGER, null))
                .andExpect(jsonPath("$.key").value("WEB-154"));
        assertThat(count("select count(*) from notifications where target = 'WEB-154'")).isZero();
    }

    @Test
    void rejectsInvalidTasksWithTheFormsMessages() throws Exception {
        String past = LocalDate.now(ZoneOffset.UTC).minusDays(3).toString();
        postJson("/api/projects/p-web/tasks", newTask("u-99", past))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.assigneeId").value("Choose someone on this project."))
                .andExpect(jsonPath("$.errors.dueDate").value("The due date can’t be in the past."));
        postJson("/api/projects/p-web/tasks", "{\"title\": \"ab\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").value("Use at least 3 characters."))
                .andExpect(jsonPath("$.errors.type").value("Choose a type."))
                .andExpect(jsonPath("$.errors.status").value("Choose a status."))
                .andExpect(jsonPath("$.errors.priority").value("Choose a priority."));
        postJson("/api/projects/p-nope/tasks", newTask(null, null)).andExpect(status().isNotFound());
    }

    @Test
    void patchingChangesOnlyTheFieldsSent() throws Exception {
        patchJson("/api/tasks/t-142", "{\"status\": \"in_review\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("in_review"))
                .andExpect(jsonPath("$.title").value("Build responsive invoice history table"))
                .andExpect(jsonPath("$.assigneeId").value("u-1"));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].type").value("status_change"))
                .andExpect(jsonPath("$[0].detail").value("to In review"));

        actAs(ADMIN); // Tech Lead: passes the review
        patchJson("/api/tasks/t-142", "{\"status\": \"qa\"}").andExpect(status().isOk());
        actAs("u-2"); // QA Engineer: passes QA
        patchJson("/api/tasks/t-142", "{\"status\": \"done\"}").andExpect(status().isOk());
        actAs(MEMBER);
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].type").value("completed"))
                .andExpect(jsonPath("$[0].detail").doesNotExist());

        patchJson("/api/tasks/t-142", "{\"assigneeId\": null, \"dueDate\": null}")
                .andExpect(jsonPath("$.assigneeId").value(nullValue()))
                .andExpect(jsonPath("$.dueDate").value(nullValue()));
        getJson("/api/projects/p-web/activity?limit=1").andExpect(jsonPath("$[0].detail").value("to nobody"));
    }

    @Test
    void reassigningNotifiesTheNewAssigneeOnly() throws Exception {
        actAs(ADMIN);
        patchJson("/api/tasks/t-152", "{\"assigneeId\": \"u-4\"}").andExpect(status().isOk());
        assertThat(count("select count(*) from notifications where user_id = 'u-4' and target = 'WEB-152'"))
                .isEqualTo(1);
        patchJson("/api/tasks/t-152", "{\"priority\": \"high\"}").andExpect(status().isOk());
        assertThat(count("select count(*) from notifications where target = 'WEB-152'")).isEqualTo(1);

        patchJson("/api/tasks/t-p55", "{\"assigneeId\": \"u-4\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.assigneeId").value("Choose someone on this project."));
        patchJson("/api/tasks/t-p55", "{\"storyPoints\": \"five\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.storyPoints").value("This value has the wrong type."));
        patchJson("/api/tasks/t-nope", "{\"status\": \"done\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("This task no longer exists."));
    }

    @Test
    void membersTakeWorkButOnlyLeadsGiveItToOthers() throws Exception {
        // Alex, a Frontend Developer: can take work and give up his own, not assign others.
        postJson("/api/projects/p-web/tasks", newTask("u-3", null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(
                        "Only the project’s Project Manager, Team Lead or Tech Lead can assign work to someone else."
                                + " You can assign it to yourself."));
        postJson("/api/projects/p-web/tasks", newTask(MEMBER, null)).andExpect(status().isCreated());
        patchJson("/api/tasks/t-152", "{\"assigneeId\": \"u-4\"}").andExpect(status().isForbidden());
        patchJson("/api/tasks/t-152", "{\"assigneeId\": \"u-1\"}").andExpect(status().isOk());
        patchJson("/api/tasks/t-152", "{\"assigneeId\": null}").andExpect(status().isOk());
        // Taking work away from someone else is assigning too.
        patchJson("/api/tasks/t-147", "{\"assigneeId\": null}").andExpect(status().isForbidden());

        actAs(ADMIN); // Tech Lead of Customer Portal
        patchJson("/api/tasks/t-147", "{\"assigneeId\": \"u-1\"}").andExpect(status().isOk());
    }

    @Test
    void listsTasksAssignedToSomeone() throws Exception {
        getJson("/api/tasks?assigneeId=u-1")
                .andExpect(jsonPath("$", hasSize(7)))
                .andExpect(jsonPath("$[*].assigneeId", everyItem(is("u-1"))));
        getJson("/api/tasks").andExpect(status().isBadRequest());
    }

    @Test
    void oneTaskIsReadWhereItsListIsVisible() throws Exception {
        getJson("/api/tasks/t-142")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key").value("WEB-142"))
                .andExpect(jsonPath("$.version").value(0));
        getJson("/api/tasks/t-145").andExpect(jsonPath("$.type").value("bug"));
        getJson("/api/tasks/t-nope")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));

        // A project you're not on, or bugs your role can't see there: as if the task didn't exist.
        String otherProjectsTask = jdbc.queryForObject("select id from tasks where project_id = 'p-pay' limit 1",
                String.class);
        actAs(VIEWER); // Hana: on Customer Portal, not on Payments API
        getJson("/api/tasks/" + otherProjectsTask)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
        actAs(MEMBER);
        jdbc.update("update project_members set restrictions = 'bugs.view' where project_id = 'p-web' and user_id = ?",
                MEMBER);
        getJson("/api/tasks/t-145").andExpect(status().isNotFound());
        getJson("/api/tasks/t-142").andExpect(status().isOk());
    }

    @Test
    void aTaskMadeOfflineIsCheckedAgainstWhenItWasMade() throws Exception {
        Instant now = Instant.now();
        String threeDaysAgo = LocalDate.now(ZoneOffset.UTC).minusDays(3).toString();
        String twoDaysAgo = now.minus(Duration.ofDays(2)).toString();

        // Due the day before it was made: fine then, so fine now.
        mvc.perform(post("/api/projects/p-web/tasks").with(signedIn()).with(csrf()).header("Recorded-At", twoDaysAgo)
                        .contentType(MediaType.APPLICATION_JSON).content(newTask(null, threeDaysAgo)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dueDate").value(threeDaysAgo));

        // Without it, or with one that can't be used (unreadable, over 7 days old, ahead of the clock): from now.
        for (String recordedAt : new String[] {null, "two days ago", now.minus(Duration.ofDays(8)).toString(),
                now.plus(Duration.ofHours(1)).toString()}) {
            var request = post("/api/projects/p-web/tasks").with(signedIn()).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(newTask(null, threeDaysAgo));
            if (recordedAt != null) {
                request.header("Recorded-At", recordedAt);
            }
            mvc.perform(request)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.dueDate").value("The due date can’t be in the past."));
        }
        assertThat(count("select count(*) from tasks where title = 'Add CSV export'")).isEqualTo(1);
    }
}
