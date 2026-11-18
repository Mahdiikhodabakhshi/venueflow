package com.venueflow.reservation.infrastructure.repositories;

import com.venueflow.reservation.domain.entities.Reservation;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    @EntityGraph(attributePaths = "event")
    Optional<Reservation> findByReference(String reference);

    boolean existsByReference(String reference);

    /**
     * Calculates the total confirmed seats for a single event. Callers enforcing capacity limits
     * must invoke this only AFTER acquiring {@code EventRepository.findByIdForUpdate(eventId)}.
     */
    @Query("""
            select coalesce(sum(r.quantity), 0)
            from Reservation r
            where r.event.id = :eventId
              and r.status = com.venueflow.reservation.domain.enums.ReservationStatus.CONFIRMED
            """)
    int sumConfirmedQuantityByEventId(@Param("eventId") Long eventId);

    /** Batch aggregation used by read-only event queries to avoid N+1 queries. */
    @Query("""
            select r.event.id as eventId, coalesce(sum(r.quantity), 0) as reservedQuantity
            from Reservation r
            where r.event.id in :eventIds
              and r.status = com.venueflow.reservation.domain.enums.ReservationStatus.CONFIRMED
            group by r.event.id
            """)
    List<EventReservedQuantityView> sumConfirmedQuantitiesByEventIds(@Param("eventIds") Collection<Long> eventIds);

    @EntityGraph(attributePaths = "event")
    Optional<Reservation> findByReferenceAndOwnerIssuerAndOwnerSubject(
            String reference,
            String ownerIssuer,
            String ownerSubject
    );

    @EntityGraph(attributePaths = "event")
    Page<Reservation> findAllByOwnerIssuerAndOwnerSubject(
            String ownerIssuer,
            String ownerSubject,
            Pageable pageable
    );

    @Query("""
        select r.event.id
        from Reservation r
        where r.reference = :reference
          and r.ownerIssuer = :ownerIssuer
          and r.ownerSubject = :ownerSubject
        """)
    Optional<Long> findOwnedEventId(
            @Param("reference") String reference,
            @Param("ownerIssuer") String ownerIssuer,
            @Param("ownerSubject") String ownerSubject
    );

    interface EventReservedQuantityView {
        Long getEventId();

        Long getReservedQuantity();
    }
}
