package com.venueflow.event.application.dto;

import com.venueflow.event.domain.enums.EventStatus;
import java.time.Instant;

/**
 * API representation of an event. All timestamps are UTC instants serialized as ISO-8601 with "Z".
 * {@code reservedQuantity} and {@code remainingCapacity} reflect a point-in-time snapshot of
 * confirmed reservations; the reservation transaction makes the final availability decision.
 */
public record EventDto(
        Long id,
        String title,
        String description,
        String venueName,
        Instant startsAt,
        Instant endsAt,
        int capacity,
        int reservedQuantity,
        int remainingCapacity,
        EventStatus status,
        Instant createdAt,
        Instant updatedAt) {

    public EventDto(
            Long id,
            String title,
            String description,
            String venueName,
            Instant startsAt,
            Instant endsAt,
            int capacity,
            EventStatus status,
            Instant createdAt,
            Instant updatedAt) {
        this(id, title, description, venueName, startsAt, endsAt, capacity, 0, capacity, status, createdAt, updatedAt);
    }
}
