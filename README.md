# VenueFlow

VenueFlow is an event booking and venue management application, built step by step as a portfolio
project for learning application infrastructure.

## Milestone 1: event management foundation

Scope (and nothing more):

- Create an event (always saved as `DRAFT`), fetch it by id, list events with pagination,
  filter by status and start-date range.
- Oracle Free in Docker Compose, schema managed by Liquibase XML changelogs.
- Spring Boot REST API, Angular UI (list, create, details).

Not in this milestone: authentication, updates/deletes/publishing, reservations, payments, Redis,
Kafka, Nginx, Kubernetes, Prometheus/Grafana, CI/CD.

> **Local use only.** This milestone has no authentication or authorization. Do not expose the
> backend or database beyond your own machine.

Docs: [architecture](docs/architecture.md) · [milestone 1 checklist and verification](docs/milestone-1.md)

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

The backend reads `APP_USER`, `APP_USER_PASSWORD` (required), `ORACLE_HOST`, `ORACLE_PORT` and
`ORACLE_PDB` (defaults `localhost`, `1521`, `FREEPDB1`). There is no default password in the code.

### 2. Start Oracle

```bash
cd infra
docker compose up -d
docker compose ps          # wait until the oracle service reports "healthy"
```

First startup on an empty volume creates the database and takes a few minutes; the health check
uses `start_period: 60s` and the container becomes `healthy` when the database accepts connections.
`docker compose logs -f oracle` shows `DATABASE IS READY TO USE!` when done.

### 3. Run the backend (applies Liquibase migrations)

```bash
cd backend
set -a; source ../infra/.env; set +a     # if not already exported in this shell
./mvnw spring-boot:run
```

Liquibase creates the `events` table, sequence, constraints and indexes on startup, then Hibernate
validates the mapping (`ddl-auto=validate`). API: <http://localhost:8080/api/events>.

### 4. Run the frontend

```bash
cd frontend
npm ci
npm start
```

Open <http://localhost:4200>. The dev server proxies `/api` to `http://localhost:8080`
(`frontend/proxy.conf.json`); there is no CORS configuration on the backend.

### Application URLs

| What | URL |
| --- | --- |
| UI | <http://localhost:4200> |
| API | <http://localhost:8080/api/events> |
| Oracle | `localhost:1521`, service `FREEPDB1`, user `APP_USER` |

## API examples

Timestamps are ISO-8601 with an explicit offset; responses are always UTC (`Z`).

```bash
# Create (201 + Location header, status is always DRAFT)
curl -i -X POST http://localhost:8080/api/events -H 'Content-Type: application/json' -d '{
  "title": "Launch party", "description": "Doors at 9", "venueName": "Main Hall",
  "startsAt": "2026-12-01T09:00:00Z", "endsAt": "2026-12-01T17:00:00+00:00", "capacity": 200 }'

# Get by id (404 ProblemDetail if missing)
curl http://localhost:8080/api/events/1

# List: page (default 0), size (default 20, max 100), sort (default startsAt,id)
curl 'http://localhost:8080/api/events?status=DRAFT&startsFrom=2026-12-01T00:00:00Z&startsBefore=2027-01-01T00:00:00Z&page=0&size=10&sort=startsAt,desc'
```

- `startsFrom` is an inclusive lower bound, `startsBefore` an exclusive upper bound, both on `startsAt`.
  `startsFrom` must be earlier than `startsBefore`. Prefer `Z`; a literal `+` in a query string must be written `%2B`.
- Allowed sort properties: `id`, `title`, `startsAt`, `endsAt`, `capacity`, `status` (`,asc` or `,desc`). `id` is always appended as a tie-breaker.
- The create body accepts only `title`, `description`, `venueName`, `startsAt`, `endsAt`, `capacity`.
  Sending `id`, `status`, `createdAt` or any unknown property returns 400.
- Errors are RFC 9457 `ProblemDetail`, with per-field details in `errors`:

```json
{ "type": "https://venueflow.dev/problems/bad-request", "title": "Validation failed", "status": 400,
  "detail": "One or more fields are invalid.", "instance": "/api/events",
  "errors": { "capacity": "must be greater than 0" } }
```

## Time zones

- Storage and API: UTC. Oracle column type `TIMESTAMP(6) WITH TIME ZONE`, mapped to `java.time.Instant`
  (`hibernate.jdbc.time_zone=UTC`). Values are truncated to microseconds so what the API returns equals what is stored.
- API input: any ISO-8601 timestamp with an explicit offset (`Z`, `+02:00`). A timestamp without offset is rejected.
- Angular: `datetime-local` inputs have no zone, so they are interpreted as the user's local time
  (`new Date(value).toISOString()`), never as UTC. Dates are displayed in the browser's time zone
  with the zone name (for example "CET") shown; the details page also names the IANA zone.

## Tests

```bash
# Backend: fast tests (domain rules, query rules, HTTP contract). No Docker needed.
cd backend && ./mvnw test

# Backend: all tests including Oracle integration tests (*IT). Needs Docker running.
# Testcontainers starts gvenzl/oracle-free:23.9-slim-faststart; the first run pulls ~1 GB.
cd backend && ./mvnw verify

# Frontend: unit tests (Karma needs Chrome/Chromium), then production build
cd frontend && npm test -- --watch=false --browsers=ChromeHeadless
cd frontend && npm run build
```

## Database persistence and lifecycle

- Data lives in the named volume `venueflow_oracle_data`.
- Normal stop/start keeps data: `docker compose stop` / `docker compose start` (or `down` then `up -d`).
- Scripts in `infra/oracle/init` run **only when the volume is empty** (first initialisation). Editing them later has no effect on an existing volume.
- Responsibilities: the container creates the application user (and `01-grant-app-user.sh` makes its privileges explicit); Liquibase creates tables, sequences, constraints and indexes.
- Liquibase changesets are immutable once applied. To evolve the schema, add a new changeset file and include it in `db.changelog-master.xml`.

> ⚠️ **Destructive:** this deletes the database and all events, and re-runs initialisation:
> ```bash
> cd infra && docker compose down -v
> ```

## Troubleshooting

| Symptom | Likely cause and fix |
| --- | --- |
| `docker compose` complains a variable is missing | `infra/.env` does not exist. Copy it from `.env.example`. |
| Backend fails with `Could not resolve placeholder 'APP_USER_PASSWORD'` | Variables were not exported in the shell that runs Maven (see step 1). |
| `ORA-01017 invalid username/password` | The password in your shell differs from the one the volume was initialised with. Passwords are fixed on first initialisation; use the original value or (destructive) recreate the volume. |
| `ORA-12514` / connection refused right after start | Database still starting. Wait for `healthy`. |
| `port is already allocated` on 1521 | Another Oracle is running. Stop it or set `ORACLE_PORT` in `infra/.env` (and export it for the backend). |
| Integration tests cannot find Docker | Start Docker; Testcontainers needs a reachable Docker engine. |
| UI shows "Cannot reach the server" | Backend not running on port 8080, or `npm start` was not used (the proxy only exists in the dev server). |
| Image pull fails or is very slow | The Oracle image is large (~1 GB). Retry on a good connection. |

## Repository layout

```
backend/   Spring Boot API (Maven wrapper)
frontend/  Angular app
infra/     docker-compose.yml, .env.example, Oracle init scripts
docs/      architecture and milestone notes
```
