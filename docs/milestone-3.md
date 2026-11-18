# Milestone 3 — Authentication, Authorization, Ownership & My Reservations

## Scope Summary

- **Keycloak BFF Authentication (OAuth2 Authorization Code Flow + PKCE)**:
  - Angular remains a public SPA with no OIDC client library, tokens, or client secrets in the browser.
  - Spring Security (`SecurityConfiguration`) handles `/oauth2/authorization/keycloak` with PKCE (`S256`),
    exchanges authorization codes confidentially (`client_secret_basic`), validates ID tokens, and stores the
    authentication in a server-side HTTP session backed by an `HttpOnly`, `SameSite=Lax` `JSESSIONID` cookie.
  - `application.yml` defaults `SESSION_COOKIE_SECURE` to `true`; `application-local.yml` (active by default
    via `spring.profiles.default: local`) sets `secure: false` for local HTTP development and imports `infra/.env`
    optionally.
- **Role Mapping (`CUSTOMER`, `ADMIN`) & Auth Endpoints**:
  - `SecurityConfiguration#oidcUserService()` reads `application_roles` from ID token / UserInfo (and falls
    back to `realm_access.roles`), accepting only `CUSTOMER` and `ADMIN`.
  - `GET /api/auth/me` returns `{ issuer, subject, username, name, email, roles }` with
    `Cache-Control: no-store` (`401 application/problem+json` when unauthenticated).
  - `GET /api/auth/csrf` returns `{ headerName, parameterName, token }` with `Cache-Control: no-store`.
  - `POST /api/auth/logout` (CSRF-protected) clears the `JSESSIONID` cookie, invalidates the HTTP session,
    and initiates Keycloak RP-Initiated Logout (`OidcClientInitiatedLogoutSuccessHandler`).
- **Reservation Ownership (`003-add-reservation-ownership.xml`)**:
  - `reservations` adds `owner_issuer` (`VARCHAR2(512 CHAR)`), `owner_subject` (`VARCHAR2(255 CHAR)`),
    composite index `idx_res_owner(owner_issuer, owner_subject)`, and check constraint `ck_res_owner_pair`
    enforcing that both columns are either `NULL` (legacy rows) or non-`NULL`.
  - New reservations always record `(owner_issuer, owner_subject)` from the authenticated `OidcUser`
    principal via `CurrentUser.requireIdentity()`. Legacy unowned rows are never retroactively claimed by email.
- **My Reservations (`GET /api/reservations`) & Owner-Only Lookup/Cancellation**:
  - `GET /api/reservations` requires `CUSTOMER` and queries
    `ReservationRepository.findAllByOwnerIssuerAndOwnerSubject(...)` with `@EntityGraph(attributePaths = "event")`
    to avoid N+1 queries while applying ownership filtering in SQL prior to pagination and total counts.
  - Supports bounded page sizes (`1`–`100`, default `20`), deterministic default sorting (`createdAt DESC, id DESC`),
    and allowlisted sort keys (`id`, `createdAt`, `updatedAt`, `status`, `quantity`, `reference`, `startsAt`,
    `eventStartsAt`).
  - Individual lookup (`GET /api/reservations/{reference}`) and cancellation (`POST /api/reservations/{reference}/cancel`)
    filter by `(reference, owner_issuer, owner_subject)` and return `404 Not Found` for other users' or
    unowned legacy reservations. `ADMIN` has no implicit ownership bypass.
- **Angular Route Guards & UI**:
  - Functional `requireRole(role)` guard waits for `/api/auth/me` session resolution, validates return URLs with
    `sanitizeReturnUrl` (preventing open redirects and `/access-denied` loops), and routes unauthenticated,
    forbidden, and session-error states distinctly via `/access-denied`.
  - `MyReservationsPage` (`/reservations`) renders paginated owner reservations, supports inline-confirmed
    cancellation for eligible `CONFIRMED` future reservations with list refresh, and displays loading, empty,
    and recoverable error states.
  - `AuthService` never replays failed reservation `POST` requests after 401 session expiration (`markSessionExpired()`).

## Access Matrix

| Endpoint / Route | Anonymous | `CUSTOMER` | `ADMIN` (only) | `ADMIN` + `CUSTOMER` |
| --- | --- | --- | --- | --- |
| `GET /api/events`, `GET /api/events/{id}` | `PUBLISHED` only (`404` on others) | `PUBLISHED` only (`404` on others) | All statuses & drafts | All statuses & drafts |
| `POST /api/events`, `POST /api/events/{id}/publish` | `401` JSON | `403` JSON | `201` / `200` (with CSRF) | `201` / `200` (with CSRF) |
| `POST /api/events/{id}/reservations` | `401` JSON | `201` (with CSRF) | `403` JSON | `201` (with CSRF) |
| `GET /api/reservations` | `401` JSON | Own rows only (`200`) | `403` JSON | Own rows only (`200`) |
| `GET /api/reservations/{ref}`, `POST .../cancel` | `401` JSON | Own rows `200`; others/legacy `404` | `403` JSON | Own rows `200`; others/legacy `404` |
| `GET /api/auth/me`, `POST /api/auth/logout` | `401` JSON / `403` | `200` / `302` (with CSRF) | `200` / `302` (with CSRF) | `200` / `302` (with CSRF) |
| UI `/events`, `/events/:id` | Browse (`Sign in to book`) | Browse & reserve | Browse & manage/publish | Browse, manage & reserve |
| UI `/events/new` | Guard → `sign-in` | Guard → `role` denied | Allowed | Allowed |
| UI `/reservations`, `/reservations/:ref` | Guard → `sign-in` | Allowed (owner-only data) | Guard → `role` denied | Allowed (owner-only data) |

## Acceptance Checklist

- [x] Confidential Keycloak BFF (`authorization_code` + PKCE `S256`), secrets/tokens kept server-side.
- [x] `HttpOnly`, `SameSite=Lax` session cookie; `secure` configurable (`false` in `local`, `true` default).
- [x] CSRF token endpoint (`Cache-Control: no-store`), Angular CSRF interceptor, and `POST /api/auth/logout` RP-Initiated Logout.
- [x] `GET /api/auth/me` (`Cache-Control: no-store`) and JSON `401` / `403` responses on `/api/**`.
- [x] Liquibase changeset `003-add-reservation-ownership.xml` preserving existing rows and enforcing `ck_res_owner_pair`.
- [x] Owner-filtered paginated `GET /api/reservations` excluding other users and unowned legacy reservations, with `@EntityGraph` preventing N+1 event queries.
- [x] Angular `MyReservationsPage` (`/reservations`), functional `requireRole` guards with validated `returnUrl`, and non-flashing header session resolution.
- [x] Automated tests covering unit, `@WebMvcTest` security/CSRF slices, Oracle Testcontainers concurrency & ownership integration (`MockMvc` + `oidcLogin()`), and Angular Karma specs.

## Known Limitations

1. **Keycloak Integration in Automated Tests**: Automated `*IT` and `@WebMvcTest` suites verify Spring Security filters, OIDC claims/authorities, CSRF, logout redirects, and Oracle persistence using `SecurityMockMvcRequestPostProcessors.oidcLogin()` and an in-memory `ClientRegistrationRepository` rather than spinning up a live Keycloak container inside Maven tests.
2. **Manual Live Browser Walkthrough**: Live interactive login/registration against the running Keycloak container and visual browser inspection require an interactive Chrome session.
3. **Request Idempotency & Distributed Sessions**: Deferred to future milestones (`Idempotency-Key` support, Redis sessions, Docker + Nginx HTTPS reverse proxy).
