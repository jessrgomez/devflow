package com.devflow.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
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
    void aPrivateChannelDoesNotExistForThoseOutsideIt() throws Exception {
        String gone = "This channel no longer exists.";
        // Alex is on the Customer Portal but not in #leads (Sofia and Daniel are).
        getJson("/api/projects/p-web/channels").andExpect(jsonPath("$[*].name", not(hasItem("leads"))));
        getJson("/api/channels/c-web-leads/messages").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(gone));
        postJson("/api/channels/c-web-leads/messages", "{\"body\": \"hi\"}").andExpect(status().isNotFound());
        putEmpty("/api/channels/c-web-leads/read").andExpect(status().isNotFound());
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-1\"]}").andExpect(status().isNotFound());

        actAs(ADMIN); // a member
        getJson("/api/projects/p-web/channels")
                .andExpect(jsonPath("$[?(@.name == 'leads')].isPrivate", contains(true)))
                .andExpect(jsonPath("$[?(@.name == 'leads')].memberIds[*]", contains("u-4", "u-5")))
                .andExpect(jsonPath("$[?(@.name == 'general')].isPrivate", contains(false)));
        getJson("/api/channels/c-web-leads/messages").andExpect(jsonPath("$.messages", hasSize(1)));

        // No bypass: an admin who isn't in a private channel doesn't see it either.
        actAs(MANAGER);
        String created = postJson("/api/projects/p-web/channels",
                "{\"name\": \"qa-hiring\", \"isPrivate\": true, \"memberIds\": [\"u-2\"]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isPrivate").value(true))
                .andExpect(jsonPath("$.memberIds", contains("u-2", "u-4")))
                .andReturn().getResponse().getContentAsString();
        String channelId = JsonPath.read(created, "$.id");
        actAs(ADMIN);
        getJson("/api/projects/p-web/channels").andExpect(jsonPath("$[*].name", not(hasItem("qa-hiring"))));
        getJson("/api/channels/" + channelId + "/messages").andExpect(status().isNotFound());
    }

    @Test
    void privateChannelsAreKeptOutOfTheActivityFeedAndOnlyTakeProjectMembers() throws Exception {
        postJson("/api/projects/p-web/channels",
                "{\"name\": \"design-sync\", \"isPrivate\": true, \"memberIds\": [\"u-6\"]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.memberIds", contains("u-1", "u-6")));
        getJson("/api/projects/p-web/activity?limit=5")
                .andExpect(jsonPath("$[*].target", not(hasItem("#design-sync"))));

        // Leo isn't on the Customer Portal.
        postJson("/api/projects/p-web/channels",
                "{\"name\": \"secret\", \"isPrivate\": true, \"memberIds\": [\"u-7\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.memberIds").value("Choose people on this project."));
        // memberIds mean nothing for a public channel: it's open to the project.
        postJson("/api/projects/p-web/channels", "{\"name\": \"open\", \"memberIds\": [\"u-7\"]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isPrivate").value(false))
                .andExpect(jsonPath("$.memberIds", empty()));
    }

    @Test
    void onlyAPrivateChannelsMembersCanBeMentionedInIt() throws Exception {
        actAs(MANAGER);
        postJson("/api/channels/c-web-leads/messages", "{\"body\": \"@Daniel Okafor and @Alex Rivera, thoughts?\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message.mentionIds", contains("u-5")))
                .andExpect(jsonPath("$.notifiedUserIds", contains("u-5")));
    }

    @Test
    void membersChangeWhoIsInAPrivateChannel() throws Exception {
        actAs(ADMIN);
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-5\", \"u-1\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberIds", contains("u-1", "u-4", "u-5")));

        actAs(MEMBER); // added: Alex now sees it, then leaves
        getJson("/api/channels/c-web-leads/messages").andExpect(status().isOk());
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-5\"]}").andExpect(status().isOk());
        getJson("/api/channels/c-web-leads/messages").andExpect(status().isNotFound());

        actAs(MANAGER);
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": []}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.memberIds").value("A private channel needs at least one member."));
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-4\", \"u-7\"]}")
                .andExpect(jsonPath("$.errors.memberIds").value("Choose people on this project."));
        putJson("/api/channels/c-web-general/members", "{\"memberIds\": [\"u-4\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.memberIds").value("Public channels are open to everyone on the project."));

        actAs(VIEWER); // Hana, on the project but not in the channel: as if it didn't exist
        putJson("/api/channels/c-web-leads/members", "{\"memberIds\": [\"u-6\"]}").andExpect(status().isNotFound());
    }

    @Test
    void onlyProjectMembersCanPost() throws Exception {
        actAs(MANAGER);
        postJson("/api/projects", """
                {"name": "Data Platform", "key": "DATA", "color": "#344054", "memberIds": ["u-3"]}""")
                .andExpect(status().isCreated());
        // The project's group (#general) comes with the project.
        String channel = getJson("/api/projects/p-data/channels").andReturn().getResponse().getContentAsString();
        String channelId = JsonPath.read(channel, "$[0].id");

        actAs(MEMBER);
        postJson("/api/channels/" + channelId + "/messages", "{\"body\": \"hello\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("You’re not a member of this project."));
    }
}
