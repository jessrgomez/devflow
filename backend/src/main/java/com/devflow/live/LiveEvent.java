package com.devflow.live;

/**
 * One change for the open browsers (published by {@link LiveUpdates}, sent by
 * {@link LiveConnections} once the transaction has committed).
 *
 * @param type        what happened, e.g. "task.saved" (see LiveUpdates)
 * @param projectId   the project it belongs to, or null for workspace-wide changes
 * @param data        the saved record, in the same JSON shape the REST API returns
 * @param recipientId only this user's browsers receive it; null means everyone signed in
 */
record LiveEvent(String type, String projectId, Object data, String recipientId) {

    /** An account changed (deactivated, password, role): its open connections are checked again. */
    record AccountChanged(String userId) {
    }
}
