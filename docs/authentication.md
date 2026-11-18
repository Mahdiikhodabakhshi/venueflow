# VenueFlow authentication and authorization guide

Learning and maintenance reference · Milestone 3 · 17 November 2026

## How to use this guide

This guide explains the Keycloak + Spring Boot Backend for Frontend (BFF) design implemented during milestone 3. It covers configuration, the reasons behind it, request flows, role and ownership checks, frontend integration, testing, and debugging.

**Evidence boundary:** the SecurityConfiguration reproduced in the appendix is the actual source supplied in this conversation. Other implementation details come from supplied snippets and your coding agent’s milestone report. This document is not a fresh audit of your full repository. Where filenames or helper signatures differ locally, the repository is authoritative. Configuration examples are instructional and contain no real credentials.

Use the numbered implementation sections in order. Keep the glossary and troubleshooting tables available when debugging. Suggested repository destination: `docs/authentication.md`.

## 1. Architecture and responsibilities

VenueFlow uses Keycloak for identity and Spring Boot for the application session and business permissions. Angular never receives Keycloak tokens through application API responses.

| Component | Responsibility | Does not do |
| --- | --- | --- |
| Keycloak | Registration, password verification, identity, SSO, realm roles | Decide which VenueFlow reservation a user owns |
| Browser | Navigate through login/logout and send session cookies | Keep the BFF client secret |
| Angular | User state, permitted navigation, CSRF headers, forms | Enforce final authorization or validate passwords |
| Spring Security | OIDC login, session authentication, request authorization, CSRF, logout | Replace business-level ownership checks |
| Application services | Published-event visibility, reservation ownership and business rules | Trust an owner ID from the request body |
| Oracle | Persistent application records and transactional capacity protection | Store Keycloak passwords in application tables |

“Only the backend talks to Keycloak” is not quite correct: the browser visits Keycloak for credential entry and logout. Spring Boot handles the code exchange and keeps its resulting tokens server-side. The credential pages belong to Keycloak and can be themed to match VenueFlow.

The current local addresses are:

| Service | Address |
| --- | --- |
| Angular | `http://localhost:4200` |
| Spring Boot | `http://localhost:8080` |
| Keycloak | `http://localhost:8180` |
| Realm issuer | `http://localhost:8180/realms/venueflow` |
| Registered backend callback | `http://localhost:8080/login/oauth2/code/keycloak` |
| Post-login/post-logout home | `http://localhost:4200/` |

Ports are significant to origins and redirect allowlists. Cookies are not isolated by port, which helps this localhost setup but is not a production routing strategy. Use `localhost` consistently; do not alternate with `127.0.0.1`.

## 2. Vocabulary: what each security object means

| Term | Meaning in VenueFlow |
| --- | --- |
| Authentication | Establishing which Keycloak user signed in |
| Authorization | Deciding what that user can do |
| Realm | Keycloak’s isolated identity/configuration space: `venueflow` |
| Client | An application registered with Keycloak: `venueflow-bff` |
| Confidential client | A client whose server can keep a secret |
| Issuer | Exact identifier of the trusted identity provider/realm |
| Subject (`sub`) | Stable user identifier within that issuer |
| Authorization code | Short-lived login result exchanged server-to-server |
| ID token | Signed information about the authentication and identity |
| Access token | Credential for calling a protected resource; not Angular’s session cookie |
| Refresh token | Credential used, when supported/configured, to obtain new tokens; possession does not make refresh automatic |
| Session cookie | Opaque session identifier, normally `JSESSIONID`, used by the browser |
| CSRF token | Separate proof required for session-authenticated mutations |
| Authority | Spring Security permission string, such as `ROLE_CUSTOMER` |

OAuth 2.0 supplies the authorization-code protocol; OpenID Connect adds identity semantics, including the ID token. Requesting `openid` makes this an OIDC login.

## 3. Login: follow one request end to end

```mermaid
sequenceDiagram
    participant U as Browser / Angular
    participant B as Spring Boot BFF
    participant K as Keycloak
    U->>B: Navigate to /oauth2/authorization/keycloak
    B->>B: Save state, nonce, PKCE verifier in session
    B-->>U: Redirect to authorization endpoint
    U->>K: Authorization request with PKCE challenge
    K-->>U: Login or registration page
    U->>K: Submit credentials
    K-->>U: Redirect to backend callback with code and state
    U->>B: GET /login/oauth2/code/keycloak
    B->>K: Exchange code, verifier and client credentials
    K-->>B: Tokens
    B->>B: Validate OIDC result and establish session
    B-->>U: Redirect to Angular home
    U->>B: GET /api/auth/me with session cookie
    B-->>U: Minimal user details and application roles
```

Spring’s login components handle the protocol; do not implement a custom callback controller. The callback path and registration ID must match configuration. [S1]

### Why PKCE S256 exists

Spring creates a random per-login verifier and sends its SHA-256-derived challenge in the initial request. The token exchange includes the verifier. Keycloak verifies that it corresponds to the original challenge, so an intercepted code alone is insufficient. The client secret identifies the backend client; PKCE binds a particular authorization request to its code exchange. They have distinct purposes.

`state` correlates the callback to the browser’s initiated login. The OIDC `nonce` binds the returned ID token to the authentication request. Let Spring generate and verify them; never hard-code them or log them for routine diagnostics.

## 4. Keycloak: setup and reasons

### 4.1 Realm and user defaults

Create/use realm `venueflow`, not `master`, for application users. The Keycloak bootstrap administrator manages identity infrastructure; a VenueFlow user with `ADMIN` manages application events. These are different permissions.

| Realm setting | Local milestone choice | Reason |
| --- | --- | --- |
| Registration | Enabled | Customers can create accounts |
| Login with email | Enabled | Convenient sign-in identifier |
| Duplicate emails | Disabled | Avoid ambiguous email-based account UX |
| Default application role | `CUSTOMER` | New accounts receive the least application privilege |
| `ADMIN` | Assigned deliberately | Registration must not grant administration |
| Email verification/recovery | Only enable after SMTP is configured and tested | Avoid claiming undeliverable email flows work |

Add `CUSTOMER` as an associated role of `default-roles-venueflow`. The default composite remains on users; `CUSTOMER` is inherited. Uncheck “Hide inherited roles” when inspecting a user. Keep `ADMIN` outside the default composite. Assign both roles to administrators who also need booking capabilities.

### 4.2 Client settings

| Setting | Value | Reason |
| --- | --- | --- |
| Client ID | `venueflow-bff` | Identifies Spring Boot at Keycloak |
| Protocol | OpenID Connect | Authentication protocol |
| Client authentication | On | Backend authenticates using its client secret |
| Standard flow | On | Enables authorization-code login |
| PKCE method | `S256` | Requires the per-login proof |
| Direct Access Grants | Off | Backend must not collect user passwords for a password grant |
| Implicit flow | Off | Tokens should not be delivered in an implicit browser response |
| Service accounts | Off | This login client does not need client-credentials automation |
| Authorization Services toggle | Off | Business permissions are implemented in VenueFlow |
| Valid redirect URI | Exact backend callback above | Prevents codes being redirected elsewhere |
| Valid post-logout URI | Exact Angular home above | Restricts final logout navigation |
| Web origins | Empty for this BFF pattern | Angular is not calling Keycloak token APIs |

The actual Keycloak label can vary: recent consoles put “PKCE method” under Settings → Capability config. Do not look only for the older long label in Advanced. [S2]

### 4.3 Application role claim

In the client’s dedicated scope, configure a **User Realm Role** mapper:

| Mapper property | Value |
| --- | --- |
| Name | `venueflow-application-roles` or the existing equivalent |
| Claim | `application_roles` |
| Multivalued | On |
| JSON type | String |
| Role prefix | Empty |
| Add to ID token | On |
| Add to UserInfo | Supported by current role extraction; optional if ID token is sufficient |
| Add to access token | Optional; the milestone report says it is enabled |

An example claim is `"application_roles": ["CUSTOMER"]`. The actual security code reads the claim from both ID token and UserInfo, with a fallback for `realm_access.roles`, then allowlists enum values. Do not add `ROLE_` to Keycloak roles. Spring adds that prefix.

### 4.4 Container and realm import

Current reported file layout:

```text
infra/
  docker-compose.yml
  .env
  .env.example
  keycloak/
    venueflow-realm.json
```

Relevant Compose configuration, to merge with existing services:

```yaml
keycloak:
  image: quay.io/keycloak/keycloak:26.8.2
  command: ["start-dev", "--import-realm"]
  ports:
    - "127.0.0.1:${KEYCLOAK_PORT:-8180}:8080"
  environment:
    KC_BOOTSTRAP_ADMIN_USERNAME: ${KEYCLOAK_ADMIN_USERNAME:?Required}
    KC_BOOTSTRAP_ADMIN_PASSWORD: ${KEYCLOAK_ADMIN_PASSWORD:?Required}
    KC_DB: dev-file
    KC_HOSTNAME: http://localhost:${KEYCLOAK_PORT:-8180}
    VENUEFLOW_CLIENT_SECRET: ${KEYCLOAK_CLIENT_SECRET:?Required}
  volumes:
    - keycloak_data:/opt/keycloak/data
    - ./keycloak:/opt/keycloak/data/import:ro
```

The top-level Compose volumes must also declare `keycloak_data`. The embedded `dev-file` database and `start-dev` are local learning choices, not the deployment database design.

In the realm JSON, the BFF client uses the literal placeholder:

```json
"secret": "${VENUEFLOW_CLIENT_SECRET}"
```

Keycloak resolves that placeholder from its container environment. Compose provides the variable; Spring independently loads its own client-secret setting.

Startup import reads the mounted JSON when the realm does not already exist. **It does not reconcile changes into an existing realm.** Changing JSON, environment variables, or the container does not automatically change a persisted client secret or existing role mapper. Update the live realm explicitly and maintain the JSON baseline for fresh installations. Do not delete volumes to apply a routine configuration change. [S3]

## 5. Spring configuration and profile behavior

In `backend/pom.xml`, OAuth2 Login uses `spring-boot-starter-oauth2-client`. The milestone report also lists explicit `spring-boot-starter-security` and test-scoped `spring-security-test`. Keep versions managed by the Spring Boot parent. No legacy Keycloak Spring adapter is required.

Merge this into the existing `spring` block in `application.yml`:

```yaml
spring:
  security:
    oauth2:
      client:
        registration:
          keycloak:
            provider: keycloak
            client-id: ${KEYCLOAK_CLIENT_ID:venueflow-bff}
            client-secret: ${KEYCLOAK_CLIENT_SECRET}
            client-authentication-method: client_secret_basic
            authorization-grant-type: authorization_code
            redirect-uri: "${KEYCLOAK_REDIRECT_URI:http://localhost:8080/login/oauth2/code/keycloak}"
            scope: [openid, profile, email]
        provider:
          keycloak:
            issuer-uri: ${KEYCLOAK_ISSUER_URI:http://localhost:8180/realms/venueflow}

server:
  servlet:
    session:
      timeout: 30m
      cookie:
        http-only: true
        same-site: lax
        secure: ${SESSION_COOKIE_SECURE:true}
```

`keycloak` is Spring’s registration name; `venueflow-bff` is Keycloak’s client ID. They are allowed to differ. The registration name determines the Spring login/callback suffix.

The explicit development callback fixes a problem observed in this project: when login began through Angular’s proxy, `{baseUrl}` produced port 4200 while Keycloak permitted port 8080. The authorization request’s `redirect_uri` must match the live client allowlist exactly. Do not solve this with unrestricted wildcards.

### Local environment import

`application-local.yml`, with process working directory `backend/`:

```yaml
spring:
  config:
    import: "file:../infra/.env[.properties]"

server:
  servlet:
    session:
      cookie:
        secure: false

application:
  frontend-url: http://localhost:4200
```

This guide recommends a required local file import for clear failure. The agent report describes an optional import in the repository; verify the intended policy. The `.properties` hint is supported by Spring’s configuration system, not a full dotenv parser. Use plain `KEY=value` lines shared safely with Compose: no shell `export`, no quotes intended for removal, no command substitution or inline comments. Take care with backslashes and dollar interpolation. Imported values do not become OS environment variables. Existing OS/IDE overrides can still win. [S4]

The prefix `application` above matches the latest supplied security file’s use of an ApplicationConfiguration bean; earlier examples used `app`. **The record annotation and YAML must agree.** A consistent example is:

```java
package com.venueflow.configuration;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "application")
public record ApplicationConfiguration(@NotBlank String frontendUrl) {
}
```

The supplied SecurityConfiguration registers this bean with `@EnableConfigurationProperties`. Alternatively use configuration-properties scanning; avoid unnecessary duplicate registration mechanisms. In deployment, validate that the configured frontend URL is an absolute trusted HTTP(S) URL. Never derive it from an untrusted redirect parameter.

The milestone report changed the default profile to `local`. That is convenient locally but means an unconfigured launch gets local settings. Before packaging, explicitly activate a Docker/deployment profile and keep local imports and insecure cookies scoped to local HTTP. Deployment secrets should come from its environment or mounted secret configuration.

## 6. SecurityConfiguration: understand every section

The supplied full class appears in Appendix A. This section explains its behavior rather than treating the file as unexplained boilerplate.

### Annotations and the filter chain

`@Configuration` declares bean definitions. `@EnableWebSecurity` explicitly enables web security configuration. `@EnableConfigurationProperties(ApplicationConfiguration.class)` binds custom settings. The `SecurityFilterChain` bean controls requests entering this servlet application; controllers do not run before these filters.

`http.build()` creates the configured chain. The method declares `throws Exception` because the configuration APIs can throw checked exceptions. Do not work around compile errors by removing protections.

### Role enum and user service

`APPLICATION_ROLES` comes from `ApplicationRole.values()`. Only recognized application roles become authorities. `delegate.loadUser(request)` lets Spring perform OIDC user loading. The custom service preserves the original authorities and adds `ROLE_CUSTOMER` / `ROLE_ADMIN`, then returns a DefaultOidcUser with `sub` as its principal name.

This design uses the role information already returned by the trusted OIDC provider. It does not decode an arbitrary browser token or accept roles in a request body. Delegating to the supported OIDC user service avoids the unavailable `setOidcUserMapper` method encountered earlier. [S5]

**Session snapshot:** these authorities are established during login. Changing a Keycloak role or mapper does not rebuild an existing Spring session. The actual My reservations 403 in this project was resolved by logout/login after role configuration changed. Immediate revocation is a separate policy requiring session termination or another explicit strategy.

### Authorization request resolver and PKCE

`DefaultOAuth2AuthorizationRequestResolver` handles `/oauth2/authorization/{registrationId}`. Applying `OAuth2AuthorizationRequestCustomizers.withPkce()` adds PKCE to the generated authorization request. Keycloak requiring S256 and Spring sending it are both necessary.

### Ordered endpoint authorization

Request rules are evaluated in order; the first match is used. HTTP method matters. Query parameters such as `page=0&size=10` are not part of these path matchers.

`hasRole("CUSTOMER")` checks `ROLE_CUSTOMER`. Passing `ROLE_CUSTOMER` to hasRole is incorrect for this convention. `/api/reservations/*` does not include the collection `/api/reservations`, so both are listed.

The final `anyRequest().denyAll()` means new endpoints require an explicit decision. Public event GETs being permitted only means they may enter the controller; service queries still enforce published-only visibility.

### OAuth2 login, request cache, errors

`oauth2Login` connects the PKCE resolver and custom OIDC user service. `defaultSuccessUrl(..., true)` always sends successful authentication to the configured frontend home. The Angular return-URL feature restores a validated internal route separately.

`NullRequestCache` avoids an incidental API request becoming the saved post-login destination. API authentication failures use JSON 401 rather than redirecting an Angular HTTP request into HTML login. Access denial uses JSON 403. Controller-level exceptions may instead be handled by GlobalExceptionHandler; that explains why a filter-handler diagnostic log is not guaranteed to run for every 403.

The literal JSON must contain a numeric `401` or `403`: Java text blocks do not interpolate constant names.

### Session and logout behavior

Spring keeps authentication and authorized-client information on the server; the browser receives the session identifier. Default session-fixation protection changes the session ID on authentication. The session timeout is an inactivity setting, distinct from Keycloak token or SSO lifetimes. The current in-memory store is lost on backend restart and is not shared across replicas.

`invalidateHttpSession` ends the local session; `clearAuthentication` clears the security context. CookieClearingLogoutHandler expires the configured cookie at its configured path. Those values must match the actual session cookie. Deleting a cookie by name without the correct path is insufficient.

The OIDC logout handler uses provider discovery and the OIDC authentication to initiate logout at Keycloak. It is not equivalent to only deleting JSESSIONID. The supplied class implements RP-initiated logout, not a complete back-channel or administrative session-revocation strategy. [S6]

**Filter-order nuance:** the supplied `.requestMatchers(POST, "/api/auth/logout").authenticated()` rule does not by itself guarantee that anonymous logout reaches endpoint authorization: LogoutFilter operates earlier. CSRF validation still governs the matching POST. Do not infer anonymous logout behavior solely from that authorization matcher; test the actual filter behavior.

## 7. CSRF: why the session cookie is not enough

A browser can attach cookies automatically. An attacker-controlled site may attempt a state-changing request using the victim’s session. A separate CSRF token proves that the requester could obtain a token through the application’s same-origin interaction. HttpOnly and SameSite are useful protections but do not replace the CSRF design.

The project uses `GET /api/auth/csrf` to return `headerName`, `parameterName`, and `token` with `Cache-Control: no-store`. Reading the token materializes deferred token state. Default session-based token storage and request-handler masking are framework concerns: send the exact endpoint-returned token rather than inventing or decoding one. [S7]

Angular’s custom interceptor obtains this token for relative `/api` mutations and adds the returned header. The CsrfService uses HttpBackend for token retrieval to bypass interceptors and prevent recursion. Its cache is reset when appropriate. Full login/logout navigation reloads the SPA, giving a fresh service instance. A session-expiry error should clear user/token state and ask the user to authenticate; do not automatically replay an uncertain booking POST.

`withNoXsrfProtection()` in Angular disables its built-in cookie-token integration only because a custom interceptor owns the JSON-token approach. It must not be confused with disabling backend CSRF. A GET 403 on My reservations is normally an authorization/routing problem, not a missing CSRF header.

## 8. Ownership, public visibility, and business rules

Roles answer “may this account use reservation functionality?” Ownership answers “is this particular reservation theirs?” Both are required.

New reservation ownership is derived from the server’s authenticated OIDC issuer/subject. Email is contact information and may change; it is not a proof of ownership. No customer-supplied owner ID is trusted.

Legacy records have null owner fields and remain inaccessible to customers. The database pair constraint allows both absent or both present. Services require ownership for every new reservation. A customer’s lookup and cancellation query filters by reference, issuer, and subject, returning 404 for other users’ and unowned records. ADMIN alone has no ownership bypass.

My reservations uses ownership predicates in SQL **before** pagination and counting. Sorting is allowlisted and deterministic, with an ID tie-breaker. Fetching the event with an entity graph avoids N+1 reads for this to-one relationship.

Public/customer event detail returns 404 for non-published events. Public/customer listing adds a mandatory PUBLISHED predicate to the requested filters. Filtering after pagination would leak counts and produce incorrect pages.

Ownership changes must retain the booking protocol: lock parent event, inspect current confirmed capacity/state, perform mutation within the transaction. Cancellation first obtains the event ID without loading the reservation entity, then locks the event, then loads owned reservation state. Do not load stale reservation state before waiting for the lock.

### Intended access matrix

| Operation | Anonymous | CUSTOMER | ADMIN only | Both roles |
| --- | --- | --- | --- | --- |
| Browse events | Published only | Published only | All permitted statuses | All permitted statuses |
| Create/publish event | Denied | Denied | Allowed with CSRF | Allowed with CSRF |
| Create reservation | Denied | Allowed with CSRF/business checks | Denied | Allowed with CSRF/business checks |
| List/read own reservations | Denied | Own records | Denied | Own records |
| Cancel reservation | Denied | Own eligible records + CSRF | Denied | Own eligible records + CSRF |
| Read /auth/me | 401 | Minimal profile | Minimal profile | Minimal profile |

For unsafe requests with missing CSRF, 403 can occur before a later authentication rule would return 401. Tests should distinguish CSRF rejection from role denial.

## 9. Angular responsibilities and navigation

| File / component | Responsibility |
| --- | --- |
| `shared/auth/auth.service.ts` | Typed user signal, session loading, role checks, login and logout initiation |
| `shared/auth/csrf.service.ts` | Obtain/cache CSRF response, clear stale cache |
| `shared/auth/csrf.interceptor.ts` | Attach token to backend mutations only |
| `app.ts` / `app.html` | Initialize session and render role-aware navigation |
| Route guards | Await user state and redirect denied navigation |
| Access-denied page | Distinguish sign-in, insufficient role, and session-check failure |
| My reservations page | Owner-filtered list, pagination, cancellation confirmation |

The development proxy forwards `/api`, `/oauth2`, and (in the agent report) `/login` to localhost:8080. Login is a top-level browser navigation, not an HttpClient request. The explicit callback currently goes directly to 8080; final navigation returns to 4200.

Session initialization needs loading, anonymous, authenticated, and error outcomes. Network failure must not silently become “logged out.” Guards return a router redirect and wait for authentication checks; asynchronous guards are not guaranteed to run sequentially. Backend checks remain authoritative even when controls are hidden. [S8]

The reported sessionStorage return URL contains only a navigation destination, **not tokens**. Sanitize it as an internal route, reject external URLs and authentication/API paths, consume it once, and clear it on logout. Do not automatically submit a partially completed booking after login.

## 10. Logout: full browser flow

```mermaid
sequenceDiagram
    participant U as Browser / Angular
    participant B as Spring Boot BFF
    participant K as Keycloak
    U->>B: GET /api/auth/csrf
    B-->>U: Token and form parameter name
    U->>B: Form POST /api/auth/logout with CSRF
    B->>B: Invalidate session and expire session cookie
    B-->>U: Redirect to provider logout
    U->>K: Navigate to OIDC logout endpoint
    K->>K: End relevant Keycloak SSO session
    K-->>U: Redirect to allowed Angular home
    U->>B: GET /api/auth/me
    B-->>U: 401 JSON
```

Angular creates a hidden HTML form with the returned CSRF parameter and token. Browser navigation follows the provider logout redirects naturally. HttpClient AJAX is unsuitable for this top-level redirect flow. The CSRF token is allowed in a hidden form field; it is not the client secret or a Keycloak token.

If Keycloak is unreachable after local logout, the local session can be gone while the provider session remains. Do not claim both sessions ended merely because the frontend cleared its user signal. Re-login may be silent if provider SSO still exists or an external identity provider automatically authenticates.

## 11. Verification and evidence

Reported automated results before later UI edits: 48 backend unit/slice tests, 14 Oracle integration/concurrency tests, 40 frontend unit tests, and a successful frontend build. Those are historical agent-reported results, not checks re-executed for this guide. Backend OIDC tests used mocked registrations/principals and do not prove live Keycloak protocol integration.

### Required regression checks

- Anonymous published browsing works; draft IDs and filters do not reveal drafts.
- Customer cannot create/publish events, even by direct API call.
- New reservations use the authenticated owner regardless of submitted fields.
- Customer B cannot list, read, or cancel customer A’s reservation.
- Legacy unowned records stay inaccessible.
- Missing/invalid CSRF rejects mutations; valid CSRF enables authorized operations.
- Event capacity remains correct under concurrent bookings/cancellations.
- My reservations totals/pagination contain only owned records.
- Logout invalidates local authentication and initiates the proper provider destination.
- Guards and UI wait for session initialization and handle role/network errors.

### Manual live walkthrough

1. Start Oracle and Keycloak; confirm the live realm matches the intended baseline.
2. Start backend with local profile from backend working directory and Angular via its proxy.
3. Register/login through Keycloak and inspect `/api/auth/me` through Angular’s origin.
4. Verify the session cookie is HttpOnly; no application API response exposes OIDC tokens.
5. Create a reservation and inspect the CSRF header on the POST.
6. Verify My reservations and cancellation; check capacity is restored once.
7. Repeat as a second customer and verify owner isolation.
8. Test ADMIN-only and ADMIN+CUSTOMER accounts separately.
9. Logout, verify `/me` returns 401, then sign in again and verify fresh CSRF works.
10. Test direct protected URLs, refresh, narrow layouts, and expired sessions.

Browser E2E automation is intentionally deferred. Do not record a manual walkthrough as an automated pass.

## 12. Troubleshooting by symptom

| Symptom | Likely explanation | Action |
| --- | --- | --- |
| `Invalid parameter: redirect_uri` | Actual callback differs from client allowlist | Inspect decoded authorization parameter; align exact callback and restart new login |
| `invalid_client` | Secret mismatch, disabled client authentication, or wrong client ID | Verify live client, not only exported JSON; synchronize backend secret |
| Missing PKCE challenge | Resolver not wired or old backend instance | Check configured resolver and start a fresh authorization request |
| Empty roles | Claim mapper missing/not attached, user role missing, or old session | Check ID-token mapper and effective roles, then logout/login |
| `/me` has CUSTOMER but My reservations 403 | Old authorities, matcher/method restriction, or another chain | Fresh login first; verify exact collection matcher and actual authentication authorities |
| GET reservation 403 | Authorization issue | Do not try fixing a GET by adding CSRF |
| POST 403 | Missing/stale CSRF or role denial | Inspect header/form token, session, and matching permission separately |
| 404 for another person’s reference | Expected owner protection | Do not reveal whether it exists |
| Authentication entry/denial log absent | Different handler, controller advice, dispatcher, or stale process | Confirm runtime instance and narrow diagnostic location |
| `.env` not found | Relative path uses process working directory | Run from backend or set IDE working directory |
| Profile ignores edited `.env` | Environment/IDE override or wrong profile | Fresh terminal, inspect overrides without printing secrets |
| ORA-01017 | Stored Oracle credentials differ | Test DB login; changing Compose env does not rotate existing user passwords |
| Realm JSON edits have no effect | Existing persisted realm is skipped | Apply intentional live realm changes; preserve volumes |
| Logout returns to invalid URI | Missing allowed post-logout destination | Match exact Angular home, including slash |
| Login callback loses session | Host/cookie/proxy mismatch | Use same host consistently; inspect cookie path/SameSite/Secure |
| After restart user is anonymous | In-memory BFF sessions were lost | Expected for this milestone |

## 13. Before Docker, Nginx, or public deployment

Do not copy localhost assumptions directly into containers. A backend container’s localhost refers to itself. Keycloak’s public issuer must remain correct for the browser and token validation; internal reachability needs a deliberate DNS/proxy configuration.

Plan public callback/logout URLs, trusted forwarded-header handling, HTTPS, and cookie settings together. Never blindly trust client-supplied forwarding headers. Use a dedicated deployment profile. Replace development Keycloak storage/start mode, externalize secrets, and verify readiness/recovery behavior.

Multiple backend replicas need shared sessions or another explicit session strategy; Redis is deferred. Current role snapshots do not provide immediate entitlement revocation. Email verification/recovery, abuse controls, CSP and deployment headers, request idempotency, and recovery policies need explicit review before public release. These are future work, not claims of current implementation.

## 14. File map and ownership of configuration

| File | Why it exists |
| --- | --- |
| `infra/docker-compose.yml` | Keycloak/Oracle runtime wiring, ports, storage, import mount |
| `infra/.env` | Ignored local values and secrets; never commit |
| `infra/.env.example` | Variable names and safe setup instructions |
| `infra/keycloak/venueflow-realm.json` | Baseline realm for fresh environments |
| `backend/.../application.yml` | Shared datasource/security/session placeholders |
| `backend/.../application-local.yml` | Local imports, HTTP cookie override, frontend URL |
| `com/venueflow/configuration/ApplicationConfiguration.java` | Typed custom frontend configuration |
| `com/venueflow/configuration/SecurityConfiguration.java` | Filter chain, OIDC roles, PKCE, permissions, logout |
| `CurrentUser.java` | Trusted authenticated identity for service operations |
| `AuthController.java` | Minimal current-user API |
| `CsrfController.java` | CSRF bootstrap response |
| Reservation entity/repository/services | Owner persistence and owner-filtered operations |
| New Liquibase ownership changeset | Non-destructive schema evolution |
| `GlobalExceptionHandler.java` | Consistent controller/application errors |
| Angular auth files/routes/pages | Session UX, guards, CSRF transport, owner-facing pages |

## References

Official references support framework behavior; VenueFlow-specific decisions and code are based on the supplied project material.

- [S1: Spring Security OAuth2 Login endpoints](https://docs.spring.io/spring-security/reference/servlet/oauth2/)
- [S2: Keycloak client settings and PKCE](https://www.keycloak.org/docs/latest/server_admin/)
- [S3: Keycloak realm import/export](https://www.keycloak.org/server/importExport)
- [S4: Spring Boot external configuration](https://docs.spring.io/spring-boot/reference/features/external-config.html)
- [S5: Spring Security advanced OIDC login configuration](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/advanced.html)
- [S6: Spring Security OIDC logout](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/logout.html)
- [S7: Spring Security CSRF](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)
- [S8: Angular route guards](https://angular.dev/guide/routing/route-guards)

## Appendix A — supplied SecurityConfiguration

The following is the last complete SecurityConfiguration supplied by you. It is included for study and traceability, not a claim that it matches every later repository edit. ApplicationRole and ApplicationConfiguration are in the same package in this supplied version. See section 6 for explanations and the logout-filter ordering caveat.

```java
package com.venueflow.configuration;

import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(ApplicationConfiguration.class)
public class SecurityConfiguration {

    private static final Set<String> APPLICATION_ROLES = Arrays.stream(ApplicationRole.values())
            .map(ApplicationRole::name)
            .collect(Collectors.toUnmodifiableSet());

    private static final String UNAUTHORIZED_RESPONSE = """
            {
              "type": "about:blank",
              "title": "Unauthorized",
              "status": 401,
              "detail": "Authentication is required."
            }
            """;

    private static final String FORBIDDEN_RESPONSE = """
            {
              "type": "about:blank",
              "title": "Forbidden",
              "status": 403,
              "detail": "Access is denied."
            }
            """;

    @Bean
    OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService() {
        var delegate = new OidcUserService();

        return request -> {
            OidcUser user = delegate.loadUser(request);

            Set<GrantedAuthority> authorities = new HashSet<>(user.getAuthorities());

            extractApplicationRoles(user).stream()
                    .filter(APPLICATION_ROLES::contains)
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .forEach(authorities::add);

            return new DefaultOidcUser(
                    authorities,
                    user.getIdToken(),
                    user.getUserInfo(),
                    "sub"
            );
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ClientRegistrationRepository registrations,
            OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService,
            ApplicationConfiguration applicationConfiguration,
            @Value("${server.servlet.session.cookie.name:JSESSIONID}") String sessionCookieName,
            @Value("${server.servlet.session.cookie.path:/}") String sessionCookiePath
    ) throws Exception {

        var resolver = new DefaultOAuth2AuthorizationRequestResolver(
                registrations,
                "/oauth2/authorization"
        );

        resolver.setAuthorizationRequestCustomizer(
                OAuth2AuthorizationRequestCustomizers.withPkce());

        var oidcLogoutSuccessHandler = new OidcClientInitiatedLogoutSuccessHandler(registrations);
        String frontendUrl = applicationConfiguration.frontendUrl();
        oidcLogoutSuccessHandler.setPostLogoutRedirectUri(
                frontendUrl.endsWith("/") ? frontendUrl : frontendUrl + "/");

        Cookie sessionCookie = new Cookie(sessionCookieName, "");
        sessionCookie.setPath(sessionCookiePath);
        sessionCookie.setMaxAge(0);
        var clearSessionCookie = new CookieClearingLogoutHandler(sessionCookie);

        var apiMatcher = PathPatternRequestMatcher.withDefaults()
                .matcher("/api/**");


        http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                "/oauth2/**",
                                "/login/**",
                                "/error"
                        ).permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/events",
                                "/api/events/*/publish"
                        ).hasRole(ApplicationRole.ADMIN.name())

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/events/*/reservations",
                                "/api/reservations/*/cancel"
                        ).hasRole(ApplicationRole.CUSTOMER.name())

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/reservations",
                                "/api/reservations/*"
                        ).hasRole(ApplicationRole.CUSTOMER.name())

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/events",
                                "/api/events/*"
                        ).permitAll()

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/auth/me"
                        ).authenticated()
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/auth/csrf"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                        .anyRequest().denyAll())
                .oauth2Login(login -> login
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestResolver(resolver))
                        .userInfoEndpoint(userInfo -> userInfo
                                .oidcUserService(oidcUserService))
                        .defaultSuccessUrl(
                                frontendUrl.endsWith("/") ? frontendUrl : frontendUrl + "/",
                                true
                        ))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .addLogoutHandler(clearSessionCookie)
                        .logoutSuccessHandler(oidcLogoutSuccessHandler))
                .requestCache(cache -> cache
                        .requestCache(new NullRequestCache()))
                .exceptionHandling(exceptions -> exceptions
                        .defaultAuthenticationEntryPointFor(
                                (request, response, exception) -> {
                                    response.setStatus(401);
                                    response.setContentType(
                                            "application/problem+json");
                                    response.setCharacterEncoding("UTF-8");
                                    response.getWriter()
                                            .write(UNAUTHORIZED_RESPONSE);
                                },
                                apiMatcher
                        )
                        .accessDeniedHandler(
                                (request, response, exception) -> {
                                    response.setStatus(403);
                                    response.setContentType(
                                            "application/problem+json");
                                    response.setCharacterEncoding("UTF-8");
                                    response.getWriter()
                                            .write(FORBIDDEN_RESPONSE);
                                }));

        // CSRF remains enabled.
        return http.build();
    }

    private static Set<String> extractApplicationRoles(OidcUser user) {
        Set<String> roles = new HashSet<>();
        addClaimRoles(roles, user.getIdToken().getClaimAsStringList("application_roles"));
        addRealmAccessRoles(roles, user.getIdToken().getClaim("realm_access"));
        if (user.getUserInfo() != null) {
            addClaimRoles(roles, user.getUserInfo().getClaimAsStringList("application_roles"));
            addRealmAccessRoles(roles, user.getUserInfo().getClaim("realm_access"));
        }
        return roles;
    }

    private static void addClaimRoles(Set<String> target, List<String> claimRoles) {
        if (claimRoles != null) {
            target.addAll(claimRoles);
        }
    }

    private static void addRealmAccessRoles(Set<String> target, Object realmAccessClaim) {
        if (realmAccessClaim instanceof Map<?, ?> realmAccess) {
            Object rawRoles = realmAccess.get("roles");
            if (rawRoles instanceof Collection<?> collection) {
                for (Object item : collection) {
                    if (item instanceof String role) {
                        target.add(role);
                    }
                }
            }
        }
    }
}
```
