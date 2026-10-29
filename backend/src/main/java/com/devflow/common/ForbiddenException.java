package com.devflow.common;

/** 403. The message is shown to the user. */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
