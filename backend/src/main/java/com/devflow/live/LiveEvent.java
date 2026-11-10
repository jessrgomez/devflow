package com.devflow.live;

import java.util.List;
import java.util.Set;

/**
 * One change for the open browsers (published by {@link LiveUpdates}, sent by
 * {@link LiveConnections} once the transaction has committed).
 *
 * @param type        what happened, e.g. "task.saved" (see LiveUpdates)
 * @param projectId   the project it belongs to, or null for workspace-wide changes
 * @param data        the saved record, in the same JSON shape the REST API returns
 * @param recipientId only this user's browsers receive it; null means everyone signed in
 * @param audienceIds when set, only these people receive it (and only if they can still see the
 *                    project), e.g. the members of a private channel; null means no such limit
 */
record LiveEvent(String type, String projectId, Object data, String recipientId, Set<String> audienceIds) {

    LiveEvent(String type, String projectId, Object data, String recipientId) {
        this(type, projectId, data, recipientId, null);
    }

    /** An account changed (deactivated, password, role): its open connections are checked again. */
    record AccountChanged(String userId) {
    }

    /** Phones were signed out (DeviceSessions): their open connections are closed. */
    record DeviceSessionsEnded(List<String> sessionIds) {
    }
}
