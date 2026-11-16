# Architecture (Milestones 1 & 2)

VenueFlow's backend uses a **pragmatic layered architecture organised by business feature**. It is
deliberately not strict Clean Architecture or hexagonal: JPA entities are the domain model, Spring
Data repositories are injected directly into service implementations, and there are no ports or
adapter wrappers.

## Package structure

```
com.venueflow
├── VenueFlowApplication
├── event/
│   ├── domain/
│   │   ├── entities/Event.java                     JPA entity + creation/publish invariants
│   │   └── enums/EventStatus.java                  DRAFT, PUBLISHED, CANCELLED, COMPLETED
│   ├── application/
│   │   ├── EventService.java                       modifying operations (create, publish)
│   │   ├── EventQueryService.java                  reading and filtering
│   │   ├── criteria/EventCriteria.java             filter parameters
│   │   ├── dto/CreateEventDto, EventDto            API request/response models
│   │   ├── mapper/EventMapper.java                 explicit hand-written mapping
│   │   └── impl/EventServiceImpl, EventQueryServiceImpl
│   └── infrastructure/
│       ├── controller/EventController.java
│       └── repositories/EventRepository.java       Spring Data JPA + findByIdForUpdate lock
├── reservation/
│   ├── domain/
│   │   ├── entities/Reservation.java               JPA entity + booking/cancellation rules
│   │   └── enums/ReservationStatus.java            CONFIRMED, CANCELLED
│   ├── application/
│   │   ├── ReservationService.java                 modifying operations (create, cancel)
│   │   ├── ReservationQueryService.java            read-only reference lookup
│   │   ├── dto/CreateReservationDto, ReservationDto, ReservationSummaryDto
│   │   ├── mapper/ReservationMapper.java           explicit hand-written mapping
│   │   └── impl/ReservationServiceImpl, ReservationQueryServiceImpl
│   └── infrastructure/
│       ├── controller/ReservationController.java
│       └── repositories/ReservationRepository.java Spring Data JPA + confirmed seat aggregation
└── shared/
    ├── api/PageResponseDto.java                    explicit pagination envelope
    └── error/                                      exceptions + GlobalExceptionHandler (ProblemDetail)
```

## Concurrency & Overbooking Protection

### Why naive "read availability, then save reservation" oversells under concurrency

Suppose an event has `capacity = 1` and `0` confirmed reservations under Oracle's default
`READ_COMMITTED` isolation level:

1. **Transaction A** executes `SELECT COALESCE(SUM(quantity), 0) FROM reservations WHERE event_id = 7 AND status = 'CONFIRMED'` → reads `0` (`1` seat remaining).
2. **Transaction B** (concurrently, before A commits) executes the same `SELECT SUM(...)` → also reads `0` (`1` seat remaining).
3. **Transaction A** inserts a `CONFIRMED` reservation (`quantity = 1`) and commits.
4. **Transaction B** inserts a `CONFIRMED` reservation (`quantity = 1`) and commits.

Both requests succeed (`201 Created`) and `2` seats are confirmed for a `1`-seat event.

- **Why checking in Angular is insufficient**: Displayed availability (`reservedQuantity`, `remainingCapacity`) is only a point-in-time snapshot fetched earlier over HTTP.
- **Why `@Transactional` alone is insufficient**: Under `READ_COMMITTED`, plain `SELECT` queries do not block concurrent readers or writers, and inserting two distinct rows into `reservations` does not violate any unique key constraint.

### Chosen Database Locking Protocol (`SELECT ... FOR UPDATE WAIT 5`)

Instead of maintaining a second mutable availability counter, Oracle remains the single source of
truth and serializes competing operations on the parent `events` row:

1. **Consistent Lock Order (`Event` → `Reservation`)**:
   Every modifying operation on event status or confirmed reservation quantities (`publish`,
   `create`, `cancel`) acquires a pessimistic write lock on the parent `Event` row first via
   `EventRepository.findByIdForUpdate(eventId)` (`@Lock(LockModeType.PESSIMISTIC_WRITE)` with
   `jakarta.persistence.lock.timeout = 5000`, which Hibernate translates to
   `SELECT ... FROM events WHERE id = ? FOR UPDATE WAIT 5` on Oracle).
2. **Calculate Availability Inside the Lock**:
   Only *after* acquiring the `Event` row lock does `ReservationServiceImpl` execute
   `reservationRepository.sumConfirmedQuantityByEventId(event.getId())`. If a competing transaction
   was already in flight, the second transaction blocks on `FOR UPDATE` until the first commits, and
   then sees the newly committed `CONFIRMED` reservation in its `SUM(quantity)` query.
3. **Same Lock Protocol for Cancellation**:
   `ReservationServiceImpl.cancel(reference)` also locks the parent `Event` row before changing
   reservation status (`CONFIRMED → CANCELLED`), ensuring booking and cancellation serialize cleanly
   in the exact same lock acquisition order (`Event` first, `Reservation` second).
4. **Bounded Lock Wait & Contention Handling**:
   If lock acquisition exceeds 5 seconds, Oracle raises `ORA-30006` (`PessimisticLockingFailureException`
   / `LockTimeoutException`), which `GlobalExceptionHandler` maps to `503 Service Unavailable` with
   `Retry-After: 1` (`https://venueflow.dev/problems/lock-timeout`). Unrelated database failures
   are never misclassified as capacity conflicts or lock timeouts.

## Privacy & Deferred Security Scope

- **Customer PII protection**:
  - `GET /api/reservations/{reference}` and `POST /api/reservations/{reference}/cancel` return
    `ReservationSummaryDto`, which excludes `customerName` and `customerEmail`.
  - `CreateReservationDto.toString()` and `ReservationDto.toString()` redact customer PII so names
    and email addresses are never written to application logs.
- **Deferred to later milestones**:
  - Authentication, customer identity verification, and reservation ownership checks are not
    implemented in Milestone 2. Anyone with a reservation reference can view its summary or cancel
    it; do not deploy publicly.
  - Request idempotency keys (`Idempotency-Key`) are not implemented yet. The Angular UI prevents
    duplicate clicks while a request is in flight and never auto-retries reservation creation.
