# Architecture (milestone 1)

VenueFlow's backend is a **pragmatic layered architecture organised by business feature**. It is
deliberately not strict Clean Architecture or hexagonal: JPA entities are the domain model, Spring
Data repositories are used directly, and there are no ports or adapters.

## Package structure

```
com.venueflow
├── VenueFlowApplication
├── event/
│   ├── domain/
│   │   ├── entities/Event.java            JPA entity + business invariants
│   │   └── enums/EventStatus.java
│   ├── application/
│   │   ├── EventService.java              modifying operations (interface)
│   │   ├── EventQueryService.java         reading and filtering (interface)
│   │   ├── criteria/EventCriteria.java    filter parameters
│   │   ├── dto/CreateEventDto, EventDto   API request/response models
│   │   ├── mapper/EventMapper.java        explicit hand-written mapping
│   │   └── impl/EventServiceImpl, EventQueryServiceImpl
│   └── infrastructure/
│       ├── controller/EventController.java
│       └── repositories/EventRepository.java   Spring Data interface
└── shared/
    ├── api/PageResponseDto.java           explicit pagination envelope
    └── error/                             exceptions + GlobalExceptionHandler (ProblemDetail)
```

`shared` exists only because two things are genuinely cross-cutting (error mapping, page envelope).

## Request flow

```
HTTP ─► EventController ─► EventService / EventQueryService (interfaces)
                                   │
                         EventServiceImpl / EventQueryServiceImpl
                                   │  (uses EventMapper, Event entity rules)
                                   ▼
                       EventRepository (Spring Data JPA) ─► Oracle
```

- Controllers depend on the service **interfaces** only and return DTOs, never entities.
- Service implementations inject `EventRepository` directly; there is no repository wrapper.
- `EventRepository` extends `JpaRepository<Event, Long>` and `JpaSpecificationExecutor<Event>`;
  filters are built as a `Specification` in the query service.

## Entity and DTO separation

- `Event` is the persistence and domain model. Its factory `Event.createDraft(...)` enforces the
  invariants (capacity > 0, end strictly after start) and always sets status `DRAFT`. IDs come from
  the Oracle sequence; `createdAt`/`updatedAt` are set by `@PrePersist`/`@PreUpdate`.
- `CreateEventDto` has no id/status/timestamps and Jackson is configured to reject unknown
  properties, so clients cannot set server-managed fields.
- Field-shape validation (blank, max length, required, positive) uses Bean Validation on the DTO.
  Business rules that involve several fields live in the entity; the date-range filter rule and
  sort allowlist live in `EventQueryServiceImpl`.
- `EventMapper` maps explicitly (no mapping framework), also trimming text.

## Transaction boundaries

- `EventServiceImpl.create` is `@Transactional`.
- `EventQueryServiceImpl` is `@Transactional(readOnly = true)` for all methods.
- Open Session in View is disabled (`spring.jpa.open-in-view=false`); everything the controller
  needs is mapped to a DTO inside the service transaction.

## Persistence and schema

- Liquibase XML (`db/changelog/db.changelog-master.xml` → `changes/001-create-events-table.xml`)
  owns the schema; Hibernate runs with `ddl-auto=validate`, so a mapping/schema mismatch fails startup.
- Enum stored as `VARCHAR2` with a check constraint; the same rules (capacity, date order) are
  also database constraints as defence in depth.
- Indexes: `(starts_at, id)` for the default ordering and date ranges, `(status, starts_at, id)` for status filtering.

## Errors

`GlobalExceptionHandler` maps everything to RFC 9457 `ProblemDetail` with an `errors` map for field
details: 400 (validation, malformed body, bad parameters), 404 (missing event, includes `eventId`),
500 (generic message; details only in server logs).

## Frontend structure

`frontend/src/app/features/events/{api,models,pages,components}` plus `shared/{datetime,http}`.
Standalone components, lazy-loaded routes, reactive forms, Angular Material for interactive
components, Tailwind (theme + utilities, **without Preflight**) for layout, SCSS for component styles.

## Tradeoffs

- Entities carry JPA annotations, so the domain is coupled to JPA. Accepted for simplicity.
- The query service returns Spring `Page<EventDto>`; the controller converts to the public envelope.
- `InvalidRequestException` (a shared exception) is thrown from the entity, a small coupling accepted to avoid a parallel exception hierarchy.
- Creation is the only write, so there is no optimistic locking yet.
- No authentication: local use only.

## Future milestones (not implemented)

Authentication, publishing/updating events, reservations with overbooking prevention, Redis, Kafka
workers for notifications, Nginx, GitHub Actions, Kubernetes, Prometheus/Grafana.
