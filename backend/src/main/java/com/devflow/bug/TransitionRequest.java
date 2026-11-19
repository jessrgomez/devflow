package com.devflow.bug;

/**
 * Moves a bug along the workflow. expectedStatus is the status the person saw: if the
 * bug has moved since, nothing happens and they get a 409 version_conflict asking them to
 * look again, with the bug as it is now.
 */
public record TransitionRequest(String action, String expectedStatus, String note) {
}
