package com.venueflow.reservation.application;

import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Read-only operations on reservations. */
public interface ReservationQueryService {

    /**
     * Lists a page of reservations owned by the authenticated principal. Excludes customer PII.
     */
    Page<ReservationSummaryDto> listMyReservations(Pageable pageable);

    /**
     * Looks up a reservation summary by its public reference for the authenticated owner. Excludes customer PII.
     *
     * @throws com.venueflow.shared.error.ReservationNotFoundException if the reference does not exist or is not owned (404)
     */
    ReservationSummaryDto getByReference(String reference);
}
