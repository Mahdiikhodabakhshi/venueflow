package com.venueflow.event.domain.enums;

/** Lifecycle status. Persisted as a string (see {@code chk_events_status_valid} in Liquibase). */
public enum EventStatus {
    DRAFT,
    PUBLISHED,
    CANCELLED,
    COMPLETED
}
