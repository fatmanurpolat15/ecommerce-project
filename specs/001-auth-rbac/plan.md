# Implementation Plan: Foundation, Authentication & Role-Based Access Control (Backend)

**Branch**: `001-auth-rbac` | **Date**: 2026-12-07 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/001-auth-rbac/spec.md`

## Summary

Harden and complete Phase 1 (`001-auth-rbac`) authentication, rotating cookie-backed refresh sessions, authenticated profile retrieval, three-tier RBAC (`Guest`, `CUSTOMER`, `ADMIN`), and safe administrative user deactivation on the Spring Boot e-commerce backend. Existing auth scaffolding (`AuthController`, `AuthService`, `CookieService`, `SecurityConfig`, `JwtAuthenticationFilter`, `JwtUtil`, `CustomUserDetailsService`) is already deployed against Flyway-managed `users` and `refresh_tokens` tables; this plan specifies the exact architecture, security remediations, strict `CUSTOMER` vs `ADMIN` boundaries, password/email normalization parity, admin deactivation safeguards, and automated test coverage required to satisfy both `spec.md` (Session `2026-12-07` clarifications) and Backend Constitution `v1.0.1` with zero new database migrations.

## Technical Context

**Language/Version**: Java 17 (compiled via Apache Maven wrapper `./mvnw`)

**Primary Dependencies**: Spring Boot `4.1.0` (`spring-boot-starter-webmvc`, `spring-boot-starter-security`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `spring-boot-starter-flyway`), `io.jsonwebtoken:jjwt-api/impl/jackson` `0.12.6`, `BCryptPasswordEncoder`, SpringDoc OpenAPI `3.0.3`, Lombok

**Storage**: PostgreSQL 17 (`users` from `V1__init.sql`, `refresh_tokens` from `V12__refresh_tokena.sql`), Hibernate `spring.jpa.hibernate.ddl-auto=validate`, Flyway forward-only migrations (zero new schema migrations required for `001-auth-rbac`)

**Testing**: JUnit 5, `spring-boot-starter-webmvc-test`, `spring-boot-starter-security-test`, `spring-boot-starter-data-jpa-test`, `spring-boot-starter-validation-test` (executed via `./mvnw test`)

**Target Platform**: Linux / macOS JVM backend service behind reverse proxy / Vite dev proxy (`/api` -> `http://localhost:8080`)

**Project Type**: web-service (feature-sliced modular monolith REST API under `/api/v1`)

**Performance Goals**: Stateless JWT verification with single indexed active-user lookup (`users.email` unique index); O(1) SHA-256 refresh token hash lookup (`refresh_tokens.token_hash` unique index); auth endpoints target `<200ms` p95 (dominated by intentional BCrypt work factor on register/login)

**Constraints**: Stateless HTTP sessions (`SessionCreationPolicy.STATELESS`); zero PII, secrets, or tokens in logs or `ErrorResponse`; zero new schema migrations; strict backward-compatibility governance on `/api/v1`; `HttpOnly` + `SameSite=Strict` refresh cookie scoped to `/api/v1/auth` with env-driven `Secure` flag

**Scale/Scope**: Phase 1 authentication and authorization foundation governing 8 domain controllers (`auth`, `user/addresses`, `cart`, `order`, `category`, `product`, `stock`, `transaction/admin`) and 2 core tables (`users`, `refresh_tokens`)

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

Evaluated against Backend Constitution `v1.0.1` (`.specify/memory/constitution.md`):

| Principle | Current Baseline Status | Required Phase 1 Remediation / Verification | Post-Design Gate |
|-----------|-------------------------|---------------------------------------------|------------------|
| **I. Layered Modular Architecture & DTO-Only Controller Boundary** | **Partial (Deviation)** — `AuthController` injects `UserRepository` directly in `GET /api/v1/auth/me`. (`OrderController` and `AddressController` also inject `UserRepository`, and `OrderController#updateOrderStatus` omits `@Valid`.) | Remove `UserRepository` from `AuthController`; delegate `/me` to `AuthService.getCurrentUser(String email)` returning `UserResponse`. Add `@Valid` to `OrderController#updateOrderStatus`. Track `OrderController`/`AddressController` `UserRepository` extraction if touched, or isolate cleanly in service helpers. | **PASS** (after remediation) |
| **II. Exact Monetary Precision** | **N/A for Auth** — No monetary fields exist in `auth` or `user` identity flows. | Verify no floating-point types introduced. | **PASS** |
| **III. Transactional Integrity, Concurrency Safety & Idempotency** | **Compliant (with guard additions)** — `login`, `refresh` (`noRollbackFor = InvalidCredentialsException.class`), `logout`, and `deleteUser` are `@Transactional`. | Keep `deleteUser` atomic (self-check + last-active-admin check + revoke all active refresh tokens + `user.setDeleted(true)`). Keep `refresh` atomic with `noRollbackFor` so expired or deleted-user token revocation persists. | **PASS** |
| **IV. Zero PII, Secret & Token Exposure in Logs and Errors** | **Partial (Deviation)** — `CustomUserDetailsService` includes raw email in `UsernameNotFoundException("User not found: " + email)`; `application.properties` hardcodes local `jwt.secret`, `app.refresh-cookie-secure=false`, and `spring.jpa.show-sql=true`. | Remove email from `CustomUserDetailsService` exception message (`"User not found"`). Ensure `JwtAuthenticationFilter`, `RestAuthenticationEntryPoint`, `RestAccessDeniedHandler`, and `GlobalExceptionHandler` never log tokens, passwords, or emails. Externalize `jwt.secret`, `app.refresh-cookie-secure`, and `app.cors.allowed-origins` via env placeholders with local defaults. | **PASS** (after remediation) |
| **V. Explicit REST API Contracts & Standardized Errors** | **Partial (Defects)** — `SecurityConfig` lacks custom `AuthenticationEntryPoint` (`401`) and `AccessDeniedHandler` (`403`); `JwtAuthenticationFilter` leaks `ExpiredJwtException`/`JwtException`/`UsernameNotFoundException` as `500`; `OrderController`/`AddressController` lack `CUSTOMER` role restrictions; `AuthController#deleteUser` currently maps `/{id}` instead of `/users/{id}`. | Install custom `401`/`403` JSON handlers, catch JWT & user-not-found exceptions in filter, enforce strict `CUSTOMER` vs `ADMIN` RBAC across `CartController`/`OrderController`/`AddressController`, document exact `contracts/rest-api.md` including the `DELETE /api/v1/auth/users/{id}` alignment delta, and keep SpringDoc OpenAPI `bearerAuth` accurate. | **PASS** (after remediation) |
| **VI. Mandatory Automated Testing for Critical Business Rules** | **Gap** — No automated tests exist yet for `auth` service, controller, JWT filter, refresh rotation/revocation, or RBAC enforcement (only `CartServiceTest`, `CartControllerTest`, `StockServiceTest`, `GlobalExceptionHandlerTest`). | Add unit and `@WebMvcTest`/Spring Security test suites covering registration validation/normalization, login, refresh rotation & replay rejection, deleted-user rejection, logout idempotency, `/me`, `401`/`403` error envelopes, admin deactivation guards, and `CUSTOMER` vs `ADMIN` RBAC matrix. | **PASS** (after remediation) |
| **Technology Stack & Persistence Constraints** | **Compliant** — Uses Java 17, Spring Boot `4.1.0`, Flyway, PostgreSQL 17, `ddl-auto=validate`, `jjwt 0.12.6`, `BCryptPasswordEncoder`. Zero new third-party dependencies or migrations required. | Keep `V1__init.sql` and `V12__refresh_tokena.sql` untouched; enforce `deleted = false` on all active user lookups. | **PASS** |

## Project Structure

### Documentation (this feature)

```text
specs/001-auth-rbac/
├── spec.md              # Approved feature specification (with Session 2026-12-07 clarifications)
├── plan.md              # This file (/speckit-plan output)
├── data-model.md        # Exact users & refresh_tokens schema, invariants, and state transitions
├── contracts/
│   └── rest-api.md      # Complete Phase 1 REST API contract & cross-domain RBAC matrix
└── tasks.md             # Phase 2 implementation checklist (/speckit-tasks output - not created here)
```

### Source Code (repository root)

```text
src/
├── main/
│   ├── java/com/fatmanur/ecommerce/
│   │   ├── auth/
│   │   │   ├── controller/
│   │   │   │   └── AuthController.java                   # /api/v1/auth endpoints (remove UserRepository, align deleteUser)
│   │   │   ├── dto/
│   │   │   │   ├── AuthSession.java                      # Internal service-to-controller session record
│   │   │   │   ├── ErrorResponse.java                    # Standardized (status, message, timestamp) envelope
│   │   │   │   ├── LoginRequest.java                     # Trim+lowercase email normalization + Bean Validation
│   │   │   │   ├── LoginResponse.java                    # Public login response DTO
│   │   │   │   ├── RefreshResponse.java                  # Public refresh response DTO
│   │   │   │   ├── RegisterRequest.java                  # Email normalization + 6–72 complexity password rules
│   │   │   │   └── UserResponse.java                     # Public /auth/me response DTO
│   │   │   ├── entity/
│   │   │   │   └── RefreshToken.java                     # JPA entity for refresh_tokens
│   │   │   ├── exception/
│   │   │   │   ├── AdminDeactivationNotAllowedException.java  # NEW: 409 for self / last-admin deactivation
│   │   │   │   ├── EmailAlreadyExistsException.java      # 409 Conflict
│   │   │   │   ├── InvalidCredentialsException.java      # 401 Unauthorized
│   │   │   │   └── UserNotFoundException.java            # 404 Not Found
│   │   │   ├── repository/
│   │   │   │   └── RefreshTokenRepository.java           # Active token lookup by hash / userId
│   │   │   ├── security/
│   │   │   │   ├── CustomUserDetailsService.java         # Active user loader (remove PII from exception)
│   │   │   │   ├── JwtAuthenticationFilter.java          # Safe catch for JwtException & UsernameNotFoundException
│   │   │   │   ├── JwtUtil.java                          # HS256 JWT generation & parsing (jjwt 0.12.6)
│   │   │   │   ├── RestAccessDeniedHandler.java          # NEW: 403 JSON ErrorResponse handler
│   │   │   │   ├── RestAuthenticationEntryPoint.java     # NEW: 401 JSON ErrorResponse handler
│   │   │   │   └── SecurityConfig.java                   # Stateless chain, CORS, exceptionHandling, URL rules
│   │   │   └── service/
│   │   │       ├── AuthService.java                      # Register, login, refresh, logout, getCurrentUser, deleteUser
│   │   │       └── CookieService.java                    # HttpOnly + SameSite=Strict refresh cookie builder
│   │   ├── cart/controller/CartController.java           # Already @PreAuthorize("hasRole('CUSTOMER')")
│   │   ├── category/controller/CategoryController.java   # Public GET, ADMIN POST/PUT/DELETE
│   │   ├── config/OpenApiConfig.java                     # SpringDoc OpenAPI + JWT bearerAuth
│   │   ├── handler/GlobalExceptionHandler.java           # Add AdminDeactivationNotAllowedException -> 409
│   │   ├── order/controller/OrderController.java         # Add CUSTOMER guard on customer endpoints + @Valid on status
│   │   ├── product/controller/ProductController.java     # Public GET, ADMIN POST/PUT/DELETE/PATCH
│   │   ├── stock/controller/StockController.java         # Public GET, ADMIN PUT
│   │   ├── transaction/controller/AdminController.java   # ADMIN-only /api/v1/admin/**
│   │   └── user/
│   │       ├── controller/AddressController.java         # Add class-level @PreAuthorize("hasRole('CUSTOMER')")
│   │       ├── entity/User.java                          # JPA entity for users
│   │       ├── enums/Role.java                           # CUSTOMER, ADMIN
│   │       └── repository/UserRepository.java            # Add countByRoleAndDeletedFalse(Role)
│   └── resources/
│       ├── application.properties                        # Env-driven jwt.secret, refresh-cookie-secure, CORS origins
│       └── db/migration/
│           ├── V1__init.sql                              # Existing users table (immutable)
│           └── V12__refresh_tokena.sql                   # Existing refresh_tokens table (immutable)
└── test/
    └── java/com/fatmanur/ecommerce/
        ├── auth/
        │   ├── controller/AuthControllerTest.java        # NEW: WebMvc + Security contract tests
        │   ├── security/JwtAuthenticationFilterTest.java # NEW: Expired/corrupt/deleted-user 401 tests
        │   ├── security/RbacAuthorizationTest.java       # NEW: Guest vs CUSTOMER vs ADMIN matrix tests
        │   └── service/AuthServiceTest.java              # NEW: Normalization, rotation, deactivation guard tests
        └── handler/GlobalExceptionHandlerTest.java       # Extend for AdminDeactivationNotAllowedException (409)
```

**Structure Decision**: Preserve the existing feature-sliced modular monolith layout (`com.fatmanur.ecommerce.<domain>`) mandated by Constitution Principle I. All new security handlers (`RestAuthenticationEntryPoint`, `RestAccessDeniedHandler`) and domain exceptions (`AdminDeactivationNotAllowedException`) live inside `com.fatmanur.ecommerce.auth`, with targeted RBAC annotation updates in `OrderController` and `AddressController`.

## Architecture & Auth/RBAC Flow

```mermaid
sequenceDiagram
    participant C as Client (SPA)
    participant F as JwtAuthenticationFilter
    participant S as SecurityConfig (EntryPoint / AccessDenied)
    participant A as AuthController / AuthService
    participant DB as PostgreSQL (users, refresh_tokens)

    Note over C,DB: 1. Sign-In & Session Establishment
    C->>A: POST /api/v1/auth/login {email, password}
    A->>DB: findByEmailAndDeletedFalse(normalize(email))
    A->>A: BCrypt verify + generate 15m JWT + 64B SecureRandom refresh token
    A->>DB: INSERT refresh_tokens (SHA-256 hash, expires_at = +30d, revoked = false)
    A-->>C: 200 OK LoginResponse + Set-Cookie: refreshToken (HttpOnly, SameSite=Strict, Path=/api/v1/auth)

    Note over C,DB: 2. Protected Request with Expired / Invalid Access Token
    C->>F: GET /api/v1/auth/me (Authorization: Bearer <expired_jwt>)
    F->>F: Catch ExpiredJwtException / JwtException / UsernameNotFoundException -> clear SecurityContext
    F->>S: Unauthenticated request reaches FilterSecurityInterceptor
    S-->>C: 401 Unauthorized ErrorResponse JSON (never 500 or 403)

    Note over C,DB: 3. Single-Use Rotating Refresh
    C->>A: POST /api/v1/auth/refresh (Cookie: refreshToken)
    A->>DB: findByTokenHashAndRevokedFalse(SHA-256)
    alt Missing / Unknown / Revoked / Expired / User Deleted
        A->>DB: Mark revoked=true (if expired or user deleted; commits via noRollbackFor)
        A-->>C: 401 Unauthorized ErrorResponse JSON
    else Active Token & Active User
        A->>DB: Revoke old token + INSERT new hashed refresh token
        A-->>C: 200 OK RefreshResponse {token} + rotated Set-Cookie: refreshToken
    end
```

### Three-Tier Authorization Model
1. **Public (`permitAll`)**: `/api/v1/auth/register`, `/api/v1/auth/login`, `/api/v1/auth/refresh`, `/api/v1/auth/logout`; public catalog reads (`GET /api/v1/categories/**`, `GET /api/v1/products/**`, `GET /api/v1/stocks/**`); Swagger/OpenAPI docs (`/swagger-ui/**`, `/v3/api-docs/**`, `/swagger-ui.html`).
2. **Authenticated (Any Active Role: `CUSTOMER` or `ADMIN`)**: `GET /api/v1/auth/me`.
3. **Strict `CUSTOMER`-Only (`@PreAuthorize("hasRole('CUSTOMER')")`)**: All endpoints under `CartController` (`/api/v1/cart/**`), all personal order endpoints under `OrderController` (`POST /checkout`, `GET /`, `GET /{orderId}`, `PATCH /{orderId}/cancel`, `POST /{orderId}/retry-payment`), and all endpoints under `AddressController` (`/api/v1/addresses/**`). `ADMIN` callers receive `403 Forbidden`.
4. **Strict `ADMIN`-Only (`hasRole('ADMIN')`)**: `/api/v1/admin/**`, `GET /api/v1/transactions/**`, `PATCH /api/v1/orders/{orderId}/status`, `GET /api/v1/auth/admin/dashboard`, `DELETE /api/v1/auth/users/{id}`, and all catalog/inventory mutations (`POST`/`PUT`/`DELETE`/`PATCH` on categories, products, and stocks). `CUSTOMER` callers receive `403 Forbidden`.

## Remediation Design

### 1. Custom `AuthenticationEntryPoint` (`401`) & `AccessDeniedHandler` (`403`)
- **Defect**: `SecurityConfig` currently configures no `.exceptionHandling(...)`. Unauthenticated requests hit Spring Security's default `Http403ForbiddenEntryPoint`, returning `403` with an empty body—breaking Client `axiosInstance.ts` silent refresh (which triggers strictly on HTTP `401`) and violating `FR-014` / `FR-022`.
- **Design**:
  - Add `RestAuthenticationEntryPoint implements AuthenticationEntryPoint` in `com.fatmanur.ecommerce.auth.security` writing HTTP `401`, `Content-Type: application/json`, and serialized `ErrorResponse(401, "Authentication required", LocalDateTime.now())` via injected `ObjectMapper` (or Spring Jackson `JsonMapper`).
  - Add `RestAccessDeniedHandler implements AccessDeniedHandler` in `com.fatmanur.ecommerce.auth.security` writing HTTP `403`, `Content-Type: application/json`, and serialized `ErrorResponse(403, "Access denied", LocalDateTime.now())` for filter-level authorization denials (complementing `GlobalExceptionHandler#handleAccessDenied` for method-level `@PreAuthorize` denials).
  - Register both in `SecurityConfig.securityFilterChain`:
    `.exceptionHandling(ex -> ex.authenticationEntryPoint(restAuthenticationEntryPoint).accessDeniedHandler(restAccessDeniedHandler))`.

### 2. Safe Exception Handling in `JwtAuthenticationFilter` & `JwtUtil`
- **Defect**: `JwtUtil.isTokenValid(token)` calls `Jwts.parser().verifyWith(key).build().parseSignedClaims(token)`, which throws unchecked `ExpiredJwtException`, `MalformedJwtException`, `SignatureException`, `UnsupportedJwtException`, or `IllegalArgumentException`. Neither `JwtUtil` nor `JwtAuthenticationFilter` catches these, nor does the filter catch `UsernameNotFoundException` when a user is soft-deactivated while holding a non-expired JWT. Those exceptions bypass `AuthenticationEntryPoint` and return `500 Internal Server Error`.
- **Design**:
  - In `JwtAuthenticationFilter.doFilterInternal`: wrap token parsing and `customUserDetailsService.loadUserByUsername(email)` in a `try/catch (JwtException | IllegalArgumentException | UsernameNotFoundException ex)` block that calls `SecurityContextHolder.clearContext()` and continues the filter chain cleanly without logging raw tokens or emails.
  - Also parse claims once per request (`extractEmailIfValid` or `parseClaims`) instead of parsing twice (`isTokenValid` + `extractEmail`), improving clarity and removing redundant cryptographic verification.
  - On protected routes, the cleared security context causes Spring Security to invoke `RestAuthenticationEntryPoint`, returning a deterministic `401 Unauthorized` JSON `ErrorResponse`. On public routes (e.g., `GET /api/v1/products` called with a stale bearer header), the request proceeds cleanly as anonymous.

### 3. Password Complexity & Email Normalization Parity (Decision Q1)
- **Design**:
  - **Email normalization**: Normalize email via `email == null ? null : email.trim().toLowerCase(Locale.ROOT)` inside the compact constructors of `RegisterRequest` and `LoginRequest` (so Jackson deserialization normalizes *before* Jakarta `@Email` validation runs) AND defensively inside `AuthService.register` and `AuthService.login`.
  - **Display name normalization**: Trim `name` in `RegisterRequest` compact constructor so whitespace-only names fail `@NotBlank` and valid names are stored cleanly.
  - **Password complexity on `RegisterRequest`**: Enforce `6–72` characters (`@Size(min = 6, max = 72)`) plus `@Pattern` with Unicode-aware character classes matching Client `src/utils/validators.ts`:
    - At least 1 uppercase letter (`\p{Lu}`)
    - At least 1 digit (`\p{Nd}`)
    - At least 1 special character (`[^\p{L}\p{N}\s]`)
    - Regex: `^(?=.*\p{Lu})(?=.*\p{Nd})(?=.*[^\p{L}\p{N}\s]).{6,72}$` (with clear, non-sensitive validation message).
  - **`LoginRequest`**: Keep `@NotBlank @Email String email` and `@NotBlank String password` (do NOT reject login with complexity regex so legacy or seeded accounts are never locked out; password correctness is checked via BCrypt).

### 4. Strict `CUSTOMER` vs `ADMIN` RBAC Split (Decision Q2)
- **Design**:
  - `CartController`: Already protected at class level with `@PreAuthorize("hasRole('CUSTOMER')")` — retain and verify with tests.
  - `AddressController`: Add class-level `@PreAuthorize("hasRole('CUSTOMER')")` covering all 5 personal address endpoints (`POST`, `GET`, `GET /{addressId}`, `DELETE /{addressId}`, `PUT /{addressId}/default`).
  - `OrderController`:
    - Add `@PreAuthorize("hasRole('CUSTOMER')")` to `checkout`, `getOrders`, `getOrder`, `cancelOrder`, and `retryPayment`.
    - Retain `@PreAuthorize("hasRole('ADMIN')")` on `PATCH /api/v1/orders/{orderId}/status`, and add `@Valid` to `@RequestBody OrderStatusUpdateRequest request` (resolving Backend Constitution `v1.0.1` Legacy Deviation).
  - `SecurityConfig`:
    - Retain `GET /api/v1/transactions/**` -> `hasRole("ADMIN")`, `/api/v1/admin/**` (all methods, not only `GET`, hardened via `.requestMatchers("/api/v1/admin/**").hasRole("ADMIN")`) -> `hasRole("ADMIN")`.
    - Clean up redundant `.requestMatchers(HttpMethod.PATCH, "/api/v1/products/**").authenticated()` (covered by `anyRequest().authenticated()` plus `@PreAuthorize("hasRole('ADMIN')")` on `ProductController#toggleActive`).

### 5. `AuthController` Layering & `DELETE` Endpoint Path Alignment
- **Layering Fix (Constitution Principle I)**: Remove `private final UserRepository userRepository;` from `AuthController`. Add `AuthService.getCurrentUser(String email)` returning `UserResponse` (throwing `InvalidCredentialsException` or `UserNotFoundException`—specifically `InvalidCredentialsException` / `401` if a deactivated user somehow reached `/me`, ensuring `FR-014` consistency).
- **Endpoint Path Delta (`DELETE /api/v1/auth/users/{id}`)**:
  - Current `AuthController` exposes `@DeleteMapping("/{id}")` (`DELETE /api/v1/auth/{id}`).
  - Target Phase 1 contract is `DELETE /api/v1/auth/users/{id}` (self-descriptive resource path avoiding collision with future `/api/v1/auth/*` routes).
  - Because zero frontend callers currently invoke `DELETE /api/v1/auth/{id}`, `tasks.md` will map `@DeleteMapping({"/users/{id}", "/{id}"})` (primary documented contract `/api/v1/auth/users/{id}` in OpenAPI, temporary deprecated alias `/{id}` to strictly honor Constitution Principle V non-breaking `/api/v1` rule) OR migrate cleanly with an explicit migration note. We document `DELETE /api/v1/auth/users/{id}` as canonical and record the alias strategy in `contracts/rest-api.md`.

### 6. `CustomUserDetailsService` PII Sanitization (Constitution Principle IV)
- Change `new UsernameNotFoundException("User not found: " + email)` to `new UsernameNotFoundException("User not found")`.
- Verify zero `log.*` calls in `auth` package emit `email`, `password`, `token`, or `tokenHash`.

### 7. `AuthService.deleteUser` Self-Deactivation & Last-Admin Safeguards (Decision Q3)
- **Method signature**: `deleteUser(Long targetUserId, String actingAdminEmail)` (caller email sourced from `Authentication.getName()` in `AuthController`).
- **Atomic Checks inside `@Transactional`**:
  1. Look up `targetUser = userRepository.findByIdAndDeletedFalse(targetUserId)` -> if absent, throw `UserNotFoundException("User not found")` (`404 Not Found`).
  2. Normalize `actingAdminEmail`; if `targetUser.getEmail().equalsIgnoreCase(normalizedActingEmail)`, throw `AdminDeactivationNotAllowedException("Administrators cannot deactivate their own account")` (`409 Conflict`).
  3. If `targetUser.getRole() == Role.ADMIN`, verify `userRepository.countByRoleAndDeletedFalse(Role.ADMIN) > 1`; if `<= 1`, throw `AdminDeactivationNotAllowedException("Cannot deactivate the last active administrator")` (`409 Conflict`).
  4. Revoke all active refresh tokens (`refreshTokenRepository.findAllByUserIdAndRevokedFalse(targetUser.getId())`) and set `targetUser.setDeleted(true)`.
- **GlobalExceptionHandler**: Add `@ExceptionHandler(AdminDeactivationNotAllowedException.class)` returning `409 Conflict` `ErrorResponse`.
- **Deactivated Email Policy**: Existing `UNIQUE (email)` constraint (`uk6dotkott2kjsp8vw4d0m25fb7`) and `userRepository.existsByEmail(normalizedEmail)` remain intact -> zero Flyway migration needed; deactivated emails remain permanently reserved (`409 Conflict` on re-registration).
- **Future Compliance Extensibility (KVKK/GDPR)**: If KVKK/GDPR right-to-be-forgotten erasure is needed in the future, this design can be extended without breaking authentication semantics either by anonymizing the `users.email` and `users.name` columns during erasure (e.g., `deleted-{id}@anonymized.invalid`) or by delivering a new Flyway migration replacing the global `UNIQUE (email)` constraint with a PostgreSQL partial unique index (`CREATE UNIQUE INDEX idx_users_active_email ON users (email) WHERE deleted = false`) and updating `existsByEmail` to `existsByEmailAndDeletedFalse`.

### 8. `AuthService.refresh` Deleted-User Guard
- Inside `AuthService.refresh(String rawRefreshToken)` (`@Transactional(noRollbackFor = InvalidCredentialsException.class)`):
  - After locating the non-revoked `RefreshToken` by SHA-256 hash and checking expiration, verify `if (refreshToken.getUser().isDeleted())`: set `refreshToken.setRevoked(true)` and throw `new InvalidCredentialsException("Invalid refresh token")` (`401 Unauthorized`).
  - Because `noRollbackFor = InvalidCredentialsException.class` is configured, revoking an expired or deactivated-user token commits cleanly.

### 9. Environment-Driven Security & Cookie Configuration
- Update `src/main/resources/application.properties` to resolve security-sensitive properties from environment variables with safe local-development defaults:
  - `jwt.secret=${JWT_SECRET:<local-dev-base64-default>}`
  - `app.refresh-cookie-secure=${APP_REFRESH_COOKIE_SECURE:false}` (production deployments set `APP_REFRESH_COOKIE_SECURE=true`)
  - `app.cors.allowed-origins=${APP_CORS_ALLOWED_ORIGINS:http://localhost:5173}` (injected into `SecurityConfig.corsConfigurationSource()`)
- Document production profile recommendation to disable `spring.jpa.show-sql` (`${SPRING_JPA_SHOW_SQL:false}` or profile-specific override) per Constitution Principle IV.

### 10. Automated Testing Strategy (Constitution Principle VI)
- **`AuthServiceTest`** (unit tests with Mockito):
  - Registration: normalizes email (`"  Alice@Example.COM  "` -> `"alice@example.com"`), trims name, hashes password via `PasswordEncoder`, assigns `Role.CUSTOMER`, rejects duplicate active or soft-deleted email with `EmailAlreadyExistsException`.
  - Login: normalizes email, succeeds for active `CUSTOMER`/`ADMIN`, issues JWT + SHA-256 hashed refresh token, rejects unknown email / wrong password / soft-deleted user with identical `InvalidCredentialsException`.
  - Refresh: rotates token (revokes old, persists new hash), rejects unknown/revoked token, revokes & rejects expired token, revokes & rejects token belonging to soft-deleted user.
  - Logout: revokes active token; completes idempotently when cookie is null/blank/unknown/already revoked.
  - `getCurrentUser`: returns `UserResponse` for active user; rejects missing/deactivated user.
  - `deleteUser`: soft-deletes target and revokes all active refresh tokens; rejects missing/already-deleted target (`UserNotFoundException`), self-deactivation (`AdminDeactivationNotAllowedException`), and last active `ADMIN` (`AdminDeactivationNotAllowedException`).
- **`JwtAuthenticationFilterTest`** (unit / MockMvc filter tests):
  - Valid token for active user sets `SecurityContextHolder` authentication.
  - Expired token, malformed token, wrong-signature token, and valid token for soft-deleted user all clear `SecurityContextHolder` and yield `401` JSON `ErrorResponse` on protected routes (never `500` or `403`).
  - Protected route with no `Authorization` header yields `401` JSON `ErrorResponse`.
- **`AuthControllerTest` & `RbacAuthorizationTest`** (`@WebMvcTest` + Spring Security test):
  - DTO validation tests on `RegisterRequest` (missing name, bad email, `<6` chars, `>72` chars, missing uppercase, missing digit, missing special char -> `400 ErrorResponse`) and `LoginRequest` (missing/bad email, blank password -> `400 ErrorResponse`).
  - Cookie attribute verification (`HttpOnly`, `SameSite=Strict`, `Path=/api/v1/auth`, `Max-Age`).
  - Full 3-role RBAC matrix verification: Guest (`401` on protected, `200` on public), `CUSTOMER` (`200` on `/me`, `/cart`, `/orders`, `/addresses`; `403` JSON `ErrorResponse` on `/admin/**`, `/auth/admin/dashboard`, `DELETE /auth/users/{id}`, `PATCH /orders/{id}/status`, catalog/stock mutations), `ADMIN` (`200` on admin endpoints & `/me`; `403` JSON `ErrorResponse` on `/cart`, customer `/orders` endpoints, `/addresses`).
- **`GlobalExceptionHandlerTest`**: Verify `AdminDeactivationNotAllowedException` maps to `409 Conflict` with sanitized `ErrorResponse`.

## Complexity Tracking

> **Fill ONLY if Constitution Check has violations that must be justified**

No unresolved constitutional violations remain after the remediations above. All pre-existing baseline deviations in touched auth/RBAC modules (`AuthController` direct `UserRepository`, `CustomUserDetailsService` email in exception message, `OrderController#updateOrderStatus` missing `@Valid`, missing `401`/`403` security handlers, and missing auth/RBAC tests) are remediated directly within this plan.

| Deferred Neighbor Debt (Out of Phase 1 Auth Scope) | Why Deferred | Follow-Up Tracking |
|----------------------------------------------------|--------------|--------------------|
| Direct `UserRepository` lookups inside `OrderController#getUserId` and `AddressController#getUserId` | Extracting user-ID resolution into `OrderService`/`AddressService` touches order/address service signatures belonging to Phase 3/4 domains; Phase 1 only adds `@PreAuthorize("hasRole('CUSTOMER')")` and `@Valid` on `OrderController`/`AddressController`. | Tracked in Backend Constitution `v1.0.1` Legacy Deviation Remediation for Order & Address phases. |
