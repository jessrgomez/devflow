package com.devflow.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.devflow.ApiIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

class ChatIT extends ApiIntegrationTest {

    @Test
    void aTicketMessageNotifiesWhoItMentionsAndTheAssigneeOnce() throws Exception {
        // WEB-147 is assigned to Marcus (u-3). "mail@Priya..." is not a mention.
        postJson("/api/tasks/t-147/messages", """
                {"body": "  @Hana Kim and @Marcus Chen, please look. mail@Priya Natarajan  "}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message.body").value("@Hana Kim and @Marcus Chen, please look. mail@Priya Natarajan"))
                .andExpect(jsonPath("$.message.conversationType").value("ticket"))
                .andExpect(jsonPath("$.message.mentionIds", contains("u-3", "u-6")))
                .andExpect(jsonPath("$.notifiedUserIds", contains("u-3", "u-6")));

        assertThat(count("select count(*) from notifications where user_id = 'u-3' and target = 'WEB-147'"
                + " and type = 'mention' and message = 'mentioned you in the discussion on'"
                + " and subject_type = 'message' and subject_task_key = 'WEB-147'")).isEqualTo(1);
        assertThat(count("select count(*) from notifications where user_id = 'u-2' and target = 'WEB-147'")).isZero();
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].type").value("comment"))
                .andExpect(jsonPath("$[0].target").value("WEB-147"));
    }

    @Test
    void aReplyNotifiesTheAssigneeButNobodyIsNotifiedAboutThemselves() throws Exception {
        postJson("/api/tasks/t-136/messages", "{\"body\": \"Looks good to me\"}")
                .andExpect(jsonPath("$.notifiedUserIds", contains("u-2")));
        assertThat(count("select count(*) from notifications where user_id = 'u-2' and type = 'discussion'"))
                .isEqualTo(1);

        postJson("/api/channels/c-web-general/messages", "{\"body\": \"Note to self, @Alex Rivera\"}")
                .andExpect(jsonPath("$.message.mentionIds", contains("u-1")))
                .andExpect(jsonPath("$.notifiedUserIds", empty()));
    }

    @Test
    void rejectsEmptyAndOverlongMessages() throws Exception {
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"   \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.body").value("Write a message first."));
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"" + "x".repeat(2001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.body").value("Messages can be up to 2000 characters."));
        postJson("/api/channels/c-web-general/messages", "{\"body\": \"" + "x".repeat(2000) + "\"}")
                .andExpect(status().isCreated());
        postJson("/api/channels/c-nope/messages", "{\"body\": \"hi\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("This channel no longer exists."));
    }

    @Test
    void readingAConversationClearsItsUnreadCountAndNotifications() throws Exception {
        getJson("/api/projects/p-web/discussions")
                .andExpect(jsonPath("$[?(@.taskId == 't-136')].unreadCount").value(1))
                .andExpect(jsonPath("$[?(@.taskId == 't-136')].unreadMentionCount").value(1));
        String before = getJson("/api/tasks/t-136/messages").andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(before, "$.lastReadAt")).isNotNull();

        String read = putEmpty("/api/tasks/t-136/read").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        getJson("/api/projects/p-web/discussions")
                .andExpect(jsonPath("$[?(@.taskId == 't-136')].unreadCount").value(0))
                .andExpect(jsonPath("$[?(@.taskId == 't-136')].unreadMentionCount").value(0));
        getJson("/api/tasks/t-136/messages")
                .andExpect(jsonPath("$.lastReadAt").value((String) JsonPath.read(read, "$.lastReadAt")));
        getJson("/api/notifications").andExpect(jsonPath("$[?(@.id == 'n-1')].read").value(true));
    }

    @Test
    void createsChannelsWithTheFormsRules() throws Exception {
        postJson("/api/projects/p-web/channels", "{\"name\": \"release-notes\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("release-notes"))
                .andExpect(jsonPath("$.description").value(""));
        getJson("/api/projects/p-web/channels")
                .andExpect(jsonPath("$[-1].name").value("release-notes"))
                .andExpect(jsonPath("$[-1].unreadCount").value(0))
                .andExpect(jsonPath("$[-1].lastMessageAt").value(nullValue()));
        getJson("/api/projects/p-web/activity?limit=1")
                .andExpect(jsonPath("$[0].action").value("created the channel"))
                .andExpect(jsonPath("$[0].target").value("#release-notes"));

        postJson("/api/projects/p-web/channels", "{\"name\": \"general\", \"description\": \"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").value("#general already exists in this project."));
        postJson("/api/projects/p-web/channels", "{\"name\": \"tickets\"}")
                .andExpect(jsonPath("$.errors.name").value("“tickets” is reserved. Choose another name."));
        postJson("/api/projects/p-web/channels", "{\"name\": \"Release Notes\"}")
                .andExpect(jsonPath("$.errors.name")
                        .value("Use lowercase letters and numbers, separated by single hyphens (like release-notes)."));
        postJson("/api/projects/p-pay/channels", "{\"name\": \"frontend\"}").andExpect(status().isCreated());
    }

    @Test
    void onlyProjectMembersCanPost() throws Exception {
        actAs(MANAGER);
        postJson("/api/projects", """
                {"name": "Data Platform", "key": "DATA", "color": "#344054", "memberIds": ["u-3"]}""")
                .andExpect(status().isCreated());
        String channel = postJson("/api/projects/p-data/channels", "{\"name\": \"general\"}")
                .andReturn().getResponse().getContentAsString();
        String channelId = JsonPath.read(channel, "$.id");

        actAs(MEMBER);
        postJson("/api/channels/" + channelId + "/messages", "{\"body\": \"hello\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only members of this project can post here."));
    }
}
