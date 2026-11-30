# VenueFlow

VenueFlow is an event booking and venue management application, developed as a portfolio project for learning application infrastructure. The backend is Spring Boot with Oracle, the frontend is Angular, and Keycloak provides authentication through a server-side BFF session.

## Implemented milestones

- **Milestone 1 — Event management:** create events as `DRAFT`, retrieve events, paginate and filter listings by status and `[startsFrom, startsBefore)` date range.
- **Milestone 2 — Publishing and reservations:** publish future draft events; reserve seats with Oracle pessimistic locking (`SELECT ... FOR UPDATE WAIT 5`); report live capacity; and cancel reservations before their event starts.
- **Milestone 3 — Authentication and ownership:** OAuth2 Authorization Code with PKCE through Keycloak, HttpOnly session cookies, CSRF protection, `CUSTOMER` and `ADMIN` authorization, reservation ownership by OIDC issuer plus subject, paginated My reservations, Angular role guards, and RP-initiated logout.
- **Milestone 4 — Container packaging:** multi-stage backend and frontend images, Compose networking, Angular static hosting through Nginx, API/auth proxying, and named persistent Oracle and Keycloak volumes.
- **Milestone 5 — CI and image publishing:** GitHub Actions backend and frontend verification, matrix image builds, daily versioned GHCR images on successful pushes to `develop`, then promotion of both `develop` aliases.

Implemented repository configuration is not the same as a completed deployment. CI publishes dated images and `develop` aliases to GHCR only for successful pushes to `develop`; it does not deploy them. The Compose setups are local development/exercise configurations; the file name `docker-compose-prod.yml` does not establish production readiness. They use HTTP, Keycloak `start-dev` with `dev-file`, localhost URLs, and insecure session cookies.

Deferred work includes request idempotency keys, temporary seat holds or payments, general event editing/cancellation, Redis, Kafka, Kubernetes, Prometheus/Grafana, automated browser E2E tests, and deployment.

Detailed notes: [architecture](docs/architecture.md) · [milestone 1](docs/milestone-1.md) · [milestone 2](docs/milestone-2.md) · [milestone 3](docs/milestone-3.md) · [authentication guide](docs/authentication.md).

## Prerequisites

| Tool | Version / purpose |
| --- | --- |
| Java JDK | 21 or newer; Maven Wrapper uses Maven 3.9.11 from `backend/.mvn/wrapper/maven-wrapper.properties`. |
| Node.js and npm | Angular 20 requires Node 20.19+ or 22.12+; `package-lock.json` is committed and `npm ci` is used. |
| Docker with Compose v2 | Runs Oracle and Keycloak, builds application images, and is required by Oracle Testcontainers integration tests. |
| Chrome/Chromium | Required for frontend Karma tests using `ChromeHeadless`. |

The checked-in Compose images are Oracle Free `gvenzl/oracle-free:23.9-slim-faststart` and Keycloak `26.8.2`. The frontend image builds with Node 22 and serves the Angular output using Nginx 1.28 Alpine. The backend image builds on Eclipse Temurin 21 and runs on its JRE image.

## Environment configuration

Create the ignored local environment file and replace its example values with local credentials. Do not commit `infra/.env` or put real credentials in documentation.

```bash
cp infra/.env.example infra/.env
```

Compose reads this file for `${...}` substitutions when passed using `--env-file`. The local Spring profile separately imports `infra/.env` as properties when Spring starts from the repository root or `backend/`. Environment variables in the launching shell take precedence over imported property values. `application.yml` supplies shared defaults; `application-local.yml` is selected by default and overrides local cookie/profile settings. The container Compose service explicitly sets `SPRING_PROFILES_ACTIVE=docker`; `application-docker.yml` configures forwarded-header handling and the container frontend URL. Compose substitutions are not automatically injected into arbitrary local processes: Spring receives properties from the local profile import or from the process environment. The container backend receives only its explicitly configured environment values.

| Variable | Purpose and consumer | Required/default | Sensitive |
| --- | --- | --- | --- |
| `ORACLE_PASSWORD` | Oracle container bootstrap SYS/SYSTEM password | Required by all Compose files | Yes |
| `APP_USER`, `APP_USER_PASSWORD` | Oracle creates the application schema user; local Spring and container backend connect as this user | User required by Compose; password required for Spring/Compose | Password: yes |
| `ORACLE_PORT`, `ORACLE_PDB` | Local Compose host port and local Spring service name | `1521`, `FREEPDB1` | No |
| `KEYCLOAK_PORT` | Local Keycloak host port in `docker-compose.yml` | `8180` | No |
| `KEYCLOAK_ADMIN_USERNAME`, `KEYCLOAK_ADMIN_PASSWORD` | Keycloak bootstrap admin | Required by Compose | Password: yes |
| `KEYCLOAK_ISSUER_URI` | Local Spring OIDC issuer | `http://localhost:8180/realms/venueflow` | No |
| `KEYCLOAK_CLIENT_ID` | Local Spring OIDC client ID | `venueflow-bff` | No |
| `KEYCLOAK_CLIENT_SECRET` | Spring confidential client secret and Compose realm-import substitution | Required | Yes |
| `SESSION_COOKIE_SECURE` | Spring session cookie `Secure` flag | Local profile: `false`; shared/docker default: `true`; container Compose explicitly sets `false` | No |
| `KEYCLOAK_IMAGE` | Image for Keycloak in containerized Compose | Required by `docker-compose-prod.yml` and `docker-compose-registry.yml`; example pins `quay.io/keycloak/keycloak:26.8.2` | No |
| `KEYCLOAK_REDIRECT_URI` | Container backend OAuth callback | Local profile default is `http://localhost:8080/login/oauth2/code/keycloak`; container Compose sets `http://localhost:8088/login/oauth2/code/keycloak` | No |
| `VENUEFLOW_FRONTEND_URL` | Docker profile post-login and post-logout destination | Docker profile default `http://localhost:8088`; Compose sets that value | No |
| `SPRING_PROFILES_ACTIVE` | Selects Spring profile in container | Compose sets `docker`; local default is `local` | No |

For the confidential `venueflow-bff` client, the secret Spring sends and the secret Keycloak stores must match. The realm JSON uses `${VENUEFLOW_CLIENT_SECRET}`; container Compose supplies both `VENUEFLOW_CLIENT_SECRET` and `KEYCLOAK_CLIENT_SECRET` from the same `KEYCLOAK_CLIENT_SECRET` value because Spring uses the latter name. Local Compose supplies the realm substitution, while Spring imports the same key from `infra/.env`.

The realm import applies when initializing a new Keycloak data volume. Editing the JSON does not update an existing realm automatically. After changing roles or role mappers, log out and sign in again to obtain fresh claims. Reservation ownership is the pair `(issuer, subject)`: changing realms or issuer URLs can make existing reservations unavailable to the new identity. The session cookie is configured `Secure=false` for the checked-in HTTP workflows; HTTPS deployments need secure cookies and correctly configured HTTPS origins.

The local container-build Compose file and registry Compose file share the `venueflow-app` project name and existing named data volumes. They are alternative definitions for the same stack; use one Compose entry point at a time. The registry file uses the already-built `develop` images and contains no build configuration.

## Startup mode A: local development

Oracle and Keycloak run in containers; Spring Boot and Angular run on the developer’s machine.

1. Prepare `infra/.env` as described above. Ensure the local Keycloak admin and client secret values are set.
2. Start the infrastructure from the repository root:

   ```bash
   docker compose --env-file infra/.env -f infra/docker-compose.yml up -d
   docker compose --env-file infra/.env -f infra/docker-compose.yml ps
   ```

   Wait for Oracle to report `healthy` and Keycloak to be running. Oracle is published at `localhost:${ORACLE_PORT:-1521}` (service `FREEPDB1`); Keycloak is at `http://localhost:${KEYCLOAK_PORT:-8180}`.
3. Start Spring in a terminal from the repository root:

   ```bash
   ./backend/mvnw -f backend/pom.xml spring-boot:run
   ```

   The default `local` profile imports `infra/.env`; Oracle uses `localhost:1521` by default. Spring starts on port `8080`.
4. Install and start Angular from another terminal:

   ```bash
   npm --prefix frontend ci
   npm --prefix frontend start
   ```

   Open <http://localhost:4200/events>. The Angular development server proxies `/api`, `/oauth2`, and `/login` to `http://localhost:8080` according to [proxy.conf.json](frontend/proxy.conf.json).

Local OIDC settings are issuer `http://localhost:8180/realms/venueflow`, client ID `venueflow-bff`, callback `http://localhost:8080/login/oauth2/code/keycloak`, and post-logout destination `http://localhost:4200/`. A fresh realm import allows both local and containerized callback and logout URLs. If `venueflow_keycloak_data` already contains an imported realm, add the local callback and post-logout destination to that existing client in the Keycloak Admin Console; editing the import JSON alone does not update it.

Check readiness and troubleshoot from the repository root:

```bash
docker compose --env-file infra/.env -f infra/docker-compose.yml ps
docker compose --env-file infra/.env -f infra/docker-compose.yml logs -f oracle keycloak
curl -fsS http://localhost:8080/api/events
curl -fsS http://localhost:4200/events
```

Restart either application process by stopping it with Ctrl+C and rerunning its start command. Restart infrastructure with `docker compose --env-file infra/.env -f infra/docker-compose.yml restart`. Stop the containers with `docker compose --env-file infra/.env -f infra/docker-compose.yml down`. This preserves the named data volumes. `docker compose ... down -v` deletes the Oracle and Keycloak volumes and their data; it is destructive and is not part of normal shutdown.

## Startup mode B: containerized application

The standalone `infra/docker-compose-prod.yml` builds/starts the frontend Nginx image, backend image, Oracle, and Keycloak. Despite its filename, this is a local HTTP exercise configuration.

1. Prepare `infra/.env`. Set all required values from the environment table, and set `KEYCLOAK_IMAGE=quay.io/keycloak/keycloak:26.8.2` (or another deliberately selected compatible image).
2. Make the Keycloak hostname resolve on the **host where the browser runs**. Add `127.0.0.1 auth.venueflow.test` to the hosts file. On Windows with Docker Desktop/WSL, the browser normally uses the Windows hosts file (`C:\Windows\System32\drivers\etc\hosts`); WSL processes may also need the entry in `/etc/hosts`. The `auth.venueflow.test` Docker network alias lets the backend container reach Keycloak by that name; the host hosts-file entry separately lets the browser reach the published port.
3. Build and start from the repository root:

   ```bash
   docker compose --env-file infra/.env -f infra/docker-compose-prod.yml up -d --build
   docker compose --env-file infra/.env -f infra/docker-compose-prod.yml ps
   ```

   Open <http://localhost:8088/events>. Nginx publishes host port `8088` to container port `80`; Keycloak publishes host port `8181` to container port `8181`. The backend and Oracle ports are not published to the host: services reach them as `backend:8080` and `oracle:1521` on the Compose network. Keycloak is reachable from the browser at `http://auth.venueflow.test:8181`.

Container OIDC settings are issuer `http://auth.venueflow.test:8181/realms/venueflow`, client ID `venueflow-bff`, callback `http://localhost:8088/login/oauth2/code/keycloak`, and post-logout destination `http://localhost:8088/`. The realm JSON already specifies the container callback and logout destination.

Inspect readiness and logs, and check the UI/API through Nginx:

```bash
docker compose --env-file infra/.env -f infra/docker-compose-prod.yml ps
docker compose --env-file infra/.env -f infra/docker-compose-prod.yml logs -f
curl -fsS http://localhost:8088/events
curl -fsS http://localhost:8088/api/events
```

Rebuild/restart with `docker compose --env-file infra/.env -f infra/docker-compose-prod.yml up -d --build`. Stop with `docker compose --env-file infra/.env -f infra/docker-compose-prod.yml down`; named volumes remain. Adding `-v` to `down` deletes the Oracle and Keycloak data volumes.

### Use registry images

The standalone registry entry point is `infra/docker-compose-registry.yml`. It pulls the published `develop` images and does not build them. Prepare `infra/.env` with the required database and Keycloak values, including `KEYCLOAK_IMAGE`; resolve `auth.venueflow.test` on the browser host as described above. If the GHCR packages are private, authenticate Docker to GHCR before pulling.

Validate the Compose model without displaying its resolved configuration, then start the stack:

```bash
docker compose --env-file infra/.env -f infra/docker-compose-registry.yml config --quiet
docker compose --env-file infra/.env -f infra/docker-compose-registry.yml up -d --pull always --no-build
docker compose --env-file infra/.env -f infra/docker-compose-registry.yml ps
```

The UI is at <http://localhost:8088/events>. Check logs with `docker compose --env-file infra/.env -f infra/docker-compose-registry.yml logs -f`; stop with `docker compose --env-file infra/.env -f infra/docker-compose-registry.yml down`. Stopping preserves the shared named volumes.

## Networking and Nginx

`localhost` inside a container refers to that container. Compose services communicate using service names, including `oracle:1521` and `backend:8080`. A published port maps a host port to a container port: here `localhost:8088` maps to Nginx port `80`, and Keycloak’s host port `8181` maps to its container port `8181`. Oracle has no host port in the containerized mode.

Nginx serves the built Angular static files. Angular executes in the user’s browser and sends relative `/api` requests to the same origin. Nginx forwards `/api`, `/oauth2`, and `/login` to Spring at `backend:8080`. It sends the fixed public HTTP host/forwarded headers; the backend `docker` profile uses Spring framework forwarded-header strategy. Nginx falls back to `index.html` for application routes, supporting direct navigation and page refreshes. Browser OIDC navigation goes to Keycloak itself; the Docker hostname alias and host mapping make that issuer address reachable from both the backend and browser.

## API access summary

State-changing requests require an authenticated session and valid CSRF token (`X-CSRF-TOKEN` from `GET /api/auth/csrf`). Reservation references to do not grant access by themselves; reservation reads and cancellation are checked against the authenticated owner’s issuer and subject.

| Method and path | Access | Behavior |
| --- | --- | --- |
| `GET /api/events`, `GET /api/events/{id}` | Public | Anonymous and customers see published events; admins can see other statuses. Non-admins receive `404` for non-published event details. |
| `POST /api/events` | `ADMIN` | Creates a draft event. |
| `POST /api/events/{id}/publish` | `ADMIN` | Publishes a future draft event. |
| `POST /api/events/{eventId}/reservations` | `CUSTOMER` | Reserves seats under an Oracle row lock; owner comes from OIDC identity. |
| `GET /api/reservations` | `CUSTOMER` | Paginated summaries for the authenticated owner. |
| `GET /api/reservations/{reference}` | `CUSTOMER`, owner only | Returns a summary without customer PII; missing, unowned, and legacy rows return `404`. |
| `POST /api/reservations/{reference}/cancel` | `CUSTOMER`, owner only | Idempotent before the event starts; unowned/missing rows return `404`. |
| `GET /api/auth/me` | Authenticated | Minimal identity and roles; anonymous requests receive JSON `401`. |
| `GET /api/auth/csrf` | Public | Returns CSRF token metadata. |
| `POST /api/auth/logout` | Authenticated | Invalidates the local session and starts Keycloak RP-initiated logout. |

Business guarantees include Oracle transaction locking for capacity, redaction of customer PII from relevant log string representations, and ownership checks on reservation access. Idempotency keys, payment processing, temporary holds, and general event editing/cancellation are not implemented. The API has no browser E2E suite in the repository.

## Tests and local verification commands

Run commands from the repository root. The backend Surefire suite (`*Test`) covers unit and Spring MVC/JPA slices without the Oracle integration suite. Failsafe discovers `*IT`; `verify` runs Oracle integration and concurrency tests.

```bash
# Backend unit and slice tests
./backend/mvnw -f backend/pom.xml test

# Full backend verification, including Oracle integration/concurrency tests
./backend/mvnw -f backend/pom.xml verify

# Frontend unit tests
npm --prefix frontend test -- --watch=false --browsers=ChromeHeadless

# Angular production build
npm --prefix frontend run build -- --configuration production

# Build the application images locally (backend and frontend)
docker build -t venueflow-backend:local ./backend
docker build -t venueflow-frontend:local ./frontend
```

The integration-test base starts a temporary Oracle Free Testcontainer with test-only database credentials; Testcontainers stops it at JVM exit. Integration tests import an in-memory mocked OIDC client registration, so they exercise application security behavior without contacting a live Keycloak server. They do not prove live login/logout against Keycloak. No E2E/browser authentication tests are configured.

## GitHub Actions CI

The workflow is [`.github/workflows/ci.yml`](.github/workflows/ci.yml). It runs on pushes to `develop`, pull requests targeting `develop`, and manual `workflow_dispatch`. Backend, frontend, version allocation, and image builds use `ubuntu-24.04`; publishing uses a separate serialized promotion job. Obsolete runs on other refs can be canceled; `develop` runs are allowed to finish so cancellation cannot interrupt alias promotion. GitHub may replace an older pending run in the same concurrency group with the newest pending run.

- **Backend:** required check name `Backend tests and Oracle integration`; Temurin Java 21 and Maven cache keyed from the POM and Wrapper configuration. Runs Maven Wrapper `clean verify`, including Surefire tests and Failsafe Oracle Testcontainers tests. Surefire and Failsafe XML/text reports are uploaded from `backend/target/{surefire,failsafe}-reports/`.
- **Frontend:** required check name `Frontend tests and production build`; Node 22 with npm cache keyed from `frontend/package-lock.json`. Runs `npm ci`, ChromeHeadless without watch mode (with coverage), and the Angular production build. `frontend/coverage/` is uploaded as an artifact.
- **Image builds:** required check names `Build backend image` and `Build frontend image`; both wait for the backend and frontend verification jobs. PR and manual runs build without publishing or allocating release tags. A successful push to `develop` reserves one shared `YYYYMMDD.n` version using the workflow creation date in `Europe/Madrid`, then builds and publishes both component images with that version. Version reservation uses Git tags and retries collisions; reruns for the same commit reuse its reservation.
- **Alias promotion:** after both dated image pushes succeed, a serialized job checks that its commit is still the `develop` tip before promotion and again immediately before each backend/frontend `:develop` alias update. If it sees a newer commit, it stops. GitHub updates the two tags sequentially, so promotion is not atomic: a failure between updates can temporarily leave aliases on different versions. A partial dated-image push can also leave only one component tag; promotion will not run unless the whole image-build job succeeds.

If a CI job fails, open the run under the repository’s GitHub **Actions** tab and inspect the failing step logs and uploaded reports/coverage artifacts. A feature branch → pull request targeting `develop` → checks → merge is the repository’s collaboration path. GitHub branch protection or ruleset settings cannot be established from repository files; configure these four named checks as required in GitHub if merges must be blocked until they pass. Registry publishing requires the workflow token’s package write permission; no standalone credentials are embedded in source.

## Verification status and known limits

Configuration and command checks are reported with the configuration repair; application tests and container startup are not performed as part of that static validation. The repository establishes CI publishing logic, but does not establish a successful workflow run, live Keycloak verification, deployment, E2E coverage, or production readiness.
