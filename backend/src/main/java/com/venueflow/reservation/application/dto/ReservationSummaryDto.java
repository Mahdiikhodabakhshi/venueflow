package com.venueflow.reservation.application.dto;

import com.venueflow.reservation.domain.enums.ReservationStatus;
import java.time.Instant;

/**
 * Public reservation summary returned by unauthenticated lookup and cancellation endpoints
 * ({@code GET /api/reservations/{reference}} and {@code POST /api/reservations/{reference}/cancel}).
 * Excludes {@code customerName} and {@code customerEmail}.
 */
public record ReservationSummaryDto(
        String reference,
        Long eventId,
        String eventTitle,
        String venueName,
        Instant eventStartsAt,
        Instant eventEndsAt,
        int quantity,
        ReservationStatus status,
        Instant createdAt,
        Instant updatedAt) {
}
