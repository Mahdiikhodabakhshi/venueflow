package com.venueflow.reservation.application.mapper;

import com.venueflow.event.domain.entities.Event;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.domain.entities.Reservation;
import org.springframework.stereotype.Component;

/** Explicit hand-written mapping between Reservation entities and DTOs. */
@Component
public class ReservationMapper {

    public ReservationDto toDto(Reservation reservation) {
        Event event = reservation.getEvent();
        return new ReservationDto(
                reservation.getId(),
                reservation.getReference(),
                event.getId(),
                event.getTitle(),
                event.getVenueName(),
                event.getStartsAt(),
                event.getEndsAt(),
                reservation.getCustomerName(),
                reservation.getCustomerEmail(),
                reservation.getQuantity(),
                reservation.getStatus(),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt());
    }

    public ReservationSummaryDto toSummaryDto(Reservation reservation) {
        Event event = reservation.getEvent();
        return new ReservationSummaryDto(
                reservation.getReference(),
                event.getId(),
                event.getTitle(),
                event.getVenueName(),
                event.getStartsAt(),
                event.getEndsAt(),
                reservation.getQuantity(),
                reservation.getStatus(),
                reservation.getCreatedAt(),
                reservation.getUpdatedAt());
    }
}
