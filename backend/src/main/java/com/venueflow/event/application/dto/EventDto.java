package com.venueflow.event.application.dto;

import com.venueflow.event.domain.enums.EventStatus;
import java.time.Instant;

/** API representation of an event. All timestamps are UTC instants serialized as ISO-8601 with "Z". */
public record EventDto(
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
}
