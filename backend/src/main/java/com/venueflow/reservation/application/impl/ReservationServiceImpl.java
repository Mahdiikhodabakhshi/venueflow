package com.venueflow.reservation.application.impl;

import com.venueflow.configuration.CurrentUser;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import com.venueflow.reservation.application.ReservationService;
import com.venueflow.reservation.application.dto.CreateReservationDto;
import com.venueflow.reservation.application.dto.ReservationDto;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.application.mapper.ReservationMapper;
import com.venueflow.reservation.domain.entities.Reservation;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.EventNotFoundException;
import com.venueflow.shared.error.ReservationNotFoundException;
import com.venueflow.shared.error.ResourceConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;

/**
 * Enforces the capacity invariant using pessimistic locking on the parent {@link Event} row.
 *
 * <p>Lock acquisition order across the application is always:
 * <ol>
 *   <li>Acquire {@code PESSIMISTIC_WRITE} on {@code events(id)} via {@code findByIdForUpdate}.</li>
 *   <li>Read or mutate {@code reservations} rows belonging to that event.</li>
 * </ol>
 * Customer PII ({@code customerName}, {@code customerEmail}) is never written to logs.
 */
@Service
public class ReservationServiceImpl implements ReservationService {

    private static final String REFERENCE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int REFERENCE_BODY_LENGTH = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EventRepository eventRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationMapper reservationMapper;
    private final CurrentUser currentUser;

    public ReservationServiceImpl(
            EventRepository eventRepository,
            ReservationRepository reservationRepository,
            ReservationMapper reservationMapper,
            CurrentUser currentUser
    ) {
        this.eventRepository = eventRepository;
        this.reservationRepository = reservationRepository;
        this.reservationMapper = reservationMapper;
        this.currentUser = currentUser;
    }

    @Override
    @Transactional
    public ReservationDto create(Long eventId, CreateReservationDto request) {
        var owner = currentUser.requireIdentity();

        // Step 1: Lock the parent Event row first (SELECT ... FOR UPDATE WAIT 5).
        Event event = eventRepository.findByIdForUpdate(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));

        Instant now = Instant.now();
        String reference = generateUniqueReference();

        // Step 2: Validate event status (PUBLISHED), future start time, and field rules.
        Reservation reservation = Reservation.createConfirmed(
                event,
                reference,
                request.customerName(),
                request.customerEmail(),
                request.quantity(),
                now,
                owner.issuer(),
                owner.subject()
        );

        // Step 3: While holding the Event lock, calculate confirmed seats and remaining capacity.
        int confirmedQuantity = reservationRepository.sumConfirmedQuantityByEventId(event.getId());
        int remainingCapacity = Math.max(
                0,
                event.getCapacity() - confirmedQuantity
        );

        if (request.quantity() > remainingCapacity) {
            throw new ResourceConflictException(
                    "INSUFFICIENT_CAPACITY",
                    remainingCapacity == 0
                            ? "This event is sold out (0 seats remaining)."
                            : "Requested " + request.quantity() + " seat(s), but only "
                            + remainingCapacity + " seat(s) remain available.",
                    remainingCapacity
            );
        }

        // Step 4: Persist the CONFIRMED reservation inside the same transaction before releasing lock.
        Reservation saved = reservationRepository.saveAndFlush(reservation);
        return reservationMapper.toDto(saved);
    }

    @Override
    @Transactional
    public ReservationSummaryDto cancel(String reference) {
        var owner = currentUser.requireIdentity();
        String normalized = normalizeReference(reference);

        // Scalar lookup: does not load the reservation into JPA's context.
        Long eventId = reservationRepository.findOwnedEventId(
                        normalized,
                        owner.issuer(),
                        owner.subject()
                )
                .orElseThrow(
                        () -> new ReservationNotFoundException(reference)
                );

        // Serialize capacity-changing operations on the parent event.
        eventRepository.findByIdForUpdate(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));

        // Load reservation state AFTER acquiring the event lock.
        Reservation reservation = reservationRepository
                .findByReferenceAndOwnerIssuerAndOwnerSubject(
                        normalized,
                        owner.issuer(),
                        owner.subject()
                )
                .orElseThrow(
                        () -> new ReservationNotFoundException(reference)
                );

        boolean changed = reservation.cancel(Instant.now());

        if (changed) {
            reservation =
                    reservationRepository.saveAndFlush(reservation);
        }

        return reservationMapper.toSummaryDto(reservation);
    }

    private String generateUniqueReference() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder sb = new StringBuilder("VF-");
            for (int i = 0; i < REFERENCE_BODY_LENGTH; i++) {
                sb.append(REFERENCE_ALPHABET.charAt(RANDOM.nextInt(REFERENCE_ALPHABET.length())));
            }
            String candidate = sb.toString();
            if (!reservationRepository.existsByReference(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not generate a unique reservation reference.");
    }

    private static String normalizeReference(String reference) {
        return reference == null ? "" : reference.strip().toUpperCase(Locale.ROOT);
    }
}
