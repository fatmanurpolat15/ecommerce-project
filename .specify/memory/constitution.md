<!--
Sync Impact Report
- Version change: 1.1.0 -> 1.1.1
- Modified principles:
  - I. Layered Modular Architecture & DTO-Only Controller Boundary (NON-NEGOTIABLE) — explicitly codified zero direct Repository dependency in Controllers (all data access exclusively through Service layer)
- Modified sections:
  - Development Workflow & Quality Gates (removed resolved `OrderController` & `AddressController` direct `UserRepository` debt from Legacy Deviation Remediation)
- Added sections: None
- Removed sections: None
- Deferred TODOs: None
-->

# E-Commerce Backend Constitution

## Core Principles

### I. Layered Modular Architecture & DTO-Only Controller Boundary (NON-NEGOTIABLE)

The application MUST preserve its feature-sliced modular monolith package structure under
`com.fatmanur.ecommerce.<domain>` (`auth`, `cart`, `category`, `order`, `product`, `stock`,
`transaction`, `user`) alongside shared `config` and `handler` packages, with strict
`controller -> service -> repository` layering.

- REST controllers MUST NOT accept or return JPA/Hibernate `@Entity` classes directly in any
  request body, query parameter, or response payload.
- Every endpoint boundary MUST use dedicated immutable Java `record` Request and Response DTOs
  annotated with Jakarta Bean Validation constraints (`@Valid`, `@NotNull`, `@NotBlank`,
  `@Positive`, `@DecimalMin`, etc.), with entity-to-DTO mapping performed explicitly inside the
  service or dedicated mapper layer.
- **Thin Controller & Strict Layer Isolation**: Controllers MUST remain thin HTTP adapters
  responsible ONLY for HTTP routing, `@Valid` input validation, `@PreAuthorize` authorization,
  and returning the appropriate HTTP status/DTO response. Controller classes MUST NEVER depend
  directly on the Repository layer; all data access, parameter normalization, query-alias
  resolution, and business logic MUST be performed exclusively through the Service layer.
- Rationale: Strict DTO boundaries and thin controllers prevent mass-assignment vulnerabilities,
  lazy-loading serialization failures, and accidental schema leakage while keeping business rules
  centralized, unit-testable, and decoupled from HTTP transport concerns.

### II. Exact Monetary Precision (NON-NEGOTIABLE)

Floating-point types (`float`, `double`, `Float`, `Double`) MUST NOT be used to represent, store,
transmit, or calculate monetary values anywhere in the codebase—including product prices, cart item
prices, cart totals, order line totals, order totals, discounts, taxes, shipping fees, payment
amounts, or refunds.

- All monetary values MUST use `java.math.BigDecimal` consistently across REST DTOs, domain
  entities, service calculations, Redis-serialized cart records, Kafka event payloads, and
  PostgreSQL `NUMERIC` columns (`NUMERIC(19, 2)` or `NUMERIC(38, 2)`).
- Monetary arithmetic MUST apply explicit scale (`2` fractional digits for standard currency amounts
  such as `TRY`) and explicit rounding (`RoundingMode.HALF_UP`); implicit double conversions such
  as `BigDecimal.valueOf(double)` or `BigDecimal.doubleValue()` MUST NOT be introduced.
- Prices used during checkout and order creation MUST be sourced authoritatively from persisted
  `Product` records on the server rather than trusted from client-supplied payloads.
- Rationale: Binary floating-point representation introduces rounding drift that breaks financial
  reconciliation, checkout totals, and payment gateway validation.

### III. Transactional Integrity, Concurrency Safety & Idempotency (NON-NEGOTIABLE)

All inventory mutations, order lifecycle transitions, and payment flows MUST preserve strict
consistency under concurrent requests, retries, and asynchronous message redelivery.

- Stock reservation (`reserveStock`), consumption (`consumeStock`), release (`releaseStock`),
  reversal (`reverseConsumeStock`), order creation/cancellation, order status history recording,
  and payment result processing MUST execute within atomic `@Transactional` database boundaries.
- Stock transitions MUST guard against overselling and negative quantities using concurrency
  control—preserving JPA optimistic locking (`@Version` on `Inventory`, mapped to HTTP `409
  Conflict` in `GlobalExceptionHandler`) or equivalent pessimistic/atomic conditional updates.
- Checkout, payment initiation, payment retry, and Kafka payment result consumption
  (`payment.requests` / `payment.results`) MUST enforce idempotency through explicit idempotency
  keys, unique payment/transaction deduplication, and terminal/in-flight state guards so retried
  HTTP calls or duplicate Kafka events NEVER double-charge customers, double-deduct stock, or
  double-release stock.
- Cross-system Kafka publishing from transactional flows MUST use the Transactional Outbox pattern
  (`outbox_messages` relayed by `MessageRelayService`) rather than uncoordinated dual writes.
- Rationale: E-commerce checkout and payment workflows operate over unreliable networks and
  at-least-once messaging; atomic transactions, locking, and idempotency are mandatory to prevent
  overselling and financial discrepancies.

### IV. Zero PII, Secret & Token Exposure in Logs and Errors (NON-NEGOTIABLE)

Sensitive data and credentials MUST NEVER be written to application logs, exception messages, stack
traces, or externalized API error responses.

- Passwords, BCrypt hashes, JWT access tokens, refresh tokens (raw or hashed), signing keys,
  database credentials, API keys, payment card data, and sensitive PII (emails, customer full
  names, phone numbers, postal addresses, national IDs) MUST NOT appear in log statements,
  exception messages, or `ErrorResponse` payloads.
- Operational logs and error messages MUST reference opaque technical identifiers only (e.g.,
  `userId`, `orderId`, `orderNumber`, `transactionId`, `productId`, `outboxMessageId`) and MUST
  NOT log raw serialized message payloads that may contain PII or tokens.
- `GlobalExceptionHandler` MUST sanitize unexpected errors into a generic `500 Internal Server
  Error` `ErrorResponse` without exposing stack traces, SQL queries, or internal class names.
- Secrets (`jwt.secret`, database passwords, external service keys) MUST NOT be hardcoded for
  non-local environments and MUST be supplied via environment variables or a secret manager;
  `spring.jpa.show-sql=true` MUST be disabled outside local development profiles.
- Rationale: Preventing credential and PII leakage in logs and error payloads protects user
  privacy, prevents session hijacking, and satisfies security and compliance baselines.

### V. Explicit REST API Contracts & Standardized Errors

Every REST endpoint exposed under `${api.base-uri}` (`/api/v1`) MUST define and maintain an
explicit, verifiable contract before implementation or modification.

- Each endpoint contract MUST specify: HTTP method, versioned path, Request/Response DTO schemas,
  Jakarta validation constraints, expected HTTP status codes (`200`, `201`, `204`, `400`, `401`,
  `403`, `404`, `409`), standardized `ErrorResponse(status, message, timestamp)` error mapping via
  `GlobalExceptionHandler`, and authentication/authorization rules.
- **Standard HTTP Status Codes & Prohibition on Raw UI Text**: Controllers MUST NOT return raw
  `text/plain` UI notification messages (such as `ResponseEntity.ok("... deleted successfully")`);
  localized user-facing copy is strictly the Client's responsibility. Successful `DELETE`
  operations MUST return empty-body `204 No Content` (`ResponseEntity<Void>` /
  `ResponseEntity.noContent().build()`), and newly introduced `POST` endpoints that create a new
  resource MUST return `201 Created`.
- All endpoints MUST be accurately reflected in SpringDoc OpenAPI (`/v3/api-docs`,
  `OpenApiConfig`) with JWT `bearerAuth` security metadata. Breaking contract changes to `/api/v1`
  endpoints MUST NOT be introduced without explicit API versioning or documented migration.
- Security boundaries MUST remain stateless (`SessionCreationPolicy.STATELESS`) using JWT Bearer
  access tokens, SHA-256 hashed rotating refresh tokens persisted in PostgreSQL and delivered via
  `HttpOnly` + `SameSite=Strict` cookies (`CookieService`, with `secure=true` in production),
  role-based access control (`CUSTOMER`, `ADMIN` via `SecurityConfig` and `@PreAuthorize`), and
  strict resource ownership verification (`userId` scoping on cart, orders, and addresses).
- Rationale: Explicit, documented contracts and uniform error envelopes keep API consumers and
  frontend clients decoupled and make authorization boundaries auditable.

### VI. Mandatory Automated Testing for Critical Business Rules (NON-NEGOTIABLE)

Automated unit and/or integration tests MUST cover all critical e-commerce business rules and MUST
pass prior to merge.

- Every change affecting critical domain behavior MUST include automated tests using JUnit 5 and
  the repository's Spring Boot test starters (`spring-boot-starter-webmvc-test`,
  `spring-boot-starter-data-jpa-test`, `spring-boot-starter-security-test`,
  `spring-boot-starter-validation-test`).
- Automated test suites MUST verify:
  1. Pricing, line-item subtotal, and order total `BigDecimal` calculations and rounding edge cases.
  2. Inventory transitions (`reserveStock`, `consumeStock`, `releaseStock`, `reverseConsumeStock`),
     insufficient-stock rejection, and concurrent optimistic-locking (`@Version`) conflicts.
  3. Order state machine transitions (`CREATED`, `PAYMENT_PENDING`, `PAID`, `FULFILLED`,
     `PAYMENT_FAILED`, `CANCELLED`, `NOT_COMPLETED`), cancellation stock restoration, and scheduled
     payment timeout/retry flows (`AutoCancellService`).
  4. Payment initiation, outbox persistence, and idempotent/duplicate Kafka `payment.results`
     handling (`TransactionService`, `PaymentConsumer`).
  5. Authentication, refresh-token rotation and revocation, RBAC (`CUSTOMER` vs. `ADMIN`), DTO
     validation failures, and per-user resource ownership enforcement.
- Rationale: A single context-load test is insufficient to guard financial calculations, stock
  invariants, and security boundaries against regressions.

## Technology Stack & Persistence Constraints

All implementation work MUST remain faithful to the repository's established stack unless an
architectural change is explicitly justified and approved:

- **Runtime & Build**: Java 17, Apache Maven (`./mvnw`), Spring Boot `4.1.0`, and Lombok.
- **Database & Migrations**: PostgreSQL 17, Spring Data JPA / Hibernate configured with
  `spring.jpa.hibernate.ddl-auto=validate`, and Flyway (`src/main/resources/db/migration/`).
  - Every schema change MUST be delivered via a new, immutable, forward-only Flyway migration
    (`V{next}__{snake_case_description}.sql`). Existing applied migrations MUST NOT be modified,
    and Hibernate auto-DDL (`update`, `create`, `create-drop`) MUST NOT be enabled.
  - Soft-delete flags (`deleted = false`) MUST be enforced consistently across all read queries for
    `users`, `user_addresses`, `categories`, and `products`.
- **Caching & Ephemeral State**: Redis 7 via `RedisCacheManager` (`products`, `categories`,
  `stocks` caches with explicit `@CacheEvict` on mutations) and typed `RedisTemplate<String, CartItem>`
  (`cart:{userId}` hash entries with explicit TTL).
- **Asynchronous Messaging & Scheduling**: Apache Kafka (`payment.requests`, `payment.results`)
  integrated via the transactional `outbox_messages` table and Spring `@Scheduled` workers
  (`MessageRelayService`, `AutoCancellService`). Time-window comparisons (`app.payment-window-minutes`,
  `app.payment-retry-window-minutes`, `app.timezone`) MUST use consistent, timezone-aware clocks.
- **Security & API Docs**: Spring Security, `io.jsonwebtoken:jjwt` (`0.12.6`), `BCryptPasswordEncoder`,
  and SpringDoc OpenAPI (`3.0.3`). Unjustified third-party libraries or new infrastructure services
  MUST NOT be added without documented rationale in the feature's `plan.md`.

## Development Workflow & Quality Gates

- **Constitution Gate in Planning**: Every feature specification and implementation plan MUST
  explicitly check compliance with Principles I through VI before coding begins, covering DTO
  contracts, `BigDecimal` precision, transaction/locking/idempotency design, log sanitization,
  Flyway migrations, and required test cases.
- **Build & Test Gate**: `./mvnw test` MUST succeed with zero failing or skipped critical-path
  tests before any pull request is merged.
- **Code Review Checklist**: Reviewers MUST reject changes that:
  1. Expose JPA entities in controller signatures, place parameter normalization/business logic in
     controllers, or bypass `@Valid` DTO validation.
  2. Return raw `text/plain` UI confirmation messages from controllers, return non-`204` responses
     on new/updated `DELETE` endpoints, or omit `201 Created` on newly created resource `POST`
     endpoints.
  3. Introduce `float` or `double` in any pricing, cart, order, or payment calculation.
  4. Mutate stock or payment state outside `@Transactional` boundaries, without concurrency guards,
     or without idempotency protection.
  5. Log or return PII, tokens, credentials, or raw exception internals.
  6. Alter database schema without a matching Flyway migration verified against
     `spring.jpa.hibernate.ddl-auto=validate`.
  7. Omit automated tests for affected pricing, inventory, order state machine, payment, or
     auth/authorization rules.
- **Legacy Deviation Remediation**: Pre-existing codebase deviations from this constitution (such
  as raw `text/plain` responses in legacy `AuthController#register` / `AuthController#logout` /
  `AuthController#adminDashboard`, raw payload logging in `PaymentConsumer`, or incomplete automated
  test coverage for order state machine, payment/outbox, and stock concurrency flows) MUST NOT be
  copied into new code. Whenever an existing module with a known deviation is modified, the change
  MUST remediate the touched deviation or record a tracked follow-up task.

## Governance

- **Supremacy**: This Constitution supersedes ad-hoc conventions and conflicting practices across
  specifications, implementation plans, tasks, and pull requests.
- **Amendment Procedure**: Any change to these principles or constraints requires a documented
  amendment rationale, review approval, semantic version increment, and updated `Last Amended`
  date via the Spec Kit constitution workflow, along with alignment of any impacted active plans.
- **Versioning Policy**:
  - `MAJOR`: Backward-incompatible governance changes, principle removals, or redefinitions.
  - `MINOR`: New principle or section added, or materially expanded normative requirements.
  - `PATCH`: Clarifications, wording refinements, typo fixes, or non-semantic edits.
- **Compliance & Exceptions**: All PRs, specs, and plans MUST verify compliance against this
  document. Temporary exceptions MUST be documented with explicit rationale, blast-radius bounds,
  and a remediation plan before merge.

**Version**: 1.1.1 | **Ratified**: 2026-12-02 | **Last Amended**: 2026-12-08
