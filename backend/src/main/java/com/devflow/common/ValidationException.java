package com.devflow.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 400 with { fieldName: message }, the same shape the frontend validators
 * return. The first message is also the response's "detail".
 */
public class ValidationException extends RuntimeException {

    private final Map<String, String> errors;

    public ValidationException(Map<String, String> errors) {
        super(errors.values().iterator().next());
        this.errors = Collections.unmodifiableMap(new LinkedHashMap<>(errors));
    }

    public static ValidationException of(String field, String message) {
        return new ValidationException(Map.of(field, message));
    }

    public Map<String, String> errors() {
        return errors;
    }
}
