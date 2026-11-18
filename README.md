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
- **Milestone 3 — Authentication, authorization, ownership & My reservations**:
  Spring Boot BFF using OAuth2 Authorization Code Flow with PKCE against Keycloak, HttpOnly session
  cookies, CSRF protection, `CUSTOMER` and `ADMIN` role enforcement, OIDC `(owner_issuer, owner_subject)`
  reservation ownership, paginated `GET /api/reservations` (**My reservations**), Angular functional
  role guards with sanitized return URLs, and RP-Initiated Logout.

Deferred to future milestones: request idempotency keys (`Idempotency-Key`), temporary seat holds or
payments, general event editing/cancellation, Docker + Nginx production packaging, Redis, Kafka,
Kubernetes, Prometheus/Grafana, and automated browser E2E tests.

Docs: [architecture](docs/architecture.md) · [milestone 1 notes](docs/milestone-1.md) · [milestone 2 concurrency & checklist](docs/milestone-2.md) · [milestone 3 auth & checklist](docs/milestone-3.md)

## Prerequisites and selected versions

| Tool | Version | Notes |
| --- | --- | --- |
| Java (JDK) | 21 or newer | Built with `release 21`. Verified with JDK 21 and 25. |
| Maven | via wrapper | `backend/mvnw` downloads Maven 3.9.11. Nothing to install. |
| Node.js | 20.19+ (or 22.12+) | Required by Angular 20. |
| npm | 10+ | Lockfile `frontend/package-lock.json` is committed. Use `npm ci`. |
| Docker | Docker Desktop / Engine with Compose v2 | Runs Oracle & Keycloak; also used by backend integration tests (Testcontainers). |

Main dependency versions (pinned in `pom.xml`, `package-lock.json`, `docker-compose.yml`):

- Spring Boot 4.1.2 (Spring Framework 7, Spring Security 7, Hibernate 7, Jackson 3, Liquibase 5, Oracle JDBC `ojdbc11`)
- Angular 20.3 (LTS), Angular Material 20.2, Tailwind CSS 4.3, TypeScript 5.9
- Oracle Database Free 23ai via `gvenzl/oracle-free:23.9-slim-faststart`
- Keycloak 26.8.2 via `quay.io/keycloak/keycloak:26.8.2`

**Architecture of the Oracle image.** The tag is a multi-arch manifest (`linux/amd64` and
`linux/arm64`), so Docker pulls the native variant on Intel and Apple Silicon Macs. Check what your
Docker engine reports with `docker info --format '{{.Architecture}}'`.

## Quick start

All commands assume the repository root. Examples use macOS/Linux shell; Windows PowerShell notes are included below.

### 1. Environment configuration

```bash
cp infra/.env.example infra/.env
# edit infra/.env and choose your own passwords/secrets (the file is git-ignored)
```

`infra/.env` contains:

| Variable | Purpose |
| --- | --- |
| `ORACLE_PASSWORD` | SYS/SYSTEM password, used only inside the Oracle container |
| `APP_USER`, `APP_USER_PASSWORD` | Dedicated application schema user (the app never uses SYS/SYSTEM) |
| `ORACLE_PORT`, `ORACLE_PDB` | Published host port (default 1521) and service name (`FREEPDB1`) |
| `KEYCLOAK_PORT`, `KEYCLOAK_ADMIN_USERNAME`, `KEYCLOAK_ADMIN_PASSWORD` | Local Keycloak port (default `8180`) and bootstrap admin credentials |
| `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_CLIENT_ID`, `KEYCLOAK_CLIENT_SECRET` | OIDC BFF issuer URI and confidential client credentials |
| `SESSION_COOKIE_SECURE` | Set to `false` only for local HTTP development; defaults to `true` for HTTPS deployments |

**Who reads it.** Docker Compose reads `infra/.env` itself. Under the default `local` Spring profile,
`backend/src/main/resources/application-local.yml` optionally imports `infra/.env` and sets
`SESSION_COOKIE_SECURE` to `false` by default; non-local profiles do not import `.env` and keep
`SESSION_COOKIE_SECURE=true` unless overridden.

### 2. Start Oracle and Keycloak

```bash
cd infra
docker compose up -d
docker compose ps          # wait until oracle reports "healthy" and keycloak is up
```

### 3. Run the backend (applies Liquibase migrations `001`–`003`)

```bash
cd backend
./mvnw spring-boot:run
```

Liquibase applies `001-create-events-table.xml`, `002-create-reservations-table.xml`, and
`003-add-reservation-ownership.xml` on startup (upgrading existing volumes in place without losing
existing events or legacy reservations), and Hibernate validates all JPA mappings (`ddl-auto=validate`).

### 4. Run the frontend

```bash
cd frontend
npm ci
npm start
```

Open <http://localhost:4200>. The dev server proxies `/api`, `/oauth2`, and `/login` to
`http://localhost:8080` (`frontend/proxy.conf.json`).

### Keycloak realm setup & live volume notes

- `infra/docker-compose.yml` mounts `./keycloak:/opt/keycloak/data/import:ro` so Keycloak imports
  `infra/keycloak/venueflow-realm.json` when initializing an empty `venueflow_keycloak_data` volume.
- `venueflow-realm.json` configures the `venueflow-bff` client with `${VENUEFLOW_CLIENT_SECRET}`, PKCE
  (`S256`), valid redirect URI `http://localhost:8080/login/oauth2/code/keycloak`, valid post-logout
  redirect URI `http://localhost:4200/`, and the `application_roles` realm-role protocol mapper
  (including `CUSTOMER` and `ADMIN` roles). Self-registration is enabled (`registrationAllowed: true`)
  and new users receive `CUSTOMER` via `default-roles-venueflow`.
- **Existing Keycloak volume:** Editing `infra/keycloak/venueflow-realm.json` does **not** update an
  already-initialized `venueflow_keycloak_data` volume. On an existing Keycloak volume, verify in the
  Keycloak Admin Console (<http://localhost:8180>) under Clients → `venueflow-bff`:
  1. **Client authentication** is enabled with a secret matching `KEYCLOAK_CLIENT_SECRET` in `infra/.env`.
  2. **Valid redirect URIs** contains `http://localhost:8080/login/oauth2/code/keycloak`.
  3. **Valid post logout redirect URIs** contains `http://localhost:4200/` (exact trailing slash).
  4. **PKCE Code Challenge Method** is `S256` (Advanced settings).
  5. **Client scopes → `venueflow-bff-dedicated` → Mappers** includes a Realm Role mapper writing
     claim `application_roles` (multivalued String) to ID token, access token, and userinfo.

### Sign out flow

VenueFlow signs out in two stages: the CSRF-protected `POST /api/auth/logout` invalidates the
Spring session and clears its `JSESSIONID` cookie, then Spring Security starts Keycloak's
RP-Initiated Logout (`end_session_endpoint`). Angular submits this via a hidden HTML form with the
CSRF token so the browser follows Keycloak's redirect cleanly.

### Application URLs

| What | URL |
| --- | --- |
| UI (Discover / Events Catalog) | <http://localhost:4200/events> |
| UI (Create Event — `ADMIN`) | <http://localhost:4200/events/new> |
| UI (My Reservations — `CUSTOMER`) | <http://localhost:4200/reservations> |
| UI (Reservation Summary — `CUSTOMER` owner) | <http://localhost:4200/reservations/{reference}> |
| API (Events) | <http://localhost:8080/api/events> |
| API (My Reservations) | <http://localhost:8080/api/reservations> |
| API (Session & CSRF) | <http://localhost:8080/api/auth/me>, <http://localhost:8080/api/auth/csrf> |
| Oracle | `localhost:1521`, service `FREEPDB1`, user `APP_USER` |
| Keycloak | <http://localhost:8180/realms/venueflow> |

## API summary (Milestones 1–3)

Timestamps are ISO-8601 with an explicit offset; responses are always UTC (`Z`). State-changing
requests require an authenticated session and a valid CSRF token (`X-CSRF-TOKEN` header from
`GET /api/auth/csrf`).

| Method & Path | Access | Notes |
| --- | --- | --- |
| `GET /api/events` | Public | Anonymous/`CUSTOMER` receive `PUBLISHED` events only; `ADMIN` can query all statuses |
| `GET /api/events/{id}` | Public | Non-`ADMIN` receive `404` for non-`PUBLISHED` events |
| `POST /api/events` | `ADMIN` | Creates `DRAFT` event (`201` + `Location`) |
| `POST /api/events/{id}/publish` | `ADMIN` | Publishes future `DRAFT` event (`200`) |
| `POST /api/events/{eventId}/reservations` | `CUSTOMER` | Reserves seats under Oracle `FOR UPDATE WAIT 5` lock; owner set from OIDC `(issuer, subject)` |
| `GET /api/reservations` | `CUSTOMER` | Paginated summary of the authenticated owner's reservations (`ownerIssuer` + `ownerSubject`) |
| `GET /api/reservations/{reference}` | `CUSTOMER` (owner) | Returns summary without PII; returns `404` for unowned or legacy rows |
| `POST /api/reservations/{reference}/cancel` | `CUSTOMER` (owner) | Idempotent pre-start cancellation; returns `404` for unowned or legacy rows |
| `GET /api/auth/me` | Authenticated | Minimal user identity & roles with `Cache-Control: no-store` (`401` JSON if anonymous) |
| `GET /api/auth/csrf` | Public | CSRF token metadata with `Cache-Control: no-store` |
| `POST /api/auth/logout` | Authenticated | Invalidates local session, clears cookie, redirects to Keycloak logout |

### Error responses (`application/problem+json`)

- `400 Bad Request`: invalid fields, filters, sort properties, or query parameters (`errors` map).
- `401 Unauthorized`: unauthenticated request to a protected `/api/**` endpoint (JSON, never HTML redirect).
- `403 Forbidden`: missing required role (`CUSTOMER`/`ADMIN`) or missing/invalid CSRF token.
- `404 Not Found`: missing/draft event (for non-`ADMIN`) or missing/unowned/legacy reservation.
- `409 Conflict`: invalid state transition (`INVALID_EVENT_STATE`, `EVENT_IN_PAST`), closed booking
  (`EVENT_NOT_PUBLISHED`, `EVENT_ALREADY_STARTED`), or insufficient seats (`INSUFFICIENT_CAPACITY`
  with `remainingCapacity`).
- `503 Service Unavailable` (`Retry-After: 1`): bounded pessimistic lock timeout (`lock.timeout = 5000ms`)
  under heavy concurrent contention on the same event.

## Tests

```bash
# Backend: fast unit & WebMvc slice tests (no Docker needed)
cd backend && ./mvnw test

# Backend: all tests including Oracle integration & concurrency tests (*IT)
cd backend && ./mvnw verify

# Frontend: unit tests (Karma + ChromeHeadless) and production build
cd frontend && npm test -- --watch=false --browsers=ChromeHeadless
cd frontend && npm run build
```
