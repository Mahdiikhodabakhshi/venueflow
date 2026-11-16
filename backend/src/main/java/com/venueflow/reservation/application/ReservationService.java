package com.venueflow.reservation.application;

import com.venueflow.reservation.application.dto.CreateReservationDto;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;

/** Modifying operations on reservations. */
public interface ReservationService {

    /**
     * Reserves seats for a published future event under an exclusive lock on the event row.
     *
     * @throws com.venueflow.shared.error.EventNotFoundException if the event does not exist (404)
     * @throws com.venueflow.shared.error.ResourceConflictException if the event is not PUBLISHED,
     *         has already started, or lacks sufficient remaining capacity (409)
     */
    ReservationDto create(Long eventId, CreateReservationDto request);

    /**
     * Cancels a reservation by reference before the event starts. Idempotent if already cancelled.
     *
     * @throws com.venueflow.shared.error.ReservationNotFoundException if the reference does not exist (404)
     * @throws com.venueflow.shared.error.ResourceConflictException if the event has already started (409)
     */
    ReservationSummaryDto cancel(String reference);
}
