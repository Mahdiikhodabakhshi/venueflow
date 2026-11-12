package com.venueflow.shared.error;

public class EventNotFoundException extends RuntimeException {

    private final Long eventId;

    public EventNotFoundException(Long eventId) {
        super("Event " + eventId + " was not found.");
        this.eventId = eventId;
    }

    public Long getEventId() {
        return eventId;
    }
}
