package com.venueflow.reservation.application.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.venueflow.configuration.CurrentUser;
import com.venueflow.configuration.Identity;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import com.venueflow.reservation.application.dto.CreateReservationDto;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.application.mapper.ReservationMapper;
import com.venueflow.reservation.domain.entities.Reservation;
import com.venueflow.reservation.domain.enums.ReservationStatus;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.ResourceConflictException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

class ReservationServiceImplTest {

    private static final Identity DEFAULT_USER = new Identity("https://issuer.example.com", "user-123");

    private final EventRepository eventRepository = mock(EventRepository.class);
    private final ReservationRepository reservationRepository = mock(ReservationRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ReservationServiceImpl service =
            new ReservationServiceImpl(eventRepository, reservationRepository, new ReservationMapper(), currentUser);

    @BeforeEach
    void setUp() {
        when(currentUser.requireIdentity()).thenReturn(DEFAULT_USER);
    }

    private static Event futurePublishedEvent(long id, int capacity) {
        Instant start = Instant.now().plus(7, ChronoUnit.DAYS);
        Event event = Event.createDraft("Summit", null, "Main Hall", start, start.plus(4, ChronoUnit.HOURS), capacity);
        event.publish(Instant.now());
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }

    @Test
    void locksEventBeforeCheckingConfirmedCapacityAndSavesConfirmedReservation() {
        Event event = futurePublishedEvent(42L, 10);
        when(eventRepository.findByIdForUpdate(42L)).thenReturn(Optional.of(event));
        when(reservationRepository.existsByReference(anyString())).thenReturn(false);
        when(reservationRepository.sumConfirmedQuantityByEventId(42L)).thenReturn(6);
        when(reservationRepository.saveAndFlush(any(Reservation.class)))
                .thenAnswer(inv -> inv.getArgument(0, Reservation.class));

        ReservationDto created = service.create(
                42L, new CreateReservationDto("Alice Rivera", "alice@example.com", 4));

        InOrder order = inOrder(eventRepository, reservationRepository);
        order.verify(eventRepository).findByIdForUpdate(42L);
        order.verify(reservationRepository).sumConfirmedQuantityByEventId(42L);
        order.verify(reservationRepository).saveAndFlush(any(Reservation.class));

        assertThat(created.reference()).startsWith("VF-").hasSize(13);
        assertThat(created.status()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(created.quantity()).isEqualTo(4);
    }

    @Test
    void rejectsReservationExceedingRemainingCapacityAndReportsRemainingSeats() {
        Event event = futurePublishedEvent(42L, 10);
        when(eventRepository.findByIdForUpdate(42L)).thenReturn(Optional.of(event));
        when(reservationRepository.existsByReference(anyString())).thenReturn(false);
        when(reservationRepository.sumConfirmedQuantityByEventId(42L)).thenReturn(8);

        assertThatThrownBy(() -> service.create(
                        42L, new CreateReservationDto("Alice Rivera", "alice@example.com", 3)))
                .isInstanceOfSatisfying(ResourceConflictException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("INSUFFICIENT_CAPACITY");
                    assertThat(ex.getRemainingCapacity()).isEqualTo(2);
                });

        verify(reservationRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsReservationForDraftOrAlreadyStartedEvent() {
        Instant futureStart = Instant.now().plus(2, ChronoUnit.DAYS);
        Event draft = Event.createDraft("Draft Event", null, "Hall", futureStart, futureStart.plusSeconds(3600), 10);
        ReflectionTestUtils.setField(draft, "id", 1L);
        when(eventRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> service.create(
                        1L, new CreateReservationDto("Alice", "alice@example.com", 1)))
                .isInstanceOfSatisfying(ResourceConflictException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("EVENT_NOT_PUBLISHED"));

        // Event that was published earlier, but whose start time has now passed
        Event started = futurePublishedEvent(2L, 10);
        ReflectionTestUtils.setField(started, "startsAt", Instant.now().minusSeconds(60));
        when(eventRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(started));

        assertThatThrownBy(() -> service.create(
                        2L, new CreateReservationDto("Alice", "alice@example.com", 1)))
                .isInstanceOfSatisfying(ResourceConflictException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("EVENT_ALREADY_STARTED"));
    }

    @Test
    void cancellationLocksEventAndRepeatedCancellationIsIdempotent() {
        Event event = futurePublishedEvent(42L, 10);
        Reservation reservation = Reservation.createConfirmed(
                event, "VF-23456789AB", "Alice", "alice@example.com", 3, Instant.now(),
                DEFAULT_USER.issuer(), DEFAULT_USER.subject());
        when(reservationRepository.findOwnedEventId("VF-23456789AB", DEFAULT_USER.issuer(), DEFAULT_USER.subject()))
                .thenReturn(Optional.of(42L));
        when(eventRepository.findByIdForUpdate(42L)).thenReturn(Optional.of(event));
        when(reservationRepository.findByReferenceAndOwnerIssuerAndOwnerSubject(
                "VF-23456789AB", DEFAULT_USER.issuer(), DEFAULT_USER.subject()))
                .thenReturn(Optional.of(reservation));
        when(reservationRepository.saveAndFlush(any(Reservation.class)))
                .thenAnswer(inv -> inv.getArgument(0, Reservation.class));

        InOrder order = inOrder(eventRepository, reservationRepository);

        // First cancel transitions CONFIRMED -> CANCELLED and persists
        ReservationSummaryDto first = service.cancel("vf-23456789ab");
        order.verify(reservationRepository).findOwnedEventId("VF-23456789AB", DEFAULT_USER.issuer(), DEFAULT_USER.subject());
        order.verify(eventRepository).findByIdForUpdate(42L);
        order.verify(reservationRepository).findByReferenceAndOwnerIssuerAndOwnerSubject(
                "VF-23456789AB", DEFAULT_USER.issuer(), DEFAULT_USER.subject());
        order.verify(reservationRepository).saveAndFlush(reservation);

        assertThat(first.status()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(first.quantity()).isEqualTo(3);

        // Second cancel on the already-cancelled reservation returns CANCELLED without a second save
        ReservationSummaryDto second = service.cancel("VF-23456789AB");
        assertThat(second.status()).isEqualTo(ReservationStatus.CANCELLED);
        verify(reservationRepository).saveAndFlush(reservation); // called only once
    }

    @Test
    void customerPiiIsRedactedFromDtoToString() {
        CreateReservationDto req = new CreateReservationDto("Secret Name", "secret@example.com", 2);
        assertThat(req.toString())
                .doesNotContain("Secret Name")
                .doesNotContain("secret@example.com")
                .contains("[REDACTED]");
    }
}
