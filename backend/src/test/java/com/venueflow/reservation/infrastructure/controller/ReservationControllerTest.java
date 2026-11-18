package com.venueflow.reservation.infrastructure.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.venueflow.configuration.SecurityConfiguration;
import com.venueflow.reservation.application.ReservationQueryService;
import com.venueflow.reservation.application.ReservationService;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.domain.enums.ReservationStatus;
import com.venueflow.shared.error.ReservationNotFoundException;
import com.venueflow.shared.error.ResourceConflictException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ReservationController.class)
@Import(SecurityConfiguration.class)
class ReservationControllerTest {

    private static final Instant START = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T17:00:00Z");

    @Autowired
    MockMvc mvc;
    @MockitoBean
    ReservationService reservationService;
    @MockitoBean
    ReservationQueryService reservationQueryService;
    @MockitoBean
    ClientRegistrationRepository clientRegistrationRepository;

    @Test
    void createReturns201WithLocationAndReservationDto() throws Exception {
        ReservationDto dto = new ReservationDto(
                10L, "VF-ABCDEFGH23", 5L, "Conf", "Hall A", START, END,
                "Alice Rivera", "alice@example.com", 2, ReservationStatus.CONFIRMED, START, START);
        when(reservationService.create(eq(5L), any())).thenReturn(dto);

        mvc.perform(post("/api/events/5/reservations")
                        .with(user("alice").roles("CUSTOMER"))
                        .with(csrf())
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
    void listMyReservationsReturnsExplicitPageEnvelopeWithoutPii() throws Exception {
        ReservationSummaryDto summary = new ReservationSummaryDto(
                "VF-ABCDEFGH23", 5L, "Conf", "Hall A", START, END,
                2, ReservationStatus.CONFIRMED, START, START);
        when(reservationQueryService.listMyReservations(any()))
                .thenReturn(new PageImpl<>(List.of(summary), PageRequest.of(1, 5), 11));

        mvc.perform(get("/api/reservations?page=1&size=5&sort=createdAt,asc")
                        .with(user("alice").roles("CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].reference").value("VF-ABCDEFGH23"))
                .andExpect(jsonPath("$.items[0].customerName").doesNotExist())
                .andExpect(jsonPath("$.items[0].customerEmail").doesNotExist())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.hasPrevious").value(true));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(reservationQueryService).listMyReservations(pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(5);
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt").isAscending()).isTrue();
    }

    @Test
    void listMyReservationsUsesDefaultPagingAndRejectsInvalidQueryParams() throws Exception {
        when(reservationQueryService.listMyReservations(any())).thenReturn(new PageImpl<>(List.of()));

        mvc.perform(get("/api/reservations").with(user("alice").roles("CUSTOMER")))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(reservationQueryService).listMyReservations(pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);

        for (String query : List.of("size=101", "size=0", "page=-1", "sort=createdAt,sideways", "page=abc")) {
            mvc.perform(get("/api/reservations?" + query).with(user("alice").roles("CUSTOMER")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }
    }

    @Test
    void reservationEndpointsRejectAnonymousAdminWithoutCustomerRoleAndMissingCsrf() throws Exception {
        mvc.perform(get("/api/reservations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mvc.perform(get("/api/reservations/VF-ABCDEFGH23"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mvc.perform(post("/api/events/5/reservations")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Alice","customerEmail":"alice@example.com","quantity":1}"""))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/reservations").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mvc.perform(get("/api/reservations/VF-ABCDEFGH23").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mvc.perform(post("/api/reservations/VF-ABCDEFGH23/cancel")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/reservations/VF-ABCDEFGH23/cancel")
                        .with(user("alice").roles("CUSTOMER")))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/events/5/reservations")
                        .with(user("alice").roles("CUSTOMER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Alice","customerEmail":"alice@example.com","quantity":1}"""))
                .andExpect(status().isForbidden());

        verifyNoInteractions(reservationService, reservationQueryService);
    }

    @Test
    void createValidatesFieldsAndRejectsInvalidQuantityOrEmail() throws Exception {
        mvc.perform(post("/api/events/5/reservations")
                        .with(user("alice").roles("CUSTOMER"))
                        .with(csrf())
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

        mvc.perform(get("/api/reservations/VF-ABCDEFGH23")
                        .with(user("alice").roles("CUSTOMER")))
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

        mvc.perform(post("/api/reservations/VF-ABCDEFGH23/cancel")
                        .with(user("alice").roles("CUSTOMER"))
                        .with(csrf()))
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
                        .with(user("alice").roles("CUSTOMER"))
                        .with(csrf())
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
                        .with(user("alice").roles("CUSTOMER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Alice","customerEmail":"alice@example.com","quantity":1}"""))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.retryable").value(true));

        when(reservationQueryService.getByReference("VF-MISSING"))
                .thenThrow(new ReservationNotFoundException("VF-MISSING"));

        mvc.perform(get("/api/reservations/VF-MISSING")
                        .with(user("alice").roles("CUSTOMER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.reference").value("VF-MISSING"));
    }
}
