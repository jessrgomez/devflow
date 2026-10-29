package com.devflow.chat;

import java.time.Instant;
import java.util.List;

/** The JSON shapes of the Team Chat API (chatService.js). */
public final class ChatResponses {

    private ChatResponses() {
    }

    public record ChannelResponse(String id, String projectId, String name, String description, String createdById,
            Instant createdAt) {

        static ChannelResponse from(Channel channel) {
            return new ChannelResponse(channel.getId(), channel.getProjectId(), channel.getName(),
                    channel.getDescription(), channel.getCreatedById(), channel.getCreatedAt());
        }
    }

    /** A channel with the signed-in user's view of it. Unread means newer than your read marker and by someone else. */
    public record ChannelSummaryResponse(String id, String projectId, String name, String description,
            String createdById, Instant createdAt, long messageCount, Instant lastMessageAt, long unreadCount,
            long unreadMentionCount) {
    }

    /** A ticket discussion: the conversation of one task that has messages. */
    public record DiscussionResponse(String taskId, long messageCount, Instant lastMessageAt, long unreadCount,
            long unreadMentionCount) {
    }

    public record MessageResponse(String id, String projectId, String conversationType, String conversationId,
            String authorId, String body, List<String> mentionIds, Instant createdAt) {

        static MessageResponse from(Message message) {
            return new MessageResponse(message.getId(), message.getProjectId(), message.getConversationType(),
                    message.getConversationId(), message.getAuthorId(), message.getBody(), message.getMentionIds(),
                    message.getCreatedAt());
        }
    }

    /** Messages oldest first; lastReadAt is your read marker before this visit (null if never read). */
    public record ConversationResponse(List<MessageResponse> messages, Instant lastReadAt) {
    }

    public record PostedMessageResponse(MessageResponse message, List<String> notifiedUserIds) {
    }

    public record ReadResponse(Instant lastReadAt) {
    }
}
