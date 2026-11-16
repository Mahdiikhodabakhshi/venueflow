package com.venueflow.reservation.infrastructure.controller;

import com.venueflow.reservation.application.ReservationQueryService;
import com.venueflow.reservation.application.ReservationService;
import com.venueflow.reservation.application.dto.CreateReservationDto;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
public class ReservationController {

    private final ReservationService reservationService;
    private final ReservationQueryService reservationQueryService;

    public ReservationController(
            ReservationService reservationService,
            ReservationQueryService reservationQueryService) {
        this.reservationService = reservationService;
        this.reservationQueryService = reservationQueryService;
    }

    @PostMapping("/api/events/{eventId}/reservations")
    public ResponseEntity<ReservationDto> create(
            @PathVariable Long eventId,
            @Valid @RequestBody CreateReservationDto request) {
        ReservationDto created = reservationService.create(eventId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/reservations/{reference}")
                .build(created.reference());
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping("/api/reservations/{reference}")
    public ReservationSummaryDto getByReference(@PathVariable String reference) {
        return reservationQueryService.getByReference(reference);
    }

    @PostMapping("/api/reservations/{reference}/cancel")
    public ReservationSummaryDto cancel(@PathVariable String reference) {
        return reservationService.cancel(reference);
    }
}
