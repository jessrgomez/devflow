package com.devflow.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * The account removal policy: deactivation dates, the 30-day rule, soft removal,
 * restoring, who may do it, and the audit log. Demo data: Leo Park (u-7) was
 * deactivated 45 days ago, Mia Santos (u-8) 12 days ago.
 */
class AccountLifecycleIT extends ApiIntegrationTest {

    private static final String MARCUS = "u-3";
    private static final String LEO = "u-7";

    @BeforeEach
    void signInAsTheAdmin() {
        actAs(ADMIN);
    }

    /** Deactivates someone as if it happened this long ago (MySQL interval, e.g. "30 DAY"). */
    private void deactivatedAgo(String userId, String interval) {
        jdbc.update("UPDATE users SET active = FALSE, deleted_at = NULL, deactivated_at = UTC_TIMESTAMP(3) - INTERVAL "
                + interval + " WHERE id = ?", userId);
    }

    @Test
    void deactivatingRecordsWhenAndReactivatingClearsIt() throws Exception {
        patchJson("/api/admin/users/" + MARCUS, "{\"active\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.deactivatedAt").value(notNullValue()))
                .andExpect(jsonPath("$.removableFrom").value(notNullValue()))
                .andExpect(jsonPath("$.eligibleForRemoval").value(false));
        assertThat(count("SELECT COUNT(*) FROM users WHERE id = ? AND deactivated_at IS NOT NULL", MARCUS)).isOne();

        patchJson("/api/admin/users/" + MARCUS, "{\"active\": true}")
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.deactivatedAt").doesNotExist())
                .andExpect(jsonPath("$.removableFrom").doesNotExist());
    }

    @Test
    void anAccountDeactivated29DaysAgoCantBeRemoved() throws Exception {
        deactivatedAgo(MARCUS, "29 DAY - INTERVAL 23 HOUR"); // an hour short of 30 days

        getJson("/api/admin/users?status=deactivated&q=marcus")
                .andExpect(jsonPath("$.items[0].eligibleForRemoval").value(false));
        deleteRequest("/api/admin/users/" + MARCUS)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail",
                        containsString("Accounts can be removed 30 days after they're deactivated, so from")));
        assertThat(count("SELECT COUNT(*) FROM users WHERE id = ? AND deleted_at IS NULL", MARCUS)).isOne();
    }

    @Test
    void anAccountDeactivated30DaysAgoCanBeRemovedAndKeepsItsHistory() throws Exception {
        deactivatedAgo(MARCUS, "30 DAY");
        getJson("/api/admin/users?status=deactivated&q=marcus")
                .andExpect(jsonPath("$.items[0].eligibleForRemoval").value(true));

        deleteRequest("/api/admin/users/" + MARCUS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removedAt").value(notNullValue()))
                .andExpect(jsonPath("$.eligibleForRemoval").value(false));

        // Soft deletion: the row stays, hidden from team lists, visible under Removed.
        assertThat(count("SELECT COUNT(*) FROM users WHERE id = ?", MARCUS)).isOne();
        getJson("/api/admin/users?status=active").andExpect(jsonPath("$.items[*].id", not(hasItem(MARCUS))));
        getJson("/api/admin/users?status=deactivated").andExpect(jsonPath("$.items[*].id", not(hasItem(MARCUS))));
        getJson("/api/admin/users?status=removed")
                .andExpect(jsonPath("$.items[*].id", hasItem(MARCUS)))
                .andExpect(jsonPath("$.counts.removed").value(1));
        // History keeps the name: tasks, comments and the people list for lookups.
        getJson("/api/users").andExpect(jsonPath("$[?(@.id == 'u-3')].removed", contains(true)));
        getJson("/api/projects/p-web/tasks")
                .andExpect(jsonPath("$[?(@.key == 'WEB-147')].assigneeId", contains(MARCUS)));
        assertThat(count("SELECT COUNT(*) FROM messages WHERE author_id = ?", MARCUS)).isPositive();
    }

    @Test
    void reactivatingRestartsTheThirtyDays() throws Exception {
        patchJson("/api/admin/users/" + LEO, "{\"active\": true}").andExpect(status().isOk());
        patchJson("/api/admin/users/" + LEO, "{\"active\": false}")
                .andExpect(jsonPath("$.eligibleForRemoval").value(false));
        deleteRequest("/api/admin/users/" + LEO).andExpect(status().isConflict());
    }

    @Test
    void removedAccountsComeBackDeactivated() throws Exception {
        deleteRequest("/api/admin/users/" + LEO).andExpect(status().isOk());

        // Removed accounts can't be changed until they're restored.
        patchJson("/api/admin/users/" + LEO, "{\"active\": true}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Leo Park is removed. Restore the account first."));
        patchJson("/api/admin/users/" + LEO, "{\"role\": \"admin\"}").andExpect(status().isConflict());
        putJson("/api/admin/users/" + LEO + "/password", "{\"password\": \"a-new-password-123\"}")
                .andExpect(status().isConflict());
        deleteRequest("/api/admin/users/" + LEO)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Leo Park is already removed."));

        postEmpty("/api/admin/users/" + LEO + "/restore")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.removedAt").doesNotExist())
                .andExpect(jsonPath("$.eligibleForRemoval").value(true)); // the original deactivation date
        getJson("/api/admin/users?status=deactivated").andExpect(jsonPath("$.items[*].id", hasItem(LEO)));
        postEmpty("/api/admin/users/" + LEO + "/restore")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Leo Park isn't removed."));

        patchJson("/api/admin/users/" + LEO, "{\"active\": true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void onlyAdminsSeeAndChangeTheLifecycle() throws Exception {
        for (String userId : new String[] {MANAGER, MEMBER, VIEWER}) {
            actAs(userId);
            getJson("/api/admin/users?status=deactivated").andExpect(status().isForbidden());
            deleteRequest("/api/admin/users/" + LEO).andExpect(status().isForbidden());
            postEmpty("/api/admin/users/" + LEO + "/restore").andExpect(status().isForbidden());
            getJson("/api/admin/audit-log?userId=" + LEO).andExpect(status().isForbidden());
        }
        actAs(null);
        getJson("/api/admin/users").andExpect(status().isUnauthorized());
        assertThat(count("SELECT COUNT(*) FROM users WHERE id = ? AND deleted_at IS NULL", LEO)).isOne();
    }

    @Test
    void adminsCantRemoveThemselvesOrActiveAccounts() throws Exception {
        deleteRequest("/api/admin/users/" + ADMIN)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("You can't remove your own account."));
        deleteRequest("/api/admin/users/" + MANAGER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("Deactivate Sofia Alvarez first")));
        // The last active admin can't be deactivated, so it can never become removable either.
        patchJson("/api/admin/users/" + ADMIN, "{\"active\": false}").andExpect(status().isBadRequest());
    }

    @Test
    void removedPeopleCantBeAssignedAddedOrMentioned() throws Exception {
        deactivatedAgo(MARCUS, "40 DAY");
        deleteRequest("/api/admin/users/" + MARCUS).andExpect(status().isOk());

        actAs(MANAGER);
        patchJson("/api/tasks/t-145", "{\"assigneeId\": \"u-3\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.assigneeId").value("Choose someone on this project."));
        // A task they already have keeps them, and can still be edited.
        patchJson("/api/tasks/t-147", "{\"priority\": \"low\"}").andExpect(status().isOk());
        // Already on Customer Portal: the project can still be saved. Not on Field Service: can't be added.
        patchJson("/api/projects/p-web", "{\"name\": \"Customer Portal\"}").andExpect(status().isOk());
        patchJson("/api/projects/p-fld", "{\"memberIds\": [\"u-1\", \"u-4\", \"u-6\", \"u-3\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.memberIds").value("Choose people from this workspace."));
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"@Marcus Chen are you there?\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.notifiedUserIds", not(hasItem(MARCUS))))
                .andExpect(jsonPath("$.message.mentionIds", not(hasItem(MARCUS))));
    }

    @Test
    void aRemovedAccountCantSignIn() throws Exception {
        postJson("/api/admin/users", """
                {"name": "Temp Contractor", "email": "temp@devflow.example", "title": "", "role": "member",
                 "password": "temporary-pass-123"}""").andExpect(status().isCreated());
        String id = jdbc.queryForObject("SELECT id FROM users WHERE email = 'temp@devflow.example'", String.class);
        deactivatedAgo(id, "31 DAY");
        deleteRequest("/api/admin/users/" + id).andExpect(status().isOk());

        mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"temp@devflow.example\", \"password\": \"temporary-pass-123\"}"))
                .andExpect(status().isUnauthorized());
        postJson("/api/admin/users", """
                {"name": "Temp Again", "email": "temp@devflow.example", "title": "", "role": "member",
                 "password": "temporary-pass-456"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email")
                        .value("A removed account uses this email. Restore it from the Removed tab instead."));
    }

    @Test
    void everyAccountOperationIsInTheAuditLog() throws Exception {
        postJson("/api/admin/users", """
                {"name": "Audit Person", "email": "audit@devflow.example", "title": "", "role": "member",
                 "password": "audit-password-123"}""").andExpect(status().isCreated());
        String id = jdbc.queryForObject("SELECT id FROM users WHERE email = 'audit@devflow.example'", String.class);
        patchJson("/api/admin/users/" + id, "{\"role\": \"viewer\"}").andExpect(status().isOk());
        putJson("/api/admin/users/" + id + "/password", "{\"password\": \"another-password-1\"}")
                .andExpect(status().isNoContent());
        patchJson("/api/admin/users/" + id, "{\"active\": false}").andExpect(status().isOk());
        patchJson("/api/admin/users/" + id, "{\"active\": true}").andExpect(status().isOk());
        patchJson("/api/admin/users/" + id, "{\"active\": false}").andExpect(status().isOk());
        deactivatedAgo(id, "30 DAY");
        deleteRequest("/api/admin/users/" + id).andExpect(status().isOk());
        postEmpty("/api/admin/users/" + id + "/restore").andExpect(status().isOk());

        getJson("/api/admin/audit-log?userId=" + id)
                .andExpect(jsonPath("$.totalItems").value(8))
                .andExpect(jsonPath("$.items[*].action", containsInAnyOrder("account.restored", "account.removed",
                        "account.deactivated", "account.reactivated", "account.deactivated",
                        "account.password_reset", "account.role_changed", "account.created")))
                .andExpect(jsonPath("$.items[*].actorId", everyItem(is(ADMIN))))
                .andExpect(jsonPath("$.items[*].summary",
                        hasItem("Changed Audit Person's role from member to viewer")));

        // A refused operation leaves no entry.
        deleteRequest("/api/admin/users/" + id).andExpect(status().isOk());
        deleteRequest("/api/admin/users/" + id).andExpect(status().isConflict());
        getJson("/api/admin/audit-log?userId=" + id).andExpect(jsonPath("$.totalItems").value(9));
    }

    @Test
    void theTeamListPagesAndFilters() throws Exception {
        getJson("/api/admin/users?status=active&size=2&page=0")
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalItems").value(6))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.items[0].name").value("Alex Rivera")) // by name
                .andExpect(jsonPath("$.counts.active").value(6))
                .andExpect(jsonPath("$.counts.deactivated").value(2))
                .andExpect(jsonPath("$.counts.removed").value(0));
        getJson("/api/admin/users?status=active&size=2&page=2")
                .andExpect(jsonPath("$.items[*].name", contains("Priya Natarajan", "Sofia Alvarez")));
        getJson("/api/admin/users?status=active&q=NATARAJAN")
                .andExpect(jsonPath("$.items[*].id", contains("u-2")));
        getJson("/api/admin/users?status=active&q=devflow.example&role=viewer")
                .andExpect(jsonPath("$.items[*].id", contains("u-6")));
        getJson("/api/admin/users?status=active&q=%25")
                .andExpect(jsonPath("$.totalItems").value(0)); // % is searched for, not a wildcard
        getJson("/api/admin/users?status=deactivated&eligibleOnly=true")
                .andExpect(jsonPath("$.items[*].id", contains(LEO))); // Mia (12 days) isn't eligible yet
        getJson("/api/admin/users?status=nobody").andExpect(status().isBadRequest());
    }
}
