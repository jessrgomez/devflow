package com.devflow.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/** GET /api/search against the demo data. */
class SearchIT extends ApiIntegrationTest {

    private ResultActions search(String query) throws Exception {
        return mvc.perform(get("/api/search").param("q", query).with(signedIn()));
    }

    @Test
    void anExactTaskIdComesFirst() throws Exception {
        search("web-142")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("web-142"))
                .andExpect(jsonPath("$.results[0].type").value("task"))
                .andExpect(jsonPath("$.results[0].key").value("WEB-142"))
                .andExpect(jsonPath("$.results[0].title").value("Build responsive invoice history table"))
                .andExpect(jsonPath("$.results[0].subtitle").value("Customer Portal · Alex Rivera"))
                .andExpect(jsonPath("$.results[0].status").value("in_progress"))
                .andExpect(jsonPath("$.results[0].projectKey").value("WEB"));
    }

    @Test
    void findsTasksByPartialTitleAndBugsSeparately() throws Exception {
        search("invoice")
                .andExpect(jsonPath("$.results[?(@.type == 'task')].key", hasItem("WEB-142")));
        search("safari")
                .andExpect(jsonPath("$.results[?(@.type == 'bug')].key", hasItem("WEB-145")))
                .andExpect(jsonPath("$.results[?(@.type == 'task')].key", not(hasItem("WEB-145"))));
    }

    @Test
    void findsBugsBySeverityAndTasksByStatus() throws Exception {
        search("critical")
                .andExpect(jsonPath("$.results[?(@.type == 'bug')].key", hasItems("WEB-145", "WEB-127")));
        search("in qa")
                .andExpect(jsonPath("$.results[?(@.type == 'task')].key", hasItems("WEB-133", "WEB-136")));
        search("alex rivera") // by assignee
                .andExpect(jsonPath("$.results[?(@.type == 'task')].subtitle", everyItem(endsWith("Alex Rivera"))))
                .andExpect(jsonPath("$.results[?(@.type == 'task')]", hasSize(5)));
    }

    @Test
    void findsPeopleProjectsTestCasesAndReleases() throws Exception {
        search("priya")
                .andExpect(jsonPath("$.results[?(@.type == 'person')].title", hasItem("Priya Natarajan")))
                .andExpect(jsonPath("$.results[?(@.type == 'person')].subtitle",
                        hasItem("QA Engineer · priya.natarajan@devflow.example")));
        search("portal")
                .andExpect(jsonPath("$.results[?(@.type == 'project')].key", hasItem("WEB")));
        search("TC-342")
                .andExpect(jsonPath("$.results[?(@.type == 'testCase')].key", hasItem("TC-342")));
        search("2.14")
                .andExpect(jsonPath("$.results[?(@.type == 'release')].key", hasItem("2.14.0")))
                .andExpect(jsonPath("$.results[?(@.type == 'release')].status", hasItem("planned")));
        search("payments api") // releases by their project's name
                .andExpect(jsonPath("$.results[?(@.type == 'release')].key", hasItem("1.8.2")));
    }

    @Test
    void peopleWhoCantSignInAreNotFound() throws Exception {
        search("leo park").andExpect(jsonPath("$.results[?(@.type == 'person')]").isEmpty()); // deactivated (demo)
        jdbc.update("UPDATE users SET active = FALSE, deactivated_at = UTC_TIMESTAMP(3) - INTERVAL 40 DAY, "
                + "deleted_at = UTC_TIMESTAMP(3) WHERE id = 'u-3'");
        search("marcus").andExpect(jsonPath("$.results[?(@.type == 'person')]").isEmpty()); // removed
        // Their work is still found.
        search("WEB-147").andExpect(jsonPath("$.results[0].key").value("WEB-147"));
    }

    @Test
    void handlesNoMatchesAndSpecialCharactersSafely() throws Exception {
        search("zzzz no such thing").andExpect(jsonPath("$.total").value(0));
        search("%").andExpect(jsonPath("$.total").value(0)); // % is searched for, not a wildcard
        search("_").andExpect(jsonPath("$.total").value(0));
        search("'; DROP TABLE users; --")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
        assertThat(count("SELECT COUNT(*) FROM users")).isPositive();
    }

    @Test
    void limitsResultsPerCategoryAndSaysWhenThereAreMore() throws Exception {
        getJson("/api/search?q=web&limit=2")
                .andExpect(jsonPath("$.results[?(@.type == 'task')]", hasSize(2)))
                .andExpect(jsonPath("$.truncated", hasItem("task")));
        getJson("/api/search?q=web&limit=999")
                .andExpect(jsonPath("$.results[?(@.type == 'task')]", hasSize(10))); // capped at 10
    }

    @Test
    void emptyShortAndLongSearches() throws Exception {
        search("").andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        search("   a ").andExpect(jsonPath("$.total").value(0));
        search("x".repeat(101))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.q").value("Search for 100 characters or fewer."));
    }

    @Test
    void needsSignInAndWorksForEveryRole() throws Exception {
        actAs(null);
        search("web").andExpect(status().isUnauthorized());
        actAs(VIEWER);
        search("web-142").andExpect(status().isOk()).andExpect(jsonPath("$.results[0].key").value("WEB-142"));
        // Nothing admin-only: no account states or removal dates in any result.
        search("devflow.example")
                .andExpect(jsonPath("$.results[*].type", everyItem(is("person"))))
                .andExpect(jsonPath("$.results[0].deactivatedAt").doesNotExist());
    }
}
