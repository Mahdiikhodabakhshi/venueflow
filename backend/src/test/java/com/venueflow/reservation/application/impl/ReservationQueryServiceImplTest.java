package com.venueflow.reservation.application.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.venueflow.configuration.CurrentUser;
import com.venueflow.configuration.Identity;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.application.mapper.ReservationMapper;
import com.venueflow.reservation.domain.entities.Reservation;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.InvalidRequestException;
import com.venueflow.shared.error.ReservationNotFoundException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

class ReservationQueryServiceImplTest {

    private static final Identity OWNER = new Identity("http://localhost:8180/realms/venueflow", "sub-alice");

    private final ReservationRepository reservationRepository = mock(ReservationRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ReservationQueryServiceImpl service =
            new ReservationQueryServiceImpl(reservationRepository, new ReservationMapper(), currentUser);

    @BeforeEach
    void setUp() {
        when(currentUser.requireIdentity()).thenReturn(OWNER);
    }

    @Test
    void listMyReservationsFiltersByAuthenticatedOwnerAndAppliesDefaultSort() {
        Instant start = Instant.now().plus(5, ChronoUnit.DAYS);
        Event event = Event.createDraft("Jazz Night", null, "Hall A", start, start.plusSeconds(3600), 50);
        event.publish(Instant.now());
        ReflectionTestUtils.setField(event, "id", 10L);
        Reservation reservation = Reservation.createConfirmed(
                event, "VF-ALICE12345", "Alice", "alice@example.com", 2, Instant.now(),
                OWNER.issuer(), OWNER.subject());

        when(reservationRepository.findAllByOwnerIssuerAndOwnerSubject(
                eq(OWNER.issuer()), eq(OWNER.subject()), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(reservation)));

        Page<ReservationSummaryDto> result = service.listMyReservations(PageRequest.of(0, 10));

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).reference()).isEqualTo("VF-ALICE12345");
        assertThat(result.getContent().get(0).eventTitle()).isEqualTo("Jazz Night");

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(reservationRepository).findAllByOwnerIssuerAndOwnerSubject(
                eq(OWNER.issuer()), eq(OWNER.subject()), captor.capture());
        assertThat(captor.getValue().getSort()).isEqualTo(
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    }

    @Test
    void listMyReservationsMapsAllowedEventStartSortAndRejectsDisallowedSort() {
        when(reservationRepository.findAllByOwnerIssuerAndOwnerSubject(any(), any(), any()))
                .thenReturn(Page.empty());

        service.listMyReservations(PageRequest.of(0, 10, Sort.by(Sort.Order.asc("startsAt"))));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(reservationRepository).findAllByOwnerIssuerAndOwnerSubject(any(), any(), captor.capture());
        assertThat(captor.getValue().getSort()).isEqualTo(
                Sort.by(Sort.Order.asc("event.startsAt"), Sort.Order.desc("id")));

        assertThatThrownBy(() -> service.listMyReservations(
                PageRequest.of(0, 10, Sort.by("customerEmail"))))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void getByReferenceNormalizesReferenceAndEnforcesOwnerLookup() {
        when(reservationRepository.findByReferenceAndOwnerIssuerAndOwnerSubject(
                "VF-OTHER9999", OWNER.issuer(), OWNER.subject()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getByReference("vf-other9999"))
                .isInstanceOf(ReservationNotFoundException.class);
    }
}
