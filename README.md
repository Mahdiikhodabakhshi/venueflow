# VenueFlow

Event booking with transactional capacity control, identity-based reservation ownership, and a containerized delivery workflow.

VenueFlow combines an Angular client, a Spring Boot backend-for-frontend (BFF), and Oracle persistence. Keycloak handles authentication; application authorization and reservation ownership are enforced by the backend. GitHub Actions verifies changes, publishes versioned application images to GHCR, and promotes development tags. Prometheus and Grafana provide runtime metrics, dashboards, and availability alerting.

## Architecture

```mermaid
flowchart TD
    Browser["Browser · Angular"] -->|"Application requests"| Nginx["Nginx · static hosting and proxy"]
    Nginx -->|"API and authentication routes"| Backend["Spring Boot BFF"]
    Browser -->|"Sign-in and sign-out navigation"| Keycloak["Keycloak"]
    Backend -->|"OIDC"| Keycloak
    Backend -->|"Transactions and row locks"| Oracle["Oracle Free"]
    Prometheus["Prometheus"] -->|"Scrape internal management endpoint"| Backend
    Grafana["Grafana"] -->|"PromQL"| Prometheus
```

| Layer | Technology | Responsibility |
| --- | --- | --- |
| Client | Angular 20, Angular Material, Tailwind CSS | Event discovery, reservation workflows, role-aware navigation |
| Application | Java 21, Spring Boot 4, Spring Security | Business rules, BFF sessions, authorization, REST API |
| Persistence | Oracle Free, Spring Data JPA, Liquibase | Transactional state, concurrency control, schema migrations |
| Identity | Keycloak | OIDC authentication, roles, registration, SSO logout |
| Runtime | Docker Compose, Nginx | Service networking, static hosting, reverse proxy, persistent storage |
| Delivery | GitHub Actions, GHCR | Verification, image builds, version allocation, publishing |
| Observability | Actuator, Micrometer, Prometheus, Grafana | Runtime measurements, provisioned dashboards, scrape-failure alerting |

The backend is deployed as one application. Database transactions coordinate event capacity and reservation state without introducing distributed coordination.

## Domain behavior and consistency

- Events are created as `DRAFT`. Only future draft events can be published.
- Public and customer browsing exposes published events. Administrators can access other statuses.
- Listings support pagination, sorting, status filtering, and the half-open date range `[startsFrom, startsBefore)`.
- Booking validates event status, start time, and remaining capacity inside a transaction.
- Booking and cancellation follow an event-first locking protocol. Oracle pessimistic row locking uses a bounded wait (`SELECT ... FOR UPDATE WAIT 5`) to serialize competing capacity changes.
- Cancellation is restricted to the reservation owner and permitted before the event starts. Repeated cancellation does not release capacity twice.
- Reservation ownership is derived from the validated OIDC issuer and subject. References identify reservations but do not authorize access.
- Owner filtering is applied before reservation pagination and counting. Unowned legacy reservations remain inaccessible to customers.

Capacity exhaustion and invalid state transitions return domain conflicts. Lock contention is bounded and reported as a retryable service-unavailable response. This distinction lets clients handle business rejection separately from transient contention.

## Authentication and authorization

The BFF uses OAuth2 Authorization Code flow with PKCE. Tokens remain on the backend; Angular authenticates application requests through an HttpOnly session cookie. State-changing application requests require a valid CSRF token.

| Identity | Access |
| --- | --- |
| Anonymous | Published event browsing and authentication entry points |
| `CUSTOMER` | Booking, owner-scoped reservation listing, lookup, and cancellation |
| `ADMIN` | Event creation, publishing, and access to non-published events |
| `ADMIN` + `CUSTOMER` | Both sets of permissions, with reservation ownership still enforced |

Angular route guards and navigation reflect the session state. Backend authorization remains authoritative. Missing, foreign-owned, and unowned legacy reservation references return `404` to customers.

Logout invalidates the application session and initiates Keycloak RP-Initiated Logout. Role or mapper changes require a fresh authentication session before updated authorities take effect.

**Identity continuity matters:** changing the realm, issuer URL, or user subject can break ownership matches for existing reservations. Environment changes must account for both database state and identity configuration.

## Running the application

Commands below assume the repository root and a Linux/WSL shell.

### Prerequisites

- Docker Engine/Desktop with Compose and Linux-container support.
- Access to the private GHCR packages when using registry images.
- For host development: JDK 21, a Node.js 22 release supported by Angular 20, and npm.
- Chrome/Chromium for Karma tests; a reachable Docker daemon for Oracle integration tests.

Maven is provided through the committed Wrapper. Frontend dependencies are installed from the committed lockfile with `npm ci`.

### Environment setup

```bash
cp infra/.env.example infra/.env
```

Replace the example credentials and supply the image settings required by the selected Compose file. Keep `.env` out of version control.

| Configuration | Purpose |
| --- | --- |
| `ORACLE_PASSWORD` | Oracle administrative bootstrap password |
| `APP_USER`, `APP_USER_PASSWORD` | Dedicated application schema credentials |
| `KEYCLOAK_ADMIN_USERNAME`, `KEYCLOAK_ADMIN_PASSWORD` | Keycloak bootstrap administrator |
| `KEYCLOAK_IMAGE` | Explicit Keycloak image selection for the containerized stack |
| `KEYCLOAK_CLIENT_SECRET` | Shared confidential-client secret for Spring and Keycloak |
| `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_CLIENT_ID` | Local-process OIDC configuration |
| `KEYCLOAK_REDIRECT_URI`, `VENUEFLOW_FRONTEND_URL` | Callback and application redirect destinations |
| `SESSION_COOKIE_SECURE` | Cookie transport policy; disabled only for the local HTTP setup |
| `GRAFANA_ADMIN_USER`, `GRAFANA_ADMIN_PASSWORD` | Initial Grafana administrator credentials |

Compose substitutes values from `--env-file`; only declared service environment values enter a container. Spring's `local` profile separately imports the local environment file. Container services explicitly activate the `docker` profile. Shell environment variables can override imported local properties.

The realm import uses `${VENUEFLOW_CLIENT_SECRET}`. Compose maps that value and Spring's client-secret setting from the same configured secret. Editing the realm JSON does not update a realm already stored in Keycloak: apply client changes through the Admin Console when reusing an initialized volume.

### Run published images

Add the following entry to the hosts file on the machine running the browser:

```text
127.0.0.1 auth.venueflow.test
```

For a Windows browser, edit `C:\Windows\System32\drivers\etc\hosts`. Docker's network alias independently resolves this hostname inside the container network.

Authenticate to GHCR if the packages are private:

```bash
docker login ghcr.io -u YOUR_GITHUB_USERNAME
```

Use a token authorized to read the packages at the password prompt. Registry authentication is separate from SSH authentication for Git.

Validate and start:

```bash
docker compose --env-file infra/.env \
  -f infra/docker-compose-registry.yml config --quiet

docker compose --env-file infra/.env \
  -f infra/docker-compose-registry.yml up -d --pull always --no-build
```

| Service | Local URL |
| --- | --- |
| VenueFlow | http://localhost:8088/events |
| Keycloak | http://auth.venueflow.test:8181 |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3000 |

The registry entry point uses published images and has no application build configuration. The build-oriented `infra/docker-compose-prod.yml` is an alternative entry point for the same application stack; use `up -d --build` with that file to build locally. Despite its filename, it is configured for local HTTP operation.

Preserve the Compose project name and named volumes when switching entry points.

### Host development

Start Oracle and Keycloak:

```bash
docker compose --env-file infra/.env \
  -f infra/docker-compose.yml up -d
```

Wait for Oracle readiness and Keycloak startup, then start the applications in separate terminals:

```bash
./backend/mvnw -f backend/pom.xml spring-boot:run
```

```bash
npm --prefix frontend ci
npm --prefix frontend start
```

Open http://localhost:4200/events. The Angular development proxy forwards `/api`, `/oauth2`, and `/login` to Spring on port `8080`.

| OIDC setting | Host development | Containerized application |
| --- | --- | --- |
| Issuer | `http://localhost:8180/realms/venueflow` | `http://auth.venueflow.test:8181/realms/venueflow` |
| Client | `venueflow-bff` | `venueflow-bff` |
| Callback | `http://localhost:8080/login/oauth2/code/keycloak` | `http://localhost:8088/login/oauth2/code/keycloak` |
| Post-logout destination | `http://localhost:4200/` | `http://localhost:8088/` |

## Runtime and operations

Nginx serves Angular's static output and forwards API and authentication routes to `backend:8080`. Angular calls relative `/api` URLs through the same browser origin. The `index.html` fallback supports direct navigation and route refreshes.

Service-to-service traffic uses Compose DNS, including `oracle:1521` and `backend:8080`. Backend and Oracle ports are not published in the containerized stack. Nginx supplies the public origin through forwarded headers, which Spring processes using its Docker-profile configuration.

Inspect the running stack:

```bash
docker compose --env-file infra/.env \
  -f infra/docker-compose-registry.yml ps

docker compose --env-file infra/.env \
  -f infra/docker-compose-registry.yml logs --tail=100 backend keycloak
```

Normal shutdown preserves named volumes:

```bash
docker compose --env-file infra/.env \
  -f infra/docker-compose-registry.yml down
```

Adding `-v` removes managed named volumes and their data. Volume deletion is not part of routine startup, updates, or rollback.

### Version selection and rollback

Published backend and frontend images share a `YYYYMMDD.n` version. The mutable `develop` aliases provide convenient access to the promoted development build; explicit date versions identify a particular application pair.

Where the registry Compose file uses `${APP_VERSION:-develop}`, select a matching pair with:

```bash
APP_VERSION=YYYYMMDD.N docker compose --env-file infra/.env \
  -f infra/docker-compose-registry.yml up -d --pull always --no-build
```

Replace `YYYYMMDD.N` with a version published for both components. Preserve the same project and volumes. Before reverting application images, verify compatibility with the current schema and retain an appropriate database backup. Image rollback does not reverse Liquibase migrations.

## Observability

The Docker profile exposes `/actuator/health` and `/actuator/prometheus` on internal management port `9091`. A separate security chain permits only the intended monitoring reads on that listener. Nginx does not proxy it, and the port is not published to the host.

Prometheus scrapes `backend:9091` every 15 seconds and persists metrics in a named volume. Grafana provisions its Prometheus data source and the **VenueFlow Overview** dashboard from repository files.

| Dashboard panel | Signal |
| --- | --- |
| Backend scrape availability | Whether Prometheus can collect backend metrics |
| JVM heap used | Current heap consumption |
| Application requests per second | HTTP traffic excluding Actuator routes |
| Server errors per second | HTTP 5xx responses excluding Actuator routes |
| Average response time | Mean server-side request duration, excluding Actuator routes |

`VenueFlowBackendScrapeFailed` fires after one minute of failed backend scrapes. Recovery clears the condition after collection resumes. The alert is visible in Prometheus; external notification delivery is not configured.

Scrape availability is not an end-to-end business health check. Metrics supplement application tests and logs; they do not establish that booking, authentication, or every database operation is working.

Monitoring configuration is maintained under `infra/prometheus/` and `infra/grafana/`. Dashboard changes are exported to JSON and committed; provisioned dashboards are managed from those files.

## API

Mutation endpoints require an authenticated session and a valid CSRF token. Fetch token metadata through `GET /api/auth/csrf` and submit the token using `X-CSRF-TOKEN`.

| Method and path | Access | Behavior |
| --- | --- | --- |
| `GET /api/events` | Public | Paginated event discovery; publication visibility depends on role |
| `GET /api/events/{id}` | Public | Non-admins receive `404` for non-published events |
| `POST /api/events` | `ADMIN` | Create a draft |
| `POST /api/events/{id}/publish` | `ADMIN` | Publish an eligible future draft |
| `POST /api/events/{eventId}/reservations` | `CUSTOMER` | Reserve capacity with transactional locking |
| `GET /api/reservations` | `CUSTOMER` | Owner-filtered paginated reservations |
| `GET /api/reservations/{reference}` | `CUSTOMER`, owner | Retrieve a reservation summary |
| `POST /api/reservations/{reference}/cancel` | `CUSTOMER`, owner | Cancel an eligible reservation without double-releasing seats |
| `GET /api/auth/me` | Authenticated | Minimal identity and application roles |
| `GET /api/auth/csrf` | Public | CSRF token metadata |
| `POST /api/auth/logout` | Authenticated | End the local session and initiate Keycloak logout |

The API uses `application/problem+json` for errors: validation failures (`400`), missing authentication (`401`), permission/CSRF failures (`403`), missing or inaccessible resources (`404`), domain conflicts (`409`), and bounded lock contention (`503`, with `Retry-After`).

## Verification and delivery

```bash
# Backend unit and slice tests
./backend/mvnw -f backend/pom.xml test

# Full verification, including Oracle integration and concurrency tests
./backend/mvnw -f backend/pom.xml clean verify

# Frontend tests with coverage
npm --prefix frontend ci
npm --prefix frontend test -- --watch=false --browsers=ChromeHeadless --code-coverage

# Angular production build
npm --prefix frontend run build -- --configuration production
```

Integration tests start a temporary Oracle Free container with test-only credentials. Mocked OIDC registrations and principals exercise application security and ownership without contacting live Keycloak. Real browser authentication and complete-stack checks remain separate verification activities; browser E2E automation is not configured.

The [CI workflow](.github/workflows/ci.yml) runs on pull requests into `develop`, pushes to `develop`, and manual invocation:

1. Verify the backend against Oracle and run frontend tests plus a production build.
2. Retain backend test reports and frontend coverage as workflow artifacts.
3. Build both application images and validate the frontend's Nginx configuration and packaged entry page.
4. On eligible `develop` pushes, reserve one shared date version using `Europe/Madrid`, then publish both images to GHCR.
5. Promote the `develop` aliases after both image jobs succeed, subject to freshness checks.

PR and manual runs do not publish release images. Publishing credentials are supplied through the workflow token; write permissions belong to trusted publishing/versioning jobs. Repository rules require the configured CI checks before merging into `develop`.

Version reservation uses Git tags to avoid daily-counter collisions. Failed or cancelled runs can leave numbering gaps. Publication and alias updates are sequential, not atomic; deployment should select an existing matching image pair rather than infer consistency from a moving alias.

Reported verification includes PR and post-merge pipeline execution, registry-based startup, live authentication and reservation flows, an application-image rollback exercise, and scrape-failure alert activation/recovery. Individual workflow logs and artifacts provide evidence for their specific commits; these checks are not a claim of production deployment or continuous end-to-end coverage.

## Deployment scope

The supplied runtime is a local HTTP environment. It uses Keycloak development mode and development database storage, local hostnames, and non-secure session cookies appropriate to that transport. Public hosting, TLS termination, production identity storage, and a tested operational backup/restore procedure are separate deployment requirements.

The application does not implement payments, temporary seat holds, request idempotency keys, or general event editing/cancellation. Redis, Kafka, Kubernetes, and automated external alert notifications are outside the current scope.

## Further documentation

- [Architecture](docs/architecture.md)
- [Authentication and Keycloak configuration](docs/authentication.md)
- [Event management notes](docs/milestone-1.md)
- [Reservation concurrency and acceptance checks](docs/milestone-2.md)
- [Authorization, ownership, and authentication checks](docs/milestone-3.md)
