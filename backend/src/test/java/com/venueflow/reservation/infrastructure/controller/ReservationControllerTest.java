package com.venueflow.reservation.infrastructure.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.venueflow.reservation.application.ReservationQueryService;
import com.venueflow.reservation.application.ReservationService;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.domain.enums.ReservationStatus;
import com.venueflow.shared.error.ReservationNotFoundException;
import com.venueflow.shared.error.ResourceConflictException;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ReservationController.class)
class ReservationControllerTest {

    private static final Instant START = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T17:00:00Z");

    @Autowired
    MockMvc mvc;
    @MockitoBean
    ReservationService reservationService;
    @MockitoBean
    ReservationQueryService reservationQueryService;

    @Test
    void createReturns201WithLocationAndReservationDto() throws Exception {
        ReservationDto dto = new ReservationDto(
                10L, "VF-ABCDEFGH23", 5L, "Conf", "Hall A", START, END,
                "Alice Rivera", "alice@example.com", 2, ReservationStatus.CONFIRMED, START, START);
        when(reservationService.create(eq(5L), any())).thenReturn(dto);

        mvc.perform(post("/api/events/5/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Alice Rivera","customerEmail":"alice@example.com","quantity":2}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location",
                        org.hamcrest.Matchers.endsWith("/api/reservations/VF-ABCDEFGH23")))
                .andExpect(jsonPath("$.reference").value("VF-ABCDEFGH23"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.quantity").value(2));
    }

    @Test
    void createValidatesFieldsAndRejectsInvalidQuantityOrEmail() throws Exception {
        mvc.perform(post("/api/events/5/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"   ","customerEmail":"not-an-email","quantity":0}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.customerName").exists())
                .andExpect(jsonPath("$.errors.customerEmail").exists())
                .andExpect(jsonPath("$.errors.quantity").exists());
        verifyNoInteractions(reservationService);
    }

    @Test
    void publicSummaryAndCancelExcludeCustomerPii() throws Exception {
        ReservationSummaryDto summary = new ReservationSummaryDto(
                "VF-ABCDEFGH23", 5L, "Conf", "Hall A", START, END,
                2, ReservationStatus.CONFIRMED, START, START);
        when(reservationQueryService.getByReference("VF-ABCDEFGH23")).thenReturn(summary);

        mvc.perform(get("/api/reservations/VF-ABCDEFGH23"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value("VF-ABCDEFGH23"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.customerName").doesNotExist())
                .andExpect(jsonPath("$.customerEmail").doesNotExist());

        ReservationSummaryDto cancelled = new ReservationSummaryDto(
                "VF-ABCDEFGH23", 5L, "Conf", "Hall A", START, END,
                2, ReservationStatus.CANCELLED, START, START);
        when(reservationService.cancel("VF-ABCDEFGH23")).thenReturn(cancelled);

        mvc.perform(post("/api/reservations/VF-ABCDEFGH23/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.customerName").doesNotExist())
                .andExpect(jsonPath("$.customerEmail").doesNotExist());
    }

    @Test
    void conflictAndLockContentionMapToExpectedProblemDetails() throws Exception {
        when(reservationService.create(eq(5L), any())).thenThrow(
                new ResourceConflictException("INSUFFICIENT_CAPACITY", "Sold out.", 0));

        mvc.perform(post("/api/events/5/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Alice","customerEmail":"alice@example.com","quantity":1}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_CAPACITY"))
                .andExpect(jsonPath("$.remainingCapacity").value(0));

        when(reservationService.create(eq(6L), any()))
                .thenThrow(new PessimisticLockingFailureException("ORA-30006"));

        mvc.perform(post("/api/events/6/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Alice","customerEmail":"alice@example.com","quantity":1}"""))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.retryable").value(true));

        when(reservationQueryService.getByReference("VF-MISSING"))
                .thenThrow(new ReservationNotFoundException("VF-MISSING"));

        mvc.perform(get("/api/reservations/VF-MISSING"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.reference").value("VF-MISSING"));
    }
}
