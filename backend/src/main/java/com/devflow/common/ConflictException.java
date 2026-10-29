package com.devflow.common;

/** 409: the request is valid, but the record isn't in a state that allows it. The message is shown to the user. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
