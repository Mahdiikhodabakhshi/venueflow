package com.venueflow.event.domain.entities;

import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.shared.error.InvalidRequestException;
import com.venueflow.shared.error.ResourceConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * JPA entity and the home of the event business rules. All instants are UTC; the column type is
 * {@code TIMESTAMP(6) WITH TIME ZONE}, so values are truncated to microseconds up front to keep
 * what we return identical to what Oracle stores.
 */
@Entity
@Table(name = "events")
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "events_seq_gen")
    @SequenceGenerator(name = "events_seq_gen", sequenceName = "events_seq", allocationSize = 1)
    private Long id;

    @Column(name = "title", nullable = false, length = 150)
    private String title;

    @Column(name = "description", length = 4000)
    private String description;

    @Column(name = "venue_name", nullable = false, length = 200)
    private String venueName;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Column(name = "capacity", nullable = false)
    private int capacity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private EventStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Event() {
        // for JPA
    }

    /** Creates a new event. The status is always DRAFT; clients cannot choose it. */
    public static Event createDraft(String title, String description, String venueName,
                                    Instant startsAt, Instant endsAt, int capacity) {
        if (capacity <= 0) {
            throw new InvalidRequestException("Event is invalid.", "capacity", "Capacity must be greater than zero.");
        }
        if (startsAt == null || endsAt == null) {
            throw new InvalidRequestException("Event is invalid.", "startsAt", "Start and end times are required.");
        }
        if (!endsAt.isAfter(startsAt)) {
            throw new InvalidRequestException("Event is invalid.", "endsAt", "End time must be after the start time.");
        }
        Event event = new Event();
        event.title = title;
        event.description = description;
        event.venueName = venueName;
        event.startsAt = startsAt.truncatedTo(ChronoUnit.MICROS);
        event.endsAt = endsAt.truncatedTo(ChronoUnit.MICROS);
        event.capacity = capacity;
        event.status = EventStatus.DRAFT;
        return event;
    }

    /**
     * Transitions a {@link EventStatus#DRAFT} event that starts in the future to
     * {@link EventStatus#PUBLISHED}.
     */
    public void publish(Instant now) {
        if (this.status != EventStatus.DRAFT) {
            throw new ResourceConflictException(
                    "INVALID_EVENT_STATE",
                    "Only DRAFT events can be published (current status: " + this.status + ").");
        }
        if (!this.startsAt.isAfter(now)) {
            throw new ResourceConflictException(
                    "EVENT_IN_PAST",
                    "Only events that start in the future can be published.");
        }
        this.status = EventStatus.PUBLISHED;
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

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getVenueName() {
        return venueName;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public int getCapacity() {
        return capacity;
    }

    public EventStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
