# VenueFlow

VenueFlow is an event booking and venue management application, built step by step as a portfolio
project for learning application infrastructure.

## Milestones Implemented

- **Milestone 1 — Event management foundation**:
  Create an event (always saved as `DRAFT`), fetch it by ID, list events with pagination, and
  filter by status and `[startsFrom, startsBefore)` start-date range.
- **Milestone 2 — Event publishing & reservations with overbooking protection**:
  Publish future `DRAFT` events, reserve seats with transactional Oracle pessimistic locking
  (`SELECT ... FOR UPDATE WAIT 5`), inspect live capacity snapshots (`reservedQuantity`,
  `remainingCapacity`), look up reservations by public reference without exposing customer PII, and
  cancel reservations before the event starts.

Not in this milestone: authentication/ownership checks, request idempotency keys, temporary holds or
payments, general event editing/cancellation, Redis, Kafka, Nginx, Kubernetes, Prometheus/Grafana,
CI/CD, or automated browser E2E tests.

> **Local use only.** Authentication and reservation ownership checks are deferred to a later
> milestone. Anyone with a reservation reference can view its summary or cancel it, and there is no
> request idempotency token yet. Do not expose the backend or database beyond your own machine.

Docs: [architecture](docs/architecture.md) · [milestone 1 notes](docs/milestone-1.md) · [milestone 2 concurrency & checklist](docs/milestone-2.md)

## Prerequisites and selected versions

| Tool | Version | Notes |
| --- | --- | --- |
| Java (JDK) | 21 or newer | Built with `release 21`. Verified with JDK 21 and 25. |
| Maven | via wrapper | `backend/mvnw` downloads Maven 3.9.11. Nothing to install. |
| Node.js | 20.19+ (or 22.12+) | Required by Angular 20. |
| npm | 10+ | Lockfile `frontend/package-lock.json` is committed. Use `npm ci`. |
| Docker | Docker Desktop / Engine with Compose v2 | Runs Oracle; also used by backend integration tests (Testcontainers). |

Main dependency versions (pinned in `pom.xml`, `package-lock.json`, `docker-compose.yml`):

- Spring Boot 4.1.2 (Spring Framework 7, Hibernate 7, Jackson 3, Liquibase 5, Oracle JDBC `ojdbc11` as managed by Boot)
- Angular 20.3 (LTS), Angular Material 20.2, Tailwind CSS 4.3, TypeScript 5.9
- Oracle Database Free 23ai via `gvenzl/oracle-free:23.9-slim-faststart`

**Architecture of the Oracle image.** The tag is a multi-arch manifest (`linux/amd64` and
`linux/arm64`), so Docker pulls the native variant on Intel and Apple Silicon Macs. Check what your
Docker engine reports with `docker info --format '{{.Architecture}}'`.

## Quick start

All commands assume the repository root. Examples use macOS/Linux shell; Windows notes are below.

### 1. Environment configuration

```bash
cp infra/.env.example infra/.env
# edit infra/.env and choose your own passwords (the file is git-ignored)
```

`infra/.env` contains:

| Variable | Purpose |
| --- | --- |
| `ORACLE_PASSWORD` | SYS/SYSTEM password, used only inside the Oracle container |
| `APP_USER`, `APP_USER_PASSWORD` | Dedicated application schema user (the app never uses SYS/SYSTEM) |
| `ORACLE_PORT`, `ORACLE_PDB` | Published host port (default 1521) and service name (`FREEPDB1`) |

**Who reads it.** Docker Compose reads `infra/.env` itself. It does **not** pass variables to the
Spring Boot process you start in your terminal; export them into that shell first:

```bash
# macOS / Linux (bash, zsh)
set -a; source infra/.env; set +a
```

```powershell
# Windows PowerShell
Get-Content infra/.env | Where-Object { $_ -match '^\s*[^#]\S*=' } | ForEach-Object {
  $k, $v = $_ -split '=', 2; Set-Item "Env:$k" $v }
```

### 2. Start Oracle

```bash
cd infra
docker compose up -d
docker compose ps          # wait until the oracle service reports "healthy"
```

### 3. Run the backend (applies Liquibase migrations `001` and `002`)

```bash
cd backend
set -a; source ../infra/.env; set +a     # if not already exported in this shell
./mvnw spring-boot:run
```

Liquibase applies `001-create-events-table.xml` and `002-create-reservations-table.xml` on startup
(upgrading an existing Milestone 1 database volume in place without losing events), and Hibernate
validates all JPA mappings (`ddl-auto=validate`).

### 4. Run the frontend

```bash
cd frontend
npm ci
npm start
```

Open <http://localhost:4200>. The dev server proxies `/api` to `http://localhost:8080`
(`frontend/proxy.conf.json`).

### Application URLs

| What | URL |
| --- | --- |
| UI (Events Catalog) | <http://localhost:4200/events> |
| UI (Find Reservation) | <http://localhost:4200/reservations> |
| API | <http://localhost:8080/api/events> |
| Oracle | `localhost:1521`, service `FREEPDB1`, user `APP_USER` |

## API examples (Milestones 1 & 2)

Timestamps are ISO-8601 with an explicit offset; responses are always UTC (`Z`).

```bash
# 1. Create a future event (201 + Location header, status is always DRAFT)
curl -i -X POST http://localhost:8080/api/events -H 'Content-Type: application/json' -d '{
  "title": "Architecture Summit", "description": "Doors at 9", "venueName": "Main Hall",
  "startsAt": "2027-06-01T09:00:00Z", "endsAt": "2027-06-01T17:00:00Z", "capacity": 50 }'

# 2. Publish the DRAFT event (200 OK; 409 if not DRAFT or if startsAt is in the past)
curl -i -X POST http://localhost:8080/api/events/1/publish

# 3. Reserve seats on a PUBLISHED future event (201 + Location: /api/reservations/{reference})
curl -i -X POST http://localhost:8080/api/events/1/reservations -H 'Content-Type: application/json' -d '{
  "customerName": "Alice Rivera", "customerEmail": "alice@example.com", "quantity": 3 }'

# 4. Get event details including reservedQuantity and remainingCapacity snapshot
curl http://localhost:8080/api/events/1

# 5. Look up reservation summary by reference (omits customerName and customerEmail)
curl http://localhost:8080/api/reservations/VF-ABCDEFGH23

# 6. Cancel reservation before event starts (idempotent; restores capacity)
curl -i -X POST http://localhost:8080/api/reservations/VF-ABCDEFGH23/cancel

# 7. List events with pagination and optional status / [startsFrom, startsBefore) filters
curl 'http://localhost:8080/api/events?status=PUBLISHED&startsFrom=2027-01-01T00:00:00Z&startsBefore=2028-01-01T00:00:00Z&page=0&size=10&sort=startsAt,asc'
```

### Error responses (`application/problem+json`)

- `400 Bad Request`: invalid fields, filters, or query parameters (`errors` map with per-field details).
- `404 Not Found`: missing event (`eventId`) or missing reservation (`reference`).
- `409 Conflict`: invalid state transition (`INVALID_EVENT_STATE`, `EVENT_IN_PAST`), closed booking
  (`EVENT_NOT_PUBLISHED`, `EVENT_ALREADY_STARTED`), or insufficient seats (`INSUFFICIENT_CAPACITY`
  with `remainingCapacity`).
- `503 Service Unavailable` (`Retry-After: 1`): bounded pessimistic lock timeout (`lock.timeout = 5000ms`)
  under heavy concurrent contention on the same event.

## Local manual demo walkthrough

1. Start Oracle (`cd infra && docker compose up -d`), the backend (`cd backend && ./mvnw spring-boot:run`),
   and the frontend (`cd frontend && npm start`).
2. In the browser at <http://localhost:4200/events/new>, create a future event with `capacity = 5`.
3. On the Event Detail page (`/events/{id}`), click **Publish Event** to transition it from `DRAFT`
   to `PUBLISHED`.
4. Fill in the **Reserve Your Places** form (`quantity = 3`) and click **Confirm Reservation**.
   Verify the confirmation card displays the `VF-...` reference code and the capacity bar updates to
   `2 of 5 seats remaining (3 confirmed)`.
5. Click **Open Reservation Summary** (or navigate to `/reservations`) and look up the `VF-...`
   reference. Verify personal customer details are omitted from the public summary.
6. Click **Cancel Reservation** and confirm. Verify the reservation status becomes `CANCELLED` and
   the event's remaining capacity returns to `5 of 5 seats remaining`.

## Tests

```bash
# Backend: fast unit & WebMvc slice tests (no Docker needed)
cd backend && ./mvnw test

# Backend: all tests including Oracle integration & concurrency tests (*IT)
cd backend && ./mvnw verify

# Run only the Milestone 2 Oracle concurrency & reservation lifecycle integration test
cd backend && ./mvnw verify -Dit.test=ReservationConcurrencyIT

# Frontend: unit tests (Karma + ChromeHeadless) and production build
cd frontend && npm test -- --watch=false --browsers=ChromeHeadless
cd frontend && npm run build
```
