# Milestone 1 — Event Management Foundation

## Acceptance Checklist

- [x] **Repository layout**: `/backend`, `/frontend`, `/infra`, `/docs`, `README.md`, `.gitignore`
- [x] **Docker Compose (`/infra`)**:
  - [x] Pinned multi-arch Oracle image `gvenzl/oracle-free:23.9-slim-faststart` (`linux/amd64` and `linux/arm64`)
  - [x] Named volume `venueflow_oracle_data` for persistence across container restarts
  - [x] Health check (`healthcheck.sh`) with startup period
  - [x] Dedicated non-SYS application user/schema (`APP_USER`, default `venueflow` in `FREEPDB1`)
  - [x] Safe `.env.example` committed; real `.env` git-ignored
  - [x] Distinct bootstrap boundary: container init (`01-grant-app-user.sh`) grants privileges; Liquibase owns schema objects
- [x] **Liquibase & JPA**:
  - [x] `db/changelog/db.changelog-master.xml` with versioned changeset `001-create-events-table.xml`
  - [x] Sequence `events_seq`, table `events`, check constraints (`capacity > 0`, `ends_at > starts_at`, valid status enum strings), composite indexes on `(starts_at, id)` and `(status, starts_at, id)`
  - [x] `spring.jpa.hibernate.ddl-auto=validate` (no `schema.sql`, no Hibernate DDL generation)
  - [x] `spring.jpa.open-in-view=false`
- [x] **Backend pragmatic layered architecture**:
  - [x]Exact package structure under `com.venueflow.event` (`domain/entities`, `domain/enums`, `application/criteria`, `application/dto`, `application/impl`, `application/mapper`, `infrastructure/controller`, `infrastructure/repositories`)
  - [x] `EventRepository` extends `JpaRepository<Event, Long>` and `JpaSpecificationExecutor<Event>`, injected directly into service implementations (no ports, adapters, or repository wrappers)
  - [x] Controllers depend on `EventService` and `EventQueryService` interfaces and return DTOs exclusively
  - [x] `@Transactional` on `EventServiceImpl.create`; `@Transactional(readOnly = true)` on `EventQueryServiceImpl`
- [x] **Functional scope & API contract**:
  - [x] `POST /api/events` accepts `CreateEventDto`, assigns `DRAFT` status and UTC audit timestamps on the server, rejects unknown/server-managed fields, and returns `201 Created` with `Location` header and `EventDto`
  - [x] `GET /api/events/{id}` returns `200 OK` with `EventDto` or `404 Not Found` (`ProblemDetail`)
  - [x] `GET /api/events` supports `status`, `startsFrom` (inclusive), `startsBefore` (exclusive), `page` (default 0), `size` (default 20, max 100), and allowlisted `sort` with deterministic `(startsAt, id)` default and `id` tie-breaker
  - [x] Explicit `PageResponseDto<EventDto>` response envelope
  - [x] Consistent RFC 9457 `ProblemDetail` responses for `400` and `404` with field-level `errors` map and no leaked stack traces, SQL, or credentials
- [x] **Frontend (`frontend/`)**:
  - [x] Angular 20 standalone components, Angular Router, strict TypeScript, Reactive Forms, Angular Material 20, SCSS, and Tailwind CSS 4 via PostCSS (without Preflight conflicts)
  - [x] Committed `frontend/package-lock.json`
  - [x] Development proxy (`proxy.conf.json`) forwarding `/api` to `http://localhost:8080`
  - [x] Event list screen with toolbar, filters, pagination reset on filter change, loading/empty/error states
  - [x] Create event screen with field and cross-field (`endsAt > startsAt`) validation, local-to-UTC conversion, duplicate-submit prevention, snackbar feedback, detail navigation, and input preservation on error
  - [x] Event detail screen with local timezone formatting, timezone display, and loading/not-found/error states

---

## Verification Commands & Actual Results

> **Execution environment note:** Verification was executed on an `x86_64` host running Windows with WSL2 Ubuntu 22.04 (Docker Engine `29.5.2`, Docker Compose `v5.1.4`, OpenJDK `21.0.13` / `25.0.2`, Node `20.19.5`, npm `10.8.2`). Multi-arch manifest support (`linux/amd64` and `linux/arm64`) for `gvenzl/oracle-free:23.9-slim-faststart` was verified against Docker Hub, but native Apple Silicon (`arm64`) execution on macOS was not directly run on this machine.

| Check | Command | Result |
| --- | --- | --- |
| Backend unit & slice tests (21 tests: `EventTest`, `EventQueryServiceImplTest`, `EventControllerTest`) | `cd backend && ./mvnw test` | **PASSED** (`21 run, 0 failures, 0 errors`) |
| Backend Oracle integration suite (`EventApiIT` via Testcontainers `gvenzl/oracle-free:23.9-slim-faststart`) | `cd backend && ./mvnw verify` | **PASSED** (`21 unit + 8 Oracle IT = 29 passed, 0 failures`) |
| Empty-schema Liquibase migration & `ddl-auto=validate` on fresh Oracle volume | `docker compose up -d` + `java -jar target/venueflow-backend-0.1.0-SNAPSHOT.jar` | **PASSED** (`01-grant-app-user.sh` succeeded; changeset `001-create-events-table` applied in 99ms; Hibernate schema validation passed) |
| Live API create & retrieve (`POST /api/events`, `GET /api/events/1`) | `curl -i -X POST .../api/events` & `curl .../api/events/1` | **PASSED** (`201 Created`, `Location` header set, `status: "DRAFT"`, `+01:00` input normalized to `Z` UTC) |
| Backend restart with existing migrations | Stop & restart Spring Boot jar against populated schema | **PASSED** (Liquibase reported 0 pending changesets; `GET /api/events/1` returned the existing event) |
| Persistence across Oracle container restart | `docker compose restart oracle`, wait for `healthy`, restart backend, `GET /api/events/1` | **PASSED** (Event #1 and `GET /api/events?status=DRAFT` returned intact from the named volume) |
| Frontend unit tests (Karma + headless Chrome) | `cd frontend && npm test -- --watch=false --browsers=ChromeHeadless` | **PASSED** (`14 OF 14 SUCCESS`) |
| Frontend production build | `cd frontend && npm run build` | **PASSED** (`dist/frontend` generated cleanly, 0 errors/warnings) |
| Interactive browser click-through | Manual UI walkthrough below | **Not run in an interactive desktop browser session** (automated via `MockMvc`, `HttpTestingController`, Karma headless Chrome, and live `curl` against Spring Boot + Oracle) |

---

## Short Manual Demo Walkthrough

1. **Configure and start Oracle**
   ```bash
   cp infra/.env.example infra/.env
   cd infra
   docker compose up -d
   docker compose ps   # wait until STATUS shows (healthy)
   ```

2. **Start the Spring Boot backend**
   ```bash
   cd ../backend
   set -a; source ../infra/.env; set +a
   ./mvnw spring-boot:run
   ```
   Wait for `Liquibase: Update has been successful` and `Started VenueFlowApplication`.

3. **Start the Angular frontend**
   ```bash
   cd ../frontend
   npm ci
   npm start
   ```
   Open <http://localhost:4200>.

4. **Create an event**
   - Click **Create event** in the top toolbar.
   - Try submitting with an empty title or with **Ends** earlier than **Starts** to observe field-level validation.
   - Fill in:
     - **Title**: `Architecture Summit 2026`
     - **Description**: `Opening keynote and workshops`
     - **Venue**: `Grand Hall`
     - **Starts**: `2026-12-10T09:00` (local time)
     - **Ends**: `2026-12-10T17:00` (local time)
     - **Capacity**: `250`
   - Click **Create event**. A snackbar confirms creation and the app navigates to `/events/1`.

5. **Inspect event details**
   - Verify the status badge shows `DRAFT`, timestamps are formatted in your local timezone with the timezone abbreviation and IANA zone name displayed, and audit timestamps (`Created`, `Last updated`) are populated.

6. **Filter and paginate the event list**
   - Click **← Back to events**.
   - Filter by **Status = DRAFT** and set **Starts from** / **Starts before** around `2026-12-10`.
   - Change filters or page size and confirm pagination resets to page 1 when filters change.

7. **Verify persistence across restarts**
   ```bash
   cd ../infra
   docker compose restart oracle
   ```
   Once `docker compose ps` shows `healthy` again, refresh <http://localhost:4200/events/1> and confirm `Architecture Summit 2026` is still present.
