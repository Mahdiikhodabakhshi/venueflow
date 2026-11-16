package com.venueflow.reservation.application.dto;

import com.venueflow.reservation.domain.enums.ReservationStatus;
import java.time.Instant;

/**
 * Immediate response returned when a reservation is created ({@code POST /api/events/{id}/reservations}).
 * Customer PII is redacted from {@link #toString()} to prevent accidental logging.
 */
public record ReservationDto(
        Long id,
        String reference,
        Long eventId,
        String eventTitle,
        String venueName,
        Instant eventStartsAt,
        Instant eventEndsAt,
        String customerName,
        String customerEmail,
        int quantity,
        ReservationStatus status,
        Instant createdAt,
        Instant updatedAt) {

    @Override
    public String toString() {
        return "ReservationDto[id=" + id + ", reference=" + reference + ", eventId=" + eventId
                + ", quantity=" + quantity + ", status=" + status + "]";
    }
}
