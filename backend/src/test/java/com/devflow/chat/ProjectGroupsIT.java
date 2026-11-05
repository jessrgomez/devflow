package com.devflow.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * Phase 2: every project has one project group, a public channel whose readers are the project's
 * members. Sofia (u-4) is a manager, Alex (u-1) and Priya (u-2) members, Marcus (u-3) a member who
 * isn't on the new project, Hana (u-6) a viewer, Daniel (u-5) an admin.
 */
class ProjectGroupsIT extends ApiIntegrationTest {

    private static final String MARCUS = "u-3";

    @Autowired
    private DataSource dataSource;

    private void createBilling() throws Exception {
        actAs(MANAGER);
        postJson("/api/projects", """
                {"name": "Billing", "key": "BIL", "description": "Invoices", "color": "#c11574",
                 "memberIds": ["u-1", "u-2"]}""")
                .andExpect(status().isCreated());
    }

    private String groupOf(String projectId) {
        return jdbc.queryForObject("select id from channels where project_id = ? and is_project_group", String.class,
                projectId);
    }

    @Test
    void aNewProjectGetsExactlyOneGroupWithOneBotAnnouncement() throws Exception {
        createBilling();
        assertThat(count("select count(*) from channels where project_id = 'p-bil'")).isEqualTo(1);
        assertThat(count("select count(*) from channels where project_id = 'p-bil' and is_project_group")).isEqualTo(1);
        String group = groupOf("p-bil");

        actAs(MEMBER);
        getJson("/api/projects/p-bil/channels")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("general"))
                .andExpect(jsonPath("$[0].isProjectGroup").value(true))
                .andExpect(jsonPath("$[0].isPrivate").value(false))
                .andExpect(jsonPath("$[0].memberIds", hasSize(0)))
                .andExpect(jsonPath("$[0].unreadCount").value(1));

        // One DevFlow Bot message: the project, who created it (and their workspace role), how many are on it.
        getJson("/api/channels/" + group + "/messages")
                .andExpect(jsonPath("$.messages", hasSize(1)))
                .andExpect(jsonPath("$.messages[0].kind").value("system"))
                .andExpect(jsonPath("$.messages[0].authorId").value(MANAGER))
                .andExpect(jsonPath("$.messages[0].body").value("""
                        Project created
                        Project: Billing
                        Created by: Sofia Alvarez (Manager)
                        Members: 3

                        Welcome to the Billing project group.
                        Use this channel for project announcements, collaboration, and project-related discussions."""))
                .andExpect(jsonPath("$.messages[0].mentionIds", hasSize(0)));
        assertThat(count("select count(*) from messages where project_id = 'p-bil' and kind = 'system'")).isEqualTo(1);
        // Nobody is notified (notifications are Phase 3); the creation is in the audit log.
        assertThat(count("select count(*) from notifications where project_id = 'p-bil'")).isZero();
        assertThat(count("select count(*) from audit_log where action = 'channel.project_group_created'"
                + " and target_id = 'p-bil' and summary = 'Created the project group of Billing for its 3 members'"))
                .isEqualTo(1);
    }

    @Test
    void creatingTheSameProjectAgainAddsNoSecondGroupOrAnnouncement() throws Exception {
        createBilling();
        postJson("/api/projects", """
                {"name": "Billing", "key": "BIL", "color": "#c11574", "memberIds": ["u-1"]}""")
                .andExpect(status().isBadRequest());
        assertThat(count("select count(*) from channels where project_id = 'p-bil' and is_project_group")).isEqualTo(1);
        assertThat(count("select count(*) from messages where project_id = 'p-bil' and kind = 'system'")).isEqualTo(1);
    }

    @Test
    void theDatabaseAllowsOneProjectGroupPerProject() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into channels (id, project_id, name, description, is_private, is_project_group, created_by_id,
                    created_at)
                values ('c-second', 'p-web', 'second', '', false, true, 'u-5', utc_timestamp(3))"""))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Other channels are unaffected: any number per project.
        jdbc.update("""
                insert into channels (id, project_id, name, description, is_private, created_by_id, created_at)
                values ('c-extra', 'p-web', 'extra', '', false, 'u-5', utc_timestamp(3))""");
    }

    @Test
    void whoCanReadAndPostFollowsTheProjectsMembers() throws Exception {
        createBilling();
        String group = groupOf("p-bil");

        // Not on the project: no list, no history, no posting (also by a direct request).
        actAs(MARCUS);
        getJson("/api/projects/p-bil/channels").andExpect(status().isForbidden());
        getJson("/api/channels/" + group + "/messages").andExpect(status().isForbidden());
        postJson("/api/channels/" + group + "/messages", "{\"body\": \"hi\"}").andExpect(status().isForbidden());

        // Added to the project: the group is there, with its history, and he can post.
        actAs(MANAGER);
        putJson("/api/projects/p-bil/members", """
                {"members": [{"userId": "u-4"}, {"userId": "u-1"}, {"userId": "u-2"}, {"userId": "u-3"}]}""")
                .andExpect(status().isOk());
        actAs(MARCUS);
        getJson("/api/projects/p-bil/channels").andExpect(jsonPath("$[0].id").value(group));
        getJson("/api/channels/" + group + "/messages").andExpect(jsonPath("$.messages", hasSize(1)));
        postJson("/api/channels/" + group + "/messages", "{\"body\": \"Glad to join\"}").andExpect(status().isCreated());

        // Removed again: nothing new and nothing old. His message stays for the others.
        actAs(MANAGER);
        putJson("/api/projects/p-bil/members", """
                {"members": [{"userId": "u-4"}, {"userId": "u-1"}, {"userId": "u-2"}]}""")
                .andExpect(status().isOk());
        actAs(MARCUS);
        getJson("/api/projects/p-bil/channels").andExpect(status().isForbidden());
        getJson("/api/channels/" + group + "/messages").andExpect(status().isForbidden());
        postJson("/api/channels/" + group + "/messages", "{\"body\": \"still here?\"}").andExpect(status().isForbidden());
        actAs(MEMBER);
        getJson("/api/channels/" + group + "/messages")
                .andExpect(jsonPath("$.messages", hasSize(2)))
                .andExpect(jsonPath("$.messages[1].body").value("Glad to join"));
    }

    @Test
    void aViewerOnTheProjectReadsTheGroupButCantPost() throws Exception {
        actAs(MANAGER);
        postJson("/api/projects", """
                {"name": "Billing", "key": "BIL", "color": "#c11574", "memberIds": ["u-6"]}""")
                .andExpect(status().isCreated());
        String group = groupOf("p-bil");
        actAs(VIEWER);
        getJson("/api/channels/" + group + "/messages").andExpect(jsonPath("$.messages", hasSize(1)));
        postJson("/api/channels/" + group + "/messages", "{\"body\": \"hi\"}").andExpect(status().isForbidden());
    }

    @Test
    void theGroupStaysPublicAndKeepsItsName() throws Exception {
        createBilling();
        String group = groupOf("p-bil");
        putJson("/api/channels/" + group + "/members", "{\"memberIds\": [\"u-4\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.memberIds").value("Public channels are open to everyone on the project."));
        postJson("/api/projects/p-bil/channels", "{\"name\": \"general\", \"description\": \"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name", containsString("already exists")));
        // Renaming the project needs no change to the group: Team Chat shows the project's name.
        patchJson("/api/projects/p-bil", "{\"name\": \"Billing & Invoices\"}").andExpect(status().isOk());
        assertThat(count("select count(*) from channels where project_id = 'p-bil' and is_project_group")).isEqualTo(1);
    }

    @Test
    void existingProjectsKeepTheirChannelsAndDiscussions() throws Exception {
        int messagesBefore = count("select count(*) from messages");
        actAs(ADMIN);
        getJson("/api/projects/p-web/channels")
                .andExpect(jsonPath("$[?(@.isProjectGroup == true)].id").value(org.hamcrest.Matchers.contains("c-web-general")))
                .andExpect(jsonPath("$[?(@.isProjectGroup == false)]", hasSize(3)));
        getJson("/api/channels/c-web-general/messages")
                .andExpect(jsonPath("$.messages[0].kind").value("user"));
        getJson("/api/projects/p-web/discussions").andExpect(status().isOk());
        assertThat(count("select count(*) from messages")).isEqualTo(messagesBefore);
        assertThat(count("select count(*) from messages where kind <> 'user'")).isZero();
    }

    @Test
    void theBackfillGivesEveryProjectOneGroupAndCanRunAgain() throws Exception {
        // As before Phase 2: no groups, and a project without any channel.
        jdbc.update("update channels set is_project_group = false");
        jdbc.update("insert into projects (id, project_key, name, description, color) values"
                + " ('p-old', 'OLD', 'Old Project', '', '#c11574')");
        jdbc.update("insert into project_members (project_id, position, user_id) values ('p-old', 0, 'u-2')");
        int messagesBefore = count("select count(*) from messages");

        runBackfill();
        runBackfill();

        // #general became the group where there was one; the old project got a new one, made by its first member.
        assertThat(jdbc.queryForList("select id from channels where is_project_group order by project_id", String.class))
                .hasSize(4)
                .contains("c-fld-general", "c-pay-general", "c-web-general");
        assertThat(count("select count(*) from channels where project_id = 'p-old' and is_project_group"
                + " and name = 'general' and not is_private and created_by_id = 'u-2'")).isEqualTo(1);
        assertThat(count("select count(*) from messages")).isEqualTo(messagesBefore);

        actAs("u-2");
        getJson("/api/projects/p-old/channels").andExpect(jsonPath("$[0].isProjectGroup").value(true));
    }

    private void runBackfill() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new FileSystemResource("scripts/backfill-project-groups.sql"));
        }
    }
}
