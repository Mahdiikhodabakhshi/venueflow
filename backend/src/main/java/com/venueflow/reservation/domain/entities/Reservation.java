package com.venueflow.reservation.domain.entities;

import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.reservation.domain.enums.ReservationStatus;
import com.venueflow.shared.error.InvalidRequestException;
import com.venueflow.shared.error.ResourceConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * JPA entity representing a seat reservation against an {@link Event}.
 *
 * <p>Concurrency rule: callers creating or cancelling a reservation MUST acquire a pessimistic write
 * lock on the parent {@link Event} row before checking remaining capacity or changing reservation
 * status.
 */
@Entity
@Table(name = "reservations")
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "reservations_seq_gen")
    @SequenceGenerator(name = "reservations_seq_gen", sequenceName = "reservations_seq", allocationSize = 1)
    private Long id;

    @Column(name = "reference", nullable = false, unique = true, length = 32, updatable = false)
    private String reference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false, updatable = false)
    private Event event;

    @Column(name = "customer_name", nullable = false, length = 150, updatable = false)
    private String customerName;

    @Column(name = "customer_email", nullable = false, length = 254, updatable = false)
    private String customerEmail;

    @Column(name = "quantity", nullable = false, updatable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ReservationStatus status;

    @Column(name = "owner_issuer", length = 512, updatable = false)
    private String ownerIssuer;

    @Column(name = "owner_subject", length = 255, updatable = false)
    private String ownerSubject;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Reservation() {
        // for JPA
    }

    /**
     * Creates a new {@link ReservationStatus#CONFIRMED} reservation for a future {@code PUBLISHED}
     * event. Capacity availability is verified by the caller while holding the event's write lock.
     */
    public static Reservation createConfirmed(
            Event event,
            String reference,
            String customerName,
            String customerEmail,
            int quantity,
            Instant now,
            String ownerIssuer,
            String ownerSubject
) {
        if (event == null) {
            throw new InvalidRequestException("Reservation is invalid.", "eventId", "Event is required.");
        }
        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException("Reservation reference must not be blank.");
        }
        if (customerName == null || customerName.isBlank() || customerName.strip().length() > 150) {
            throw new InvalidRequestException("Reservation is invalid.", "customerName",
                    "Customer name is required and must be at most 150 characters.");
        }
        if (customerEmail == null || customerEmail.isBlank() || customerEmail.strip().length() > 254) {
            throw new InvalidRequestException("Reservation is invalid.", "customerEmail",
                    "Customer email is required and must be at most 254 characters.");
        }
        if (quantity <= 0) {
            throw new InvalidRequestException("Reservation is invalid.", "quantity",
                    "Quantity must be a positive integer.");
        }
        if (event.getStatus() != EventStatus.PUBLISHED) {
            throw new ResourceConflictException(
                    "EVENT_NOT_PUBLISHED",
                    "Only PUBLISHED events can accept reservations (current status: " + event.getStatus() + ").");
        }
        if (!event.getStartsAt().isAfter(now)) {
            throw new ResourceConflictException(
                    "EVENT_ALREADY_STARTED",
                    "Reservations are closed because the event has already started.");
        }

        if (ownerIssuer == null
                || ownerIssuer.isBlank()
                || ownerIssuer.length() > 512) {
            throw new IllegalArgumentException("A valid owner issuer is required.");
        }

        if (ownerSubject == null
                || ownerSubject.isBlank()
                || ownerSubject.length() > 255) {
            throw new IllegalArgumentException("A valid owner subject is required.");
        }

        Reservation reservation = new Reservation();
        reservation.event = event;
        reservation.reference = reference;
        reservation.customerName = customerName.strip();
        reservation.customerEmail = customerEmail.strip();
        reservation.quantity = quantity;
        reservation.status = ReservationStatus.CONFIRMED;
        reservation.ownerIssuer = ownerIssuer;
        reservation.ownerSubject = ownerSubject;
        return reservation;
    }

    /**
     * Cancels this reservation before the event starts.
     *
     * <p>Idempotent: if the reservation is already {@link ReservationStatus#CANCELLED} (and the
     * event has not yet started), this method leaves the reservation in {@code CANCELLED} without
     * throwing or mutating state a second time. A cancelled reservation can never be confirmed again.
     *
     * @return {@code true} if status changed from {@code CONFIRMED} to {@code CANCELLED};
     *         {@code false} if it was already {@code CANCELLED}.
     */
    public boolean cancel(Instant now) {
        if (!event.getStartsAt().isAfter(now)) {
            throw new ResourceConflictException(
                    "EVENT_ALREADY_STARTED",
                    "Reservations cannot be cancelled once the event has started.");
        }
        if (this.status == ReservationStatus.CANCELLED) {
            return false;
        }
        this.status = ReservationStatus.CANCELLED;
        return true;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public Event getEvent() {
        return event;
    }

    public String getCustomerName() {
        return customerName;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public int getQuantity() {
        return quantity;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public String getOwnerIssuer() {
        return ownerIssuer;
    }

    public String getOwnerSubject() {
        return ownerSubject;
    }
}
