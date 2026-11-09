package com.devflow.common;

/**
 * 409: the request is valid, but the record isn't in a state that allows it. The message is shown to
 * the user; {@code code} (ErrorCodes) says why, and {@code current}, when set, is the record as it is
 * now (sent back as "current" so a client can show it next to its own change).
 */
public class ConflictException extends RuntimeException {

    private final String code;
    private final transient Object current;

    public ConflictException(String message) {
        this(message, ErrorCodes.CONFLICT, null);
    }

    public ConflictException(String message, String code, Object current) {
        super(message);
        this.code = code;
        this.current = current;
    }

    /** The record changed since the version the client edited. */
    public static ConflictException outdated(String message, Object current) {
        return new ConflictException(message, ErrorCodes.VERSION_CONFLICT, current);
    }

    public String code() {
        return code;
    }

    public Object current() {
        return current;
    }
}
