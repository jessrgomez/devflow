package com.devflow.common;

/** 403. The message is shown to the user; {@code code} (ErrorCodes) says why. */
public class ForbiddenException extends RuntimeException {

    private final String code;

    public ForbiddenException(String message) {
        this(message, ErrorCodes.FORBIDDEN);
    }

    public ForbiddenException(String message, String code) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
