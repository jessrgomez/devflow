package com.devflow.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Which notifications one person wants (notification_preferences). Every kind is on by default. */
@Entity
@Table(name = "notification_preferences")
public class NotificationPreferences {

    @Id
    @Column(name = "user_id")
    private String userId;

    private boolean assigned = true;

    private boolean mentions = true;

    private boolean discussions = true;

    @Column(name = "bug_updates")
    private boolean bugUpdates = true;

    protected NotificationPreferences() {
    }

    public NotificationPreferences(String userId) {
        this.userId = userId;
    }

    /** Is this kind of notification (NotificationService's type) wanted? Unknown kinds are. */
    public boolean wants(String type) {
        return switch (type) {
            case "assigned" -> assigned;
            case "mention" -> mentions;
            case "discussion" -> discussions;
            case "bug_status" -> bugUpdates;
            default -> true;
        };
    }

    public void set(boolean assigned, boolean mentions, boolean discussions, boolean bugUpdates) {
        this.assigned = assigned;
        this.mentions = mentions;
        this.discussions = discussions;
        this.bugUpdates = bugUpdates;
    }

    public String getUserId() {
        return userId;
    }

    public boolean isAssigned() {
        return assigned;
    }

    public boolean isMentions() {
        return mentions;
    }

    public boolean isDiscussions() {
        return discussions;
    }

    public boolean isBugUpdates() {
        return bugUpdates;
    }
}
