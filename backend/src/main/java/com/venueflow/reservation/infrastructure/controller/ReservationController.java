package com.venueflow.reservation.infrastructure.controller;

import com.venueflow.reservation.application.ReservationQueryService;
import com.venueflow.reservation.application.ReservationService;
import com.venueflow.reservation.application.dto.CreateReservationDto;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.shared.api.PageResponseDto;
import com.venueflow.shared.error.InvalidRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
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

    @GetMapping("/api/reservations")
    public PageResponseDto<ReservationSummaryDto> listMyReservations(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            HttpServletRequest request) {
        PageRequest pageable = PageRequest.of(page, size, parseSort(request.getParameterValues("sort")));
        return PageResponseDto.from(reservationQueryService.listMyReservations(pageable));
    }

    @GetMapping("/api/reservations/{reference}")
    public ReservationSummaryDto getByReference(@PathVariable String reference) {
        return reservationQueryService.getByReference(reference);
    }

    @PostMapping("/api/reservations/{reference}/cancel")
    public ReservationSummaryDto cancel(@PathVariable String reference) {
        return reservationService.cancel(reference);
    }

    /** Parses {@code sort=property[,asc|desc]} (repeatable). The property allowlist lives in the service. */
    private static Sort parseSort(String[] sortParams) {
        if (sortParams == null || sortParams.length == 0) {
            return Sort.unsorted();
        }
        List<Sort.Order> orders = new ArrayList<>();
        for (String param : sortParams) {
            String[] parts = param.split(",");
            if (parts.length > 2 || parts[0].isBlank()) {
                throw new InvalidRequestException("Invalid sort.", "sort", "Use sort=property[,asc|desc].");
            }
            String direction = parts.length == 2 ? parts[1].strip() : "asc";
            if (!direction.equalsIgnoreCase("asc") && !direction.equalsIgnoreCase("desc")) {
                throw new InvalidRequestException("Invalid sort.", "sort", "Direction must be asc or desc.");
            }
            orders.add(new Sort.Order(Sort.Direction.fromString(direction), parts[0].strip()));
        }
        return Sort.by(orders);
    }
}
