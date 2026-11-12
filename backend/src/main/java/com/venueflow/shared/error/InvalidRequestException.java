package com.venueflow.shared.error;

import java.util.Map;

/** A business or request rule was violated. Mapped to HTTP 400 with per-field details. */
public class InvalidRequestException extends RuntimeException {

    private final Map<String, String> fieldErrors;

    public InvalidRequestException(String message, String field, String fieldMessage) {
        super(message);
        this.fieldErrors = Map.of(field, fieldMessage);
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
