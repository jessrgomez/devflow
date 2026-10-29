package com.devflow.common;

/** 404. The message is shown to the user, e.g. "This task no longer exists." */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
