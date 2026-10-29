package com.devflow.common;

/** 401: not signed in, or the email and password didn't match. */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
