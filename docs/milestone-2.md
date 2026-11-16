# Milestone 2: Event Publishing & Reservations with Overbooking Protection

## Scope Summary

- **Event Publishing (`POST /api/events/{id}/publish`)**:
  - Transitions a `DRAFT` event that starts in the future to `PUBLISHED`.
  - Returns `200 OK` with updated `EventDto` (`reservedQuantity`, `remainingCapacity`).
  - Returns `404 Not Found` if the event does not exist, or `409 Conflict` if the event is not in
    `DRAFT` status or starts in the past/present.
- **Seat Reservations (`POST /api/events/{eventId}/reservations`)**:
  - Accepts `customerName` (required, max 150 chars), `customerEmail` (required, valid email, max
    254 chars), and `quantity` (required positive integer).
  - Acquires a pessimistic write lock (`SELECT ... FOR UPDATE WAIT 5`) on the parent `Event` row,
    computes confirmed reservations (`SUM(quantity) WHERE status = 'CONFIRMED'`), rejects requests
    exceeding remaining capacity (`409 Conflict` with `code: INSUFFICIENT_CAPACITY` and
    `remainingCapacity`), and saves the `CONFIRMED` reservation in the same transaction.
  - Generates a unique public reference (`VF-XXXXXXXXXX`) and returns `201 Created` with a
    `Location: /api/reservations/{reference}` header.
- **Public Reservation Lookup (`GET /api/reservations/{reference}`)**:
  - Returns `ReservationSummaryDto` (`reference`, `eventId`, `eventTitle`, `venueName`,
    `eventStartsAt`, `eventEndsAt`, `quantity`, `status`, `createdAt`, `updatedAt`).
  - Excludes `customerName` and `customerEmail`.
- **Reservation Cancellation (`POST /api/reservations/{reference}/cancel`)**:
  - Acquires the parent `Event` write lock (same lock order: `Event` → `Reservation`), verifies the
    event has not started, transitions `CONFIRMED → CANCELLED`, and releases capacity.
  - Idempotent: repeating cancellation on an already `CANCELLED` reservation returns the current
    cancelled summary without releasing capacity twice. A `CANCELLED` reservation can never be
    re-confirmed.

## Database Migration (`002-create-reservations-table.xml`)

- Milestone 1 changeset `001-create-events-table.xml` is untouched.
- Changeset `002-create-reservations-table.xml` adds:
  - Sequence `reservations_seq` (`START WITH 1 INCREMENT BY 1 CACHE 20`)
  - Table `reservations` with primary key `pk_reservations`, unique constraint
    `uq_reservations_reference` on `reference`, foreign key `fk_reservations_event` referencing
    `events(id)`, check constraints `chk_reservations_quantity_positive` (`quantity > 0`) and
    `chk_reservations_status_valid` (`status IN ('CONFIRMED', 'CANCELLED')`), and composite index
    `idx_reservations_event_status` on `(event_id, status, quantity)`.
- Both fresh database initialization (`001` + `002`) and upgrading an existing Milestone 1 volume
  apply cleanly without losing existing rows in `events`.

## Reproducing the Oracle Concurrency Test

With Docker running:

```bash
cd backend
./mvnw verify -Dit.test=ReservationConcurrencyIT
```

`ReservationConcurrencyIT#concurrentReservationsForLastSeatAllowExactlyOneSuccessAndPreventOverbooking`
creates a future published event with `capacity = 1`, coordinates two simultaneous reservation
requests on separate worker threads using `CountDownLatch`, and verifies that:

1. Exactly one request receives `201 Created`.
2. Exactly one request receives `409 Conflict` (`code = INSUFFICIENT_CAPACITY`, `remainingCapacity = 0`).
3. `GET /api/events/{id}` reports `reservedQuantity = 1` and `remainingCapacity = 0`.
4. Only one `CONFIRMED` reservation row exists in Oracle (failed requests leave no partial rows).

## Known Limitations Deferred to Future Milestones

1. **Authentication & Ownership Checks**: Deferred. Public lookup and cancellation by reference do
   not verify customer identity; PII is excluded from `ReservationSummaryDto`, and this milestone
   must not be exposed publicly.
2. **Request Idempotency**: Deferred. If a client experiences an ambiguous network drop after
   sending `POST /api/events/{eventId}/reservations`, resubmitting could create a second
   reservation. The Angular UI prevents double clicks while a request is pending and never
   automatically retries reservation creation.
3. **Automated Browser E2E Tests**: Deferred.
