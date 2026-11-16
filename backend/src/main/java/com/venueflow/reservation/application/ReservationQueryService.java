package com.venueflow.reservation.application;

import com.venueflow.reservation.application.dto.ReservationSummaryDto;

/** Read-only operations on reservations. */
public interface ReservationQueryService {

    /**
     * Looks up a reservation summary by its public reference. Excludes customer PII.
     *
     * @throws com.venueflow.shared.error.ReservationNotFoundException if the reference does not exist (404)
     */
    ReservationSummaryDto getByReference(String reference);
}
