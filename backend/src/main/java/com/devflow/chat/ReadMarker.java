package com.devflow.chat;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;

/** When a user last read a conversation. Later messages by others are unread. */
@Entity
@Table(name = "read_markers")
@IdClass(ReadMarker.Key.class)
public class ReadMarker {

    public record Key(String userId, String conversationType, String conversationId) implements Serializable {

        static Key of(String userId, Conversation conversation) {
            return new Key(userId, conversation.type(), conversation.id());
        }
    }

    @Id
    @Column(name = "user_id")
    private String userId;

    @Id
    @Column(name = "conversation_type")
    private String conversationType;

    @Id
    @Column(name = "conversation_id")
    private String conversationId;

    @Column(name = "last_read_at")
    private Instant lastReadAt;

    protected ReadMarker() {
    }

    ReadMarker(Key key, Instant lastReadAt) {
        this.userId = key.userId();
        this.conversationType = key.conversationType();
        this.conversationId = key.conversationId();
        this.lastReadAt = lastReadAt;
    }

    public Instant getLastReadAt() {
        return lastReadAt;
    }

    void setLastReadAt(Instant lastReadAt) {
        this.lastReadAt = lastReadAt;
    }
}
