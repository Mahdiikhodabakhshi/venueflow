package com.venueflow.shared.error;

/**
 * Business state or capacity conflict (HTTP 409 Conflict): invalid publish transition, closed
 * booking window, or insufficient remaining capacity.
 */
public class ResourceConflictException extends RuntimeException {

    private final String code;
    private final Integer remainingCapacity;

    public ResourceConflictException(String code, String message) {
        this(code, message, null);
    }

    public ResourceConflictException(String code, String message, Integer remainingCapacity) {
        super(message);
        this.code = code;
        this.remainingCapacity = remainingCapacity;
    }

    public String getCode() {
        return code;
    }

    public Integer getRemainingCapacity() {
        return remainingCapacity;
    }
}
