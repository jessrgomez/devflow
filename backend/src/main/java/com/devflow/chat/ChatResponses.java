package com.devflow.chat;

import java.time.Instant;
import java.util.List;

/** The JSON shapes of the Team Chat API (chatService.js). */
public final class ChatResponses {

    private ChatResponses() {
    }

    /**
     * memberIds: who is in a private channel (sorted; empty for a public channel, which is open to the project).
     * isProjectGroup: the project's own group, shown under the project's name.
     */
    public record ChannelResponse(String id, String projectId, String name, String description, boolean isPrivate,
            boolean isProjectGroup, List<String> memberIds, String createdById, Instant createdAt) {

        static ChannelResponse from(Channel channel) {
            return new ChannelResponse(channel.getId(), channel.getProjectId(), channel.getName(),
                    channel.getDescription(), channel.isPrivate(), channel.isProjectGroup(), sortedMembers(channel),
                    channel.getCreatedById(), channel.getCreatedAt());
        }
    }

    /** A channel with the signed-in user's view of it. Unread means newer than your read marker and by someone else. */
    public record ChannelSummaryResponse(String id, String projectId, String name, String description,
            boolean isPrivate, boolean isProjectGroup, List<String> memberIds, String createdById, Instant createdAt,
            long messageCount, Instant lastMessageAt, long unreadCount, long unreadMentionCount) {
    }

    static List<String> sortedMembers(Channel channel) {
        return channel.getMemberIds().stream().sorted().toList();
    }

    /** A ticket discussion: the conversation of one task that has messages. */
    public record DiscussionResponse(String taskId, long messageCount, Instant lastMessageAt, long unreadCount,
            long unreadMentionCount) {
    }

    /** kind: "user", or "system" for a DevFlow Bot message (authorId is who it is about). */
    /** linkUrl: a link DevFlow Bot's message offers as a button ("Join call"), or null. */
    public record MessageResponse(String id, String projectId, String conversationType, String conversationId,
            String kind, String authorId, String body, List<String> mentionIds, Instant createdAt, String linkUrl) {

        static MessageResponse from(Message message) {
            return new MessageResponse(message.getId(), message.getProjectId(), message.getConversationType(),
                    message.getConversationId(), message.getKind(), message.getAuthorId(), message.getBody(),
                    message.getMentionIds(), message.getCreatedAt(), message.getLinkUrl());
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
