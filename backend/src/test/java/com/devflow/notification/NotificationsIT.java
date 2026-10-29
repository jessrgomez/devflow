package com.devflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;

class NotificationsIT extends ApiIntegrationTest {

    @Test
    void listsOnlyYourNotificationsNewestFirstWithTheActor() throws Exception {
        postJson("/api/tasks/t-147/messages", "{\"body\": \"@Marcus Chen ping\"}").andExpect(status().isCreated());

        String body = getJson("/api/notifications")
                .andExpect(jsonPath("$[*].userId", everyItem(is("u-1"))))
                .andExpect(jsonPath("$[0].id").value("n-1"))
                .andExpect(jsonPath("$[0].actor.name").value("Priya Natarajan"))
                .andExpect(jsonPath("$[0].subject.messageId").value("m-web-136-2"))
                .andExpect(jsonPath("$[0].subject.channelName").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        // A deploy notification opens nothing: its subject is null.
        List<Object> deploySubjects = JsonPath.read(body, "$[?(@.id == 'n-5')].subject");
        assertThat(deploySubjects).containsExactly((Object) null);
    }

    @Test
    void markingReadChangesOnlyYourUnreadNotifications() throws Exception {
        postJson("/api/tasks/t-147/messages", "{\"body\": \"@Marcus Chen ping\"}").andExpect(status().isCreated());
        String marcusNotification = jdbc.queryForObject(
                "select id from notifications where user_id = 'u-3' order by created_at desc limit 1", String.class);

        patchJson("/api/notifications", """
                {"ids": ["n-1", "n-nope", "%s"], "read": true}""".formatted(marcusNotification))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ids", contains("n-1")));
        patchJson("/api/notifications", "{\"ids\": [\"n-1\"], \"read\": true}")
                .andExpect(jsonPath("$.ids", empty()));
        assertThat(count("select count(*) from notifications where id = ? and is_read = false", marcusNotification))
                .isEqualTo(1);

        patchJson("/api/notifications", "{\"ids\": [\"n-1\"], \"read\": false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.read").value("Notifications can only be marked as read."));
    }
}
