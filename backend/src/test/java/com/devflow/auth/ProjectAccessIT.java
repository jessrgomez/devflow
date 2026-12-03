package com.devflow.auth;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;

/**
 * Seeing projects: members see their own projects, admins and managers every project, and a
 * project's records are refused to everyone else, whatever the endpoint (see AccessPolicy).
 */
class ProjectAccessIT extends ApiIntegrationTest {

    private static final String PRIYA = "u-2"; // member of Customer Portal and Payments API, not Field Service
    private static final String MARCUS = "u-3";
    private static final String NOT_A_MEMBER = "You’re not a member of this project.";

    @Test
    void membersOnlySeeTheirOwnProjects() throws Exception {
        actAs(PRIYA);
        getJson("/api/projects")
                .andExpect(jsonPath("$[*].id", containsInAnyOrder("p-web", "p-pay")));
        getJson("/api/projects/stats")
                .andExpect(jsonPath("$[*].projectId", not(hasItem("p-fld"))));

        actAs(VIEWER); // Hana: Customer Portal and Field Service
        getJson("/api/projects").andExpect(jsonPath("$[*].id", containsInAnyOrder("p-web", "p-fld")));

        actAs(ADMIN);
        getJson("/api/projects").andExpect(jsonPath("$[*].id", containsInAnyOrder("p-web", "p-pay", "p-fld")));
        actAs(MANAGER); // Sofia isn't on Payments API: managers see only their projects
        getJson("/api/projects").andExpect(jsonPath("$[*].id", containsInAnyOrder("p-web", "p-fld")));
    }

    @Test
    void everyReadOfAnotherProjectIsRefused() throws Exception {
        actAs(PRIYA);
        for (String path : new String[] {"/api/projects/p-fld/tasks", "/api/projects/p-fld/members",
                "/api/projects/p-fld/test-cases", "/api/projects/p-fld/test-results", "/api/projects/p-fld/qa/summary",
                "/api/projects/p-fld/channels", "/api/projects/p-fld/discussions", "/api/projects/p-fld/activity",
                "/api/projects/p-fld/releases", "/api/projects/p-fld/deployments", "/api/projects/p-fld/git-links",
                "/api/projects/p-fld/sprints/current", "/api/bugs?projectId=p-fld",
                "/api/channels/c-fld-general/messages"}) {
            getJson(path).andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(NOT_A_MEMBER));
        }
        // Still 404 for what doesn't exist at all.
        getJson("/api/projects/p-nope/tasks").andExpect(status().isNotFound());
        // Writing there is refused the same way.
        postJson("/api/channels/c-fld-general/messages", "{\"body\": \"hi\"}").andExpect(status().isForbidden());
    }

    @Test
    void listsAndSearchLeaveOtherProjectsOut() throws Exception {
        actAs(ADMIN);
        String fieldTask = postJson("/api/projects/p-fld/tasks", """
                {"title": "Offline map tiles", "type": "task", "status": "todo", "priority": "high",
                 "assigneeId": "u-1"}""").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String key = com.jayway.jsonpath.JsonPath.read(fieldTask, "$.key");

        actAs(PRIYA);
        // Alex's tasks, as Priya sees them: none from Field Service.
        getJson("/api/tasks?assigneeId=u-1").andExpect(jsonPath("$[*].projectId", everyItem(not(is("p-fld")))));
        mvc.perform(get("/api/search").param("q", "offline map").with(signedIn()))
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/search").param("q", "field service").with(signedIn()))
                .andExpect(jsonPath("$.results[?(@.type == 'project')]").isEmpty());
        getJson("/api/bugs?projectId=all").andExpect(jsonPath("$.items[*].projectId", everyItem(not(is("p-fld")))));

        actAs(MEMBER); // Alex is on Field Service
        mvc.perform(get("/api/search").param("q", "offline map").with(signedIn()))
                .andExpect(jsonPath("$.results[*].key", hasItem(key)));
    }

    @Test
    void someoneTakenOffAProjectGetsAndSeesNoMoreOfItsNotifications() throws Exception {
        // Alex has notifications from Payments API (a mention in #api-design); then he's taken off it.
        getJson("/api/notifications").andExpect(jsonPath("$[*].projectId", hasItem("p-pay")));
        jdbc.update("delete from project_members where project_id = 'p-pay' and user_id = 'u-1'");
        jdbc.update("update project_members set position = position - 1 where project_id = 'p-pay'");

        // A comment on PAY-55 (he's still its assignee) doesn't reach him...
        actAs(ADMIN);
        postJson("/api/tasks/t-p55/messages", "{\"body\": \"Secret plans for PAY-55\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.notifiedUserIds", not(hasItem(MEMBER))));
        // ...and his list no longer shows Payments API, while Customer Portal's stay.
        actAs(MEMBER);
        getJson("/api/notifications")
                .andExpect(jsonPath("$[*].projectId", not(hasItem("p-pay"))))
                .andExpect(jsonPath("$[*].projectId", hasItem("p-web")));
    }

    @Test
    void theApiTellsEachPersonTheirPermissionsPerProject() throws Exception {
        actAs(VIEWER);
        getJson("/api/projects/permissions")
                // Seeing the project and, by default, each of its modules, and starting a call: nothing else.
                .andExpect(jsonPath("$.p-web", containsInAnyOrder("projects.view", "bugs.view",
                        "qa.view", "chat.view", "releases.view", "meetings.view", "meetings.start_call")))
                .andExpect(jsonPath("$.p-pay").doesNotExist());
        actAs(ADMIN); // Tech Lead of Customer Portal; on no project role in Field Service
        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$.p-web", hasItem("bugs.verify")))
                .andExpect(jsonPath("$.p-fld", hasItem("tasks.assign")))
                .andExpect(jsonPath("$.p-fld", not(hasItem("bugs.verify"))));
        actAs(PRIYA); // QA Engineer
        getJson("/api/projects/permissions")
                .andExpect(jsonPath("$.p-web", hasItem("bugs.verify")))
                .andExpect(jsonPath("$.p-web", not(hasItem("tasks.assign"))));
    }

    @Test
    void releasesAreManagedByTheProjectManagerTechLeadManagersAndAdmins() throws Exception {
        String release = "{\"version\": \"9.0.0\", \"name\": \"Big one\"}";
        actAs(MARCUS); // Backend Developer
        postJson("/api/projects/p-pay/releases", release)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail")
                        .value("Only the project’s Project Manager or Tech Lead, managers and admins can manage releases."));
        jdbc.update("update project_members set project_role = 'tech_lead' where project_id = 'p-pay' and user_id = 'u-3'");
        postJson("/api/projects/p-pay/releases", release).andExpect(status().isCreated());
    }

    @Test
    void takingSomeoneOffAProjectTakesItAwayAtTheirNextRequest() throws Exception {
        actAs(VIEWER);
        getJson("/api/projects/p-fld/tasks").andExpect(status().isOk());
        jdbc.update("delete from project_members where project_id = 'p-fld' and user_id = 'u-6'");
        getJson("/api/projects/p-fld/tasks").andExpect(status().isForbidden());
        getJson("/api/projects").andExpect(jsonPath("$[*].id", contains("p-web")));
    }
}
