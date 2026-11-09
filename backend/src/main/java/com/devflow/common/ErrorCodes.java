package com.devflow.common;

import org.springframework.http.HttpStatusCode;

/**
 * The "code" of every error answer: a stable, machine-readable reason next to "detail" (the message
 * shown to the user, which may be reworded). Clients that act on errors without a person reading
 * them, such as the Android app replaying changes made offline, decide by the code.
 */
public final class ErrorCodes {

    // 400
    public static final String VALIDATION_FAILED = "validation_failed";
    public static final String INVALID_REQUEST = "invalid_request";
    public static final String INVALID_IDEMPOTENCY_KEY = "invalid_idempotency_key";
    public static final String UPLOAD_TOO_LARGE = "upload_too_large";
    // 401
    public static final String UNAUTHORIZED = "unauthorized";
    // 403: why the change or page isn't allowed
    public static final String FORBIDDEN = "forbidden";
    public static final String CSRF_FAILED = "csrf_failed";
    /** Not a member of the project (or it isn't visible to them). */
    public static final String NOT_MEMBER = "not_member";
    /** Their workspace role sees projects but can't change anything. */
    public static final String READ_ONLY = "read_only";
    /** Turned off for this person in this project (member restrictions). */
    public static final String RESTRICTED = "restricted";
    /** Their role can't see this module (bugs.view, qa.view...) in this project. */
    public static final String MODULE_UNAVAILABLE = "module_unavailable";
    // 404
    public static final String NOT_FOUND = "not_found";
    // 409
    /** The record isn't in a state that allows this (e.g. a bug already closed). */
    public static final String CONFLICT = "conflict";
    /** The record changed since the version the client edited; "current" holds the latest one when known. */
    public static final String VERSION_CONFLICT = "version_conflict";
    /** Another change saved at the same moment stopped this one; trying again usually works. */
    public static final String WRITE_CONFLICT = "write_conflict";
    /** A request with this Idempotency-Key is still running. */
    public static final String IDEMPOTENCY_IN_PROGRESS = "idempotency_in_progress";
    // 422
    /** This Idempotency-Key was already used for a different request. */
    public static final String IDEMPOTENCY_KEY_REUSED = "idempotency_key_reused";
    // 429
    public static final String RATE_LIMITED = "rate_limited";
    // 500
    public static final String SERVER_ERROR = "server_error";

    private ErrorCodes() {
    }

    /** For errors that carry no code of their own (Spring MVC's: unknown URL, wrong method...). */
    public static String forStatus(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> INVALID_REQUEST;
            case 401 -> UNAUTHORIZED;
            case 403 -> FORBIDDEN;
            case 404 -> NOT_FOUND;
            case 409 -> CONFLICT;
            case 413 -> UPLOAD_TOO_LARGE;
            case 429 -> RATE_LIMITED;
            default -> status.is5xxServerError() ? SERVER_ERROR : "http_" + status.value();
        };
    }
}
