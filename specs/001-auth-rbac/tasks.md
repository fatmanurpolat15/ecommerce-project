# Tasks: Foundation, Authentication & Role-Based Access Control (Backend)

**Input**: Design documents from `/specs/001-auth-rbac/` (`spec.md`, `plan.md`, `data-model.md`, `contracts/rest-api.md`)

**Prerequisites**: `plan.md` (required), `spec.md` (required for user stories), `data-model.md`, `contracts/rest-api.md`, Backend Constitution `v1.0.1` (`.specify/memory/constitution.md`)

**Tests**: Explicitly required by Backend Constitution Principle VI (Mandatory Automated Testing for Critical Business Rules) and `plan.md` Section 10. All test tasks below verify exact contract and security invariants via JUnit 5, Mockito, and `@WebMvcTest` + Spring Security test.

**Organization**: Tasks are grouped by user story in priority order (`P1`: US1, US2, US3, US5 → `P2`: US4 → `P3`: US6) to enable independent implementation and testing of each story. `[x]` marks tasks already implemented and verified compliant in the current codebase; `[ ]` marks missing, partial, or non-compliant tasks required to achieve 100% alignment with `spec.md` and `plan.md`.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: User story label (`[US1]`–`[US6]`), applied strictly to user-story phases
- Exact file paths are included in every task description

## Path Conventions

- Backend repository root: `src/main/java/com/fatmanur/ecommerce/`, `src/main/resources/`, `src/test/java/com/fatmanur/ecommerce/`

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Verify baseline Spring Boot, Flyway, persistence, and OpenAPI infrastructure already provisioned in the repository.

- [x] T001 Verify Maven/Spring Boot 4.1.0 project setup with Spring Security, Data JPA, Validation, Flyway, `jjwt 0.12.6`, and SpringDoc OpenAPI dependencies in `pom.xml`
- [x] T002 Verify immutable Flyway baseline migrations defining `users` and `refresh_tokens` tables with `spring.jpa.hibernate.ddl-auto=validate` in `src/main/resources/db/migration/V1__init.sql` and `src/main/resources/db/migration/V12__refresh_tokena.sql`
- [x] T003 [P] Configure SpringDoc OpenAPI v1 metadata and JWT `bearerAuth` HTTP security scheme in `src/main/java/com/fatmanur/ecommerce/config/OpenApiConfig.java`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Core identity entities, repositories, JWT/cookie utilities, PII-free user loading, standardized `401`/`403` security handlers, safe JWT filter exception handling, and environment-driven security configuration that block all user stories.

**⚠️ CRITICAL**: Complete all remaining `[ ]` tasks in this phase before implementing or verifying user story remediations.

- [x] T004 [P] Implement `Role` enum (`CUSTOMER`, `ADMIN`) in `src/main/java/com/fatmanur/ecommerce/user/enums/Role.java` and `User` JPA entity mapping `User.id`, `User.email`, `User.password`, `User.name`, `User.role`, and `User.deleted` per `data-model.md` in `src/main/java/com/fatmanur/ecommerce/user/entity/User.java`
- [x] T005 [P] Implement `RefreshToken` JPA entity mapping `RefreshToken.id`, `RefreshToken.tokenHash`, `RefreshToken.user`, `RefreshToken.expiresAt`, `RefreshToken.revoked`, and `RefreshToken.createdAt` per `data-model.md` in `src/main/java/com/fatmanur/ecommerce/auth/entity/RefreshToken.java` and `RefreshTokenRepository` in `src/main/java/com/fatmanur/ecommerce/auth/repository/RefreshTokenRepository.java`
- [x] T006 [P] Implement `UserRepository` base active-user and email uniqueness queries (`findByEmailAndDeletedFalse`, `findByIdAndDeletedFalse`, `existsByEmail`) in `src/main/java/com/fatmanur/ecommerce/user/repository/UserRepository.java`
- [x] T007 [P] Implement `ErrorResponse` DTO (`ErrorResponse.status`, `ErrorResponse.message`, `ErrorResponse.timestamp` per `data-model.md`), base auth exceptions (`EmailAlreadyExistsException`, `InvalidCredentialsException`, `UserNotFoundException`), and `GlobalExceptionHandler` mappings (`400`/`401`/`403`/`404`/`409`/`500`) in `src/main/java/com/fatmanur/ecommerce/auth/dto/ErrorResponse.java` and `src/main/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandler.java`
- [x] T008 [P] Implement `JwtUtil` HS256 access token generation/parsing (`sub`, `role`, `iat`, `exp`) in `src/main/java/com/fatmanur/ecommerce/auth/security/JwtUtil.java` and `CookieService` (`HttpOnly`, `SameSite=Strict`, `Path=/api/v1/auth`) in `src/main/java/com/fatmanur/ecommerce/auth/service/CookieService.java`
- [x] T009 [P] Remove raw email PII from `CustomUserDetailsService` by changing `UsernameNotFoundException("User not found: " + email)` to `"User not found"` per Constitution Principle IV in `src/main/java/com/fatmanur/ecommerce/auth/security/CustomUserDetailsService.java`
- [x] T010 [P] Create `RestAuthenticationEntryPoint` writing HTTP `401 Unauthorized` JSON `ErrorResponse` (`ErrorResponse.status`, `ErrorResponse.message`, `ErrorResponse.timestamp` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/auth/security/RestAuthenticationEntryPoint.java`
- [x] T011 [P] Create `RestAccessDeniedHandler` writing HTTP `403 Forbidden` JSON `ErrorResponse` (`ErrorResponse.status`, `ErrorResponse.message`, `ErrorResponse.timestamp` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/auth/security/RestAccessDeniedHandler.java`
- [x] T012 Refactor `JwtAuthenticationFilter` and `JwtUtil` to parse JWT claims in a single pass and safely catch `JwtException`, `IllegalArgumentException`, and `UsernameNotFoundException`—calling `SecurityContextHolder.clearContext()` without logging tokens or emails—in `src/main/java/com/fatmanur/ecommerce/auth/security/JwtAuthenticationFilter.java` and `src/main/java/com/fatmanur/ecommerce/auth/security/JwtUtil.java`
- [x] T013 Register `RestAuthenticationEntryPoint` and `RestAccessDeniedHandler` in `SecurityConfig.securityFilterChain`, externalize CORS origins via `app.cors.allowed-origins`, harden `/api/v1/admin/**` across all HTTP methods for `ADMIN`, and remove the redundant `PATCH /api/v1/products/**` matcher in `src/main/java/com/fatmanur/ecommerce/auth/security/SecurityConfig.java`
- [x] T014 [P] Externalize `jwt.secret`, `app.refresh-cookie-secure`, `app.cors.allowed-origins`, and `spring.jpa.show-sql` via environment-variable placeholders with safe local-development defaults in `src/main/resources/application.properties`
- [x] T015 Update `@Import` lists in existing `@WebMvcTest` suites to include `RestAuthenticationEntryPoint` and `RestAccessDeniedHandler`, and tighten the unauthenticated cart assertion from `4xx` to strict `401` JSON `ErrorResponse` in `src/test/java/com/fatmanur/ecommerce/cart/controller/CartControllerTest.java` and `src/test/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandlerTest.java`

**Checkpoint**: Foundation hardened — unauthenticated, expired, malformed, and deactivated-user requests deterministically return `401` JSON `ErrorResponse`, filter-level denials return `403` JSON `ErrorResponse`, zero email PII leaks in `CustomUserDetailsService`, and existing tests pass.

---

## Phase 3: User Story 1 - New Customer Account Registration (Priority: P1) 🎯 MVP

**Goal**: Allow guests to self-register `CUSTOMER` accounts with full password complexity parity (`6–72` chars, uppercase, digit, special char), trimmed/lowercased email canonicalization, BCrypt password hashing, and permanent reservation of existing/deactivated emails.

**Independent Test**: Submit valid, malformed, weak-password, whitespace/uppercase-email, and duplicate (active and soft-deleted) registration requests to `POST /api/v1/auth/register` and verify `200`, `400`, and `409` responses plus persisted normalized `CUSTOMER` record.

### Tests for User Story 1 ⚠️

> **NOTE: Write these tests FIRST and verify they FAIL before applying US1 remediations.**

- [x] T016 [P] [US1] Add registration unit tests covering email trim+lowercase normalization, display name trimming, BCrypt password hashing, default `Role.CUSTOMER` assignment, and `EmailAlreadyExistsException` for both active and permanently reserved soft-deleted emails in `src/test/java/com/fatmanur/ecommerce/auth/service/AuthServiceTest.java`
- [x] T017 [P] [US1] Add `POST /api/v1/auth/register` WebMvc contract tests covering `200 OK`, `400` validation rejections (blank name, invalid email, `<6` chars, `>72` chars, missing uppercase, missing digit, missing special char), and `409 Conflict` duplicate email `ErrorResponse` in `src/test/java/com/fatmanur/ecommerce/auth/controller/AuthControllerTest.java`

### Implementation for User Story 1

- [x] T018 [US1] Implement baseline registration persistence (`existsByEmail`, `BCryptPasswordEncoder`, default `Role.CUSTOMER`) in `src/main/java/com/fatmanur/ecommerce/auth/service/AuthService.java` and `POST /api/v1/auth/register` endpoint in `src/main/java/com/fatmanur/ecommerce/auth/controller/AuthController.java`
- [x] T019 [US1] Add compact constructor normalizing `RegisterRequest.email` (`trim().toLowerCase(Locale.ROOT)`) and trimming `RegisterRequest.name`, and enforce `RegisterRequest.password` complexity parity (`6–72` chars + Unicode `\p{Lu}`, `\p{Nd}`, `[^\p{L}\p{N}\s]`) per `data-model.md` in `src/main/java/com/fatmanur/ecommerce/auth/dto/RegisterRequest.java`
- [x] T020 [US1] Apply defensive email normalization (`trim().toLowerCase(Locale.ROOT)`) and name trimming inside `AuthService.register` before `existsByEmail` and save (`User.email`, `User.name` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/auth/service/AuthService.java`

**Checkpoint**: User Story 1 is independently functional and verified — registration enforces full password and email parity with the storefront and rejects duplicate active/deactivated emails with `409 Conflict`.

---

## Phase 4: User Story 2 - User Sign-In & Session Establishment (Priority: P1)

**Goal**: Authenticate active `CUSTOMER` and `ADMIN` users with normalized email lookup, issue a short-lived stateless JWT access token and a SHA-256 hashed 30-day `HttpOnly` + `SameSite=Strict` refresh cookie, and return indistinguishable `401` errors for unknown email, wrong password, or deactivated accounts.

**Independent Test**: Authenticate active `CUSTOMER` and `ADMIN` accounts (including mixed-case/whitespace emails) via `POST /api/v1/auth/login`, verify `LoginResponse` + `Set-Cookie` attributes, and confirm unknown email, wrong password, and deactivated account return identical `401` `ErrorResponse`.

### Tests for User Story 2 ⚠️

- [x] T021 [P] [US2] Add sign-in unit tests covering normalized email lookup, active `CUSTOMER`/`ADMIN` session creation (JWT + 64-byte `SecureRandom` SHA-256 hashed `RefreshToken`), and uniform `InvalidCredentialsException` across unknown email, wrong password, and soft-deleted accounts in `src/test/java/com/fatmanur/ecommerce/auth/service/AuthServiceTest.java`
- [x] T022 [P] [US2] Add `POST /api/v1/auth/login` WebMvc contract tests covering `200 OK` `LoginResponse` + `Set-Cookie` (`HttpOnly`, `SameSite=Strict`, `Path=/api/v1/auth`, `Max-Age=2592000`), `400` validation rejections, and `401` uniform `ErrorResponse` in `src/test/java/com/fatmanur/ecommerce/auth/controller/AuthControllerTest.java`

### Implementation for User Story 2

- [x] T023 [US2] Implement `AuthSession` and `LoginResponse` DTOs (`AuthSession`, `LoginResponse` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/auth/dto/AuthSession.java` and `src/main/java/com/fatmanur/ecommerce/auth/dto/LoginResponse.java`, plus `POST /api/v1/auth/login` setting the refresh cookie via `CookieService` in `src/main/java/com/fatmanur/ecommerce/auth/controller/AuthController.java`
- [x] T024 [US2] Add compact constructor normalizing `LoginRequest.email` (`trim().toLowerCase(Locale.ROOT)`) while preserving `@NotBlank @Email` and `@NotBlank` on `LoginRequest.password` per `data-model.md` in `src/main/java/com/fatmanur/ecommerce/auth/dto/LoginRequest.java`
- [x] T025 [US2] Apply defensive email normalization inside `AuthService.login` before `findByEmailAndDeletedFalse` lookup (`User.email`, `User.deleted` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/auth/service/AuthService.java`

**Checkpoint**: User Stories 1 and 2 work independently — registered accounts can sign in cleanly regardless of email whitespace/casing and receive stateless JWT + cookie-backed refresh sessions.

---

## Phase 5: User Story 3 - Seamless Session Refresh & Explicit Sign-Out (Priority: P1)

**Goal**: Rotate valid single-use refresh cookies into fresh access JWTs and refresh tokens, atomically revoke expired or deactivated-user refresh tokens on rejection, and complete explicit sign-out idempotently while clearing the cookie.

**Independent Test**: Exchange an active `refreshToken` cookie at `POST /api/v1/auth/refresh`, confirm old cookie replay returns `401`, confirm expired and deactivated-user tokens are revoked and return `401`, and verify `POST /api/v1/auth/logout` revokes active sessions and clears the cookie (`Max-Age=0`) idempotently.

### Tests for User Story 3 ⚠️

- [x] T026 [P] [US3] Add session refresh and sign-out unit tests covering single-use rotation (old token revoked, new hash persisted), unknown/already-revoked token `401`, expired token revocation + `401`, soft-deleted user token revocation + `401`, and idempotent logout (active, null, blank, unknown, already-revoked tokens) in `src/test/java/com/fatmanur/ecommerce/auth/service/AuthServiceTest.java`
- [x] T027 [P] [US3] Add `POST /api/v1/auth/refresh` and `POST /api/v1/auth/logout` WebMvc contract tests covering missing/blank cookie `401`, rotated `Set-Cookie` + `RefreshResponse` `200`, and idempotent logout clearing `Set-Cookie` (`Max-Age=0`) in `src/test/java/com/fatmanur/ecommerce/auth/controller/AuthControllerTest.java`

### Implementation for User Story 3

- [x] T028 [US3] Implement `RefreshResponse` DTO (`RefreshResponse` per `data-model.md`), `POST /api/v1/auth/refresh` missing-cookie check and rotated `Set-Cookie`, `POST /api/v1/auth/logout` expired cookie response, and `AuthService.logout` idempotent revocation in `src/main/java/com/fatmanur/ecommerce/auth/dto/RefreshResponse.java`, `src/main/java/com/fatmanur/ecommerce/auth/controller/AuthController.java`, and `src/main/java/com/fatmanur/ecommerce/auth/service/AuthService.java`
- [x] T029 [US3] Add soft-deleted user guard inside `AuthService.refresh` (`RefreshToken.revoked`, `User.deleted` per `data-model.md`): when `refreshToken.getUser().isDeleted()` is true, mark `refreshToken.setRevoked(true)` (persisted via `@Transactional(noRollbackFor = InvalidCredentialsException.class)`) and throw `InvalidCredentialsException("Invalid refresh token")` in `src/main/java/com/fatmanur/ecommerce/auth/service/AuthService.java`

**Checkpoint**: User Story 3 is independently verified — single-use refresh rotation, expired/deleted-user revocation, and idempotent sign-out all enforce `401`/`200` contracts cleanly.

---

## Phase 6: User Story 5 - Role-Based Access Control & Privilege Enforcement (Priority: P1)

**Goal**: Enforce strict three-tier authorization across all backend domains—public catalog/auth routes for guests, personal shopping routes (`/cart`, personal `/orders`, `/addresses`) strictly `CUSTOMER`-only, and store management routes (`/admin/**`, `/transactions/**`, `/auth/admin/dashboard`, `DELETE /auth/users/{id}`, `PATCH /orders/{id}/status`, catalog/stock mutations) strictly `ADMIN`-only.

**Independent Test**: Invoke public, `CUSTOMER`-only, and `ADMIN`-only endpoints as Guest, `CUSTOMER`, and `ADMIN` (plus with expired/corrupt/deleted-user JWTs) and verify exact `200`/`401`/`403` status codes and JSON `ErrorResponse` bodies.

### Tests for User Story 5 ⚠️

- [x] T030 [P] [US5] Create `JwtAuthenticationFilterTest` verifying valid active-user JWT sets `SecurityContextHolder`, while expired, malformed, invalid-signature, and deactivated-user JWTs clear `SecurityContextHolder` and yield `401` JSON `ErrorResponse` on protected routes (never `500` or `403`) and pass anonymously on public routes in `src/test/java/com/fatmanur/ecommerce/auth/security/JwtAuthenticationFilterTest.java`
- [x] T031 [P] [US5] Create `RbacAuthorizationTest` verifying the full cross-domain RBAC matrix in `contracts/rest-api.md` Section 4 across Guest (`200` public, `401` protected), `CUSTOMER` (`200` `/auth/me`, `/cart`, customer `/orders`, `/addresses`; `403` JSON `ErrorResponse` on `/admin/**`, `/transactions/**`, `/auth/admin/dashboard`, `DELETE /auth/users/{id}`, `PATCH /orders/{id}/status`, catalog/stock mutations), and `ADMIN` (`200` admin routes & `/auth/me`; `403` JSON `ErrorResponse` on `/cart`, customer `/orders`, `/addresses`) in `src/test/java/com/fatmanur/ecommerce/auth/security/RbacAuthorizationTest.java`

### Implementation for User Story 5

- [x] T032 [P] [US5] Verify existing RBAC annotations on `CartController` (`@PreAuthorize("hasRole('CUSTOMER')")`), `CategoryController`, `ProductController`, `StockController`, `AdminController`, and `AuthController#adminDashboard` (`@PreAuthorize("hasRole('ADMIN')")`) in `src/main/java/com/fatmanur/ecommerce/cart/controller/CartController.java`, `src/main/java/com/fatmanur/ecommerce/category/controller/CategoryController.java`, `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java`, `src/main/java/com/fatmanur/ecommerce/stock/controller/StockController.java`, `src/main/java/com/fatmanur/ecommerce/transaction/controller/AdminController.java`, and `src/main/java/com/fatmanur/ecommerce/auth/controller/AuthController.java`
- [x] T033 [P] [US5] Add class-level `@PreAuthorize("hasRole('CUSTOMER')")` to `AddressController` so all personal address endpoints reject `ADMIN` with `403 Forbidden` in `src/main/java/com/fatmanur/ecommerce/user/controller/AddressController.java`
- [x] T034 [P] [US5] Add method-level `@PreAuthorize("hasRole('CUSTOMER')")` to `checkout`, `getOrders`, `getOrder`, `cancelOrder`, and `retryPayment`, and add `@Valid` to `updateOrderStatus` (`@RequestBody OrderStatusUpdateRequest`) in `src/main/java/com/fatmanur/ecommerce/order/controller/OrderController.java`

**Checkpoint**: All P1 stories (US1, US2, US3, US5) are complete — strict Guest vs `CUSTOMER` vs `ADMIN` boundaries are enforced and verified across all controllers.

---

## Phase 7: User Story 4 - Current User Identity & Profile Retrieval (Priority: P2)

**Goal**: Provide a cleanly layered `GET /api/v1/auth/me` endpoint returning `UserResponse` (without password hashes) for any active authenticated `CUSTOMER` or `ADMIN`, delegating persistence lookups out of `AuthController` into `AuthService`.

**Independent Test**: Call `GET /api/v1/auth/me` as authenticated `CUSTOMER` and `ADMIN` (receiving `id`, `email`, `name`, `role` only), and verify `401` JSON `ErrorResponse` when unauthenticated, expired, or soft-deactivated.

### Tests for User Story 4 ⚠️

- [x] T035 [P] [US4] Add `getCurrentUser` unit tests verifying active user maps to `UserResponse` without sensitive fields and missing/soft-deleted user throws `InvalidCredentialsException` in `src/test/java/com/fatmanur/ecommerce/auth/service/AuthServiceTest.java`
- [x] T036 [P] [US4] Add `GET /api/v1/auth/me` WebMvc contract tests verifying `200 OK` `UserResponse` for `CUSTOMER` and `ADMIN` (asserting no `password` field in payload) and `401` JSON `ErrorResponse` for unauthenticated/expired/deactivated requests in `src/test/java/com/fatmanur/ecommerce/auth/controller/AuthControllerTest.java`

### Implementation for User Story 4

- [x] T037 [US4] Implement `UserResponse` DTO (`User.id`, `User.email`, `User.name`, `User.role` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/auth/dto/UserResponse.java`
- [x] T038 [US4] Add `AuthService.getCurrentUser(String email)` returning `UserResponse` (throwing `InvalidCredentialsException` when active user is not found) and remove direct `UserRepository` injection from `AuthController` per Constitution Principle I in `src/main/java/com/fatmanur/ecommerce/auth/service/AuthService.java` and `src/main/java/com/fatmanur/ecommerce/auth/controller/AuthController.java`

**Checkpoint**: User Story 4 is independently verified — `AuthController` has zero direct repository dependencies and `/auth/me` adheres strictly to `contracts/rest-api.md`.

---

## Phase 8: User Story 6 - Administrative User Account Deactivation (Priority: P3)

**Goal**: Enable `ADMIN` users to soft-deactivate active user accounts at `DELETE /api/v1/auth/users/{id}`, atomically revoking all active refresh sessions while blocking self-deactivation and last-active-`ADMIN` deactivation with `409 Conflict` and permanently reserving deactivated emails.

**Independent Test**: As an `ADMIN`, deactivate another active user and verify `deleted = true`, all refresh tokens revoked, and re-registration with that email returns `409`; verify self-deactivation and last-admin deactivation return `409`, unknown/already-deleted target returns `404`, and `CUSTOMER` caller returns `403`.

### Tests for User Story 6 ⚠️

- [x] T039 [P] [US6] Add `deleteUser` unit tests covering atomic soft-deletion + bulk refresh token revocation, `UserNotFoundException` (`404`) for non-existent/already-deleted targets, and `AdminDeactivationNotAllowedException` (`409`) for self-deactivation and last active `ADMIN` in `src/test/java/com/fatmanur/ecommerce/auth/service/AuthServiceTest.java`
- [x] T040 [P] [US6] Add `DELETE /api/v1/auth/users/{id}` WebMvc contract tests (`204 No Content`, `400` invalid ID, `401` guest, `403` `CUSTOMER`, `404` missing/deactivated target, `409` self/last-admin conflict) in `src/test/java/com/fatmanur/ecommerce/auth/controller/AuthControllerTest.java` and `AdminDeactivationNotAllowedException` `409` test in `src/test/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandlerTest.java`

### Implementation for User Story 6

- [x] T041 [P] [US6] Create `AdminDeactivationNotAllowedException` in `src/main/java/com/fatmanur/ecommerce/auth/exception/AdminDeactivationNotAllowedException.java` and add `@ExceptionHandler(AdminDeactivationNotAllowedException.class)` returning `409 Conflict` `ErrorResponse` in `src/main/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandler.java`
- [x] T042 [P] [US6] Add `long countByRoleAndDeletedFalse(Role role)` query (`User.role`, `User.deleted` per `data-model.md`) to `src/main/java/com/fatmanur/ecommerce/user/repository/UserRepository.java`
- [x] T043 [US6] Update `AuthService.deleteUser(Long targetUserId, String actingAdminEmail)` to atomically enforce active-target lookup (`404`), self-deactivation guard (`409`), last-active-`ADMIN` guard (`409`), bulk `RefreshToken.revoked = true`, and `User.deleted = true` (`data-model.md`) in `src/main/java/com/fatmanur/ecommerce/auth/service/AuthService.java`
- [x] T044 [US6] Align `AuthController#deleteUser` to canonical `DELETE /api/v1/auth/users/{id}` (retaining temporary deprecated `/{id}` alias per Constitution Principle V) and pass `authentication.getName()` to `authService.deleteUser(id, actingAdminEmail)` in `src/main/java/com/fatmanur/ecommerce/auth/controller/AuthController.java`

**Checkpoint**: All 6 user stories (US1–US6) are independently implemented and verified.

---

## Phase 9: Polish & Cross-Cutting Concerns

**Purpose**: Final security/PII audit and full test suite verification across all backend domains.

- [x] T045 [P] Audit all `src/main/java/com/fatmanur/ecommerce/auth/**` classes and `src/main/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandler.java` to verify zero passwords, hashes, JWTs, refresh tokens, or raw emails appear in logs or external `ErrorResponse` payloads (Constitution Principle IV)
- [x] T046 Run full backend verification suite (`./mvnw test`) and confirm 100% passing tests across `AuthServiceTest`, `AuthControllerTest`, `JwtAuthenticationFilterTest`, `RbacAuthorizationTest`, `GlobalExceptionHandlerTest`, `CartControllerTest`, `CartServiceTest`, and `StockServiceTest`

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: Complete (`T001`–`T003`).
- **Foundational (Phase 2)**: Remaining tasks `T009`–`T015` BLOCK all user story verification and WebMvc test suites (`T012` → `T013` → `T015`; `T009`, `T010`, `T011`, `T014` can run in parallel first).
- **User Stories (Phases 3–8)**: Depend on Phase 2 completion; once Phase 2 is green, US1 (`Phase 3`), US2 (`Phase 4`), US3 (`Phase 5`), US5 (`Phase 6`), US4 (`Phase 7`), and US6 (`Phase 8`) can proceed in priority order or in parallel across separate files (`AuthService.java` and `AuthController.java` edits should be coordinated sequentially).
- **Polish (Phase 9)**: Depends on all desired user stories (`T045` → `T046`).

### User Story Dependencies

- **US1 (P1)**: Depends on Phase 2 only; independent of US2–US6.
- **US2 (P1)**: Depends on Phase 2 only; integrates naturally with US1 accounts.
- **US3 (P1)**: Depends on Phase 2 only; builds on refresh sessions issued by US2.
- **US5 (P1)**: Depends on Phase 2 (`T010`–`T013` security handlers & filter); `T033` (`AddressController`) and `T034` (`OrderController`) are fully parallelizable.
- **US4 (P2)**: Depends on Phase 2; removes `UserRepository` from `AuthController`.
- **US6 (P3)**: Depends on Phase 2 (`T041` + `T042` in parallel → `T043` → `T044`).

### Parallel Opportunities

```bash
# Phase 2 parallel foundation batch:
Task: "T009 Sanitize CustomUserDetailsService exception PII"
Task: "T010 Create RestAuthenticationEntryPoint (401 JSON ErrorResponse)"
Task: "T011 Create RestAccessDeniedHandler (403 JSON ErrorResponse)"
Task: "T014 Externalize application.properties env placeholders"

# Phase 6 (US5) parallel RBAC controller updates:
Task: "T033 Add @PreAuthorize(\"hasRole('CUSTOMER')\") to AddressController"
Task: "T034 Add CUSTOMER guards + @Valid to OrderController"

# Phase 8 (US6) parallel prerequisites:
Task: "T041 Create AdminDeactivationNotAllowedException + GlobalExceptionHandler 409 mapping"
Task: "T042 Add countByRoleAndDeletedFalse(Role) to UserRepository"
```

---

## Implementation Strategy

### MVP First (Phase 2 + P1 Security Core: US1, US2, US3, US5)
1. Finish Phase 2 foundational security remediations (`T009`–`T015`) so `401`/`403` envelopes and JWT filter error handling are rock-solid.
2. Complete P1 stories (`US1` → `US2` → `US3` → `US5`) with their unit and `@WebMvcTest` suites.
3. Validate that Client silent refresh (`401` → `/auth/refresh`) and strict `CUSTOMER`/`ADMIN` boundaries work end-to-end.

### Incremental Delivery (P2 & P3)
4. Complete `US4` (`AuthController` layering fix + `/auth/me` tests).
5. Complete `US6` (`AdminDeactivationNotAllowedException` + self/last-admin guards + `DELETE /api/v1/auth/users/{id}` alignment).
6. Run Phase 9 PII audit and full `./mvnw test`.

---

## Summary Count

| Phase / Story | Completed `[x]` | Remaining `[ ]` | Total |
|---------------|----------------:|----------------:|------:|
| Phase 1: Setup | 3 | 0 | 3 |
| Phase 2: Foundational | 12 | 0 | 12 |
| Phase 3: US1 — New Customer Account Registration (P1) | 5 | 0 | 5 |
| Phase 4: US2 — User Sign-In & Session Establishment (P1) | 5 | 0 | 5 |
| Phase 5: US3 — Seamless Session Refresh & Explicit Sign-Out (P1) | 4 | 0 | 4 |
| Phase 6: US5 — Role-Based Access Control & Privilege Enforcement (P1) | 5 | 0 | 5 |
| Phase 7: US4 — Current User Identity & Profile Retrieval (P2) | 4 | 0 | 4 |
| Phase 8: US6 — Administrative User Account Deactivation (P3) | 6 | 0 | 6 |
| Phase 9: Polish & Cross-Cutting Concerns | 2 | 0 | 2 |
| **Total (Backend)** | **46** | **0** | **46** |
