package com.devflow.chat;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** A chat message. The body is plain text; "@Full Name" mentions are worked out by the server. */
@Entity
@Table(name = "messages")
public class Message {

    @Id
    private String id;

    @Column(name = "project_id")
    private String projectId;

    @Column(name = "conversation_type")
    private String conversationType;

    /** A channel id, or the task id for a ticket discussion. */
    @Column(name = "conversation_id")
    private String conversationId;

    @Column(name = "author_id")
    private String authorId;

    private String body;

    @ElementCollection
    @CollectionTable(name = "message_mentions", joinColumns = @JoinColumn(name = "message_id"))
    @OrderColumn(name = "position")
    @Column(name = "user_id")
    private List<String> mentionIds = new ArrayList<>();

    @Column(name = "created_at")
    private Instant createdAt;

    protected Message() {
    }

    Message(String id, String projectId, Conversation conversation, String authorId, String body,
            List<String> mentionIds, Instant createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.conversationType = conversation.type();
        this.conversationId = conversation.id();
        this.authorId = authorId;
        this.body = body;
        this.mentionIds = new ArrayList<>(mentionIds);
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getProjectId() {
        return projectId;
    }

    public String getConversationType() {
        return conversationType;
    }

    public String getConversationId() {
        return conversationId;
    }

    public String getAuthorId() {
        return authorId;
    }

    public String getBody() {
        return body;
    }

    public List<String> getMentionIds() {
        return List.copyOf(mentionIds);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
