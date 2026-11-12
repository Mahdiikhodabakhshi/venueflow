package com.venueflow.event.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Request body for creating an event. There is deliberately no id, status or audit field:
 * unknown properties are rejected (see spring.jackson settings), so clients cannot set them.
 * Timestamps must be ISO-8601 with an explicit offset, e.g. {@code 2026-12-01T09:00:00Z}.
 * The rule "endsAt after startsAt" is a business rule enforced by the Event entity.
 */
public record CreateEventDto(
        @NotBlank @Size(max = 150) String title,
        @Size(max = 4000) String description,
        @NotBlank @Size(max = 200) String venueName,
        @NotNull Instant startsAt,
        @NotNull Instant endsAt,
        @NotNull @Positive Integer capacity) {
}
