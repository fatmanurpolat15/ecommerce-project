# E-Commerce Backend API

A production-oriented e-commerce backend built with Java 17 and Spring Boot 4 following a feature-sliced modular monolith architecture.

---

## Tech Stack

- **Runtime & Framework:** Java 17, Spring Boot `4.1.0`, Apache Maven (`./mvnw`), Lombok
- **Security & Auth:** Stateless Spring Security, JWT (`jjwt 0.12.6`), `BCryptPasswordEncoder`, SHA-256 hashed rotating `HttpOnly` + `SameSite=Strict` refresh token cookies, Role-Based Access Control (`CUSTOMER`, `ADMIN`)
- **Database & Migrations:** PostgreSQL 17, Spring Data JPA / Hibernate (`ddl-auto=validate`), JPA `Specification` + `@EntityGraph`, Flyway (`V1`–`V12`)
- **Caching & Cart:** Redis 7 (`RedisCacheManager` for `products` / `categories` / `stocks` caches; typed `RedisTemplate<String, CartItem>` for per-user cart storage with 7-day TTL)
- **Async Messaging:** Apache Kafka (`payment.requests`, `payment.results`) + **Transactional Outbox** (`outbox_messages` & `MessageRelayService`) + scheduled timeout cancellation (`AutoCancellService`)
- **API Docs & Error Handling:** SpringDoc OpenAPI `3.0.3` (`/swagger-ui.html`, `/v3/api-docs`), centralized `GlobalExceptionHandler` (`ErrorResponse`)
- **Testing:** JUnit 5, Mockito, Spring Boot `@WebMvcTest` / MockMvc (**174 automated unit & WebMvc tests**)

---

## Completed Core Modules

All core backend domain modules are implemented and operational:

| Module | Package | Scope & Highlights |
|---|---|---|
| **Auth & RBAC** | `auth/` | Registration, login, rotating refresh tokens, logout, `/auth/me`, admin user deactivation (`409` self/last-admin guards), email normalization, `6–72` password complexity, `401`/`403` JSON error handlers |
| **Catalog (Products & Categories)** | `product/`, `category/` | Unified `GET /api/v1/products` query (`q`, multi-category `categoryIds`, optional `minPrice`/`maxPrice`, pagination), `deleted=false & active=true` filtering, zero-N+1 batched `availableQuantity` enrichment, Redis caching, soft deletes, Admin CRUD |
| **Stock & Concurrency** | `stock/` | `availableQuantity` / `reservedQuantity` tracking, JPA `@Version` optimistic locking (`409 Conflict`), `@Transactional` reserve/consume/release/reverse-consume/adjust flows, dual `stocks` + `products` cache eviction, zero-stock response for active products without an inventory row |
| **Cart** | `cart/` | Redis hash-backed cart (`cart:{userId}`), typed `JacksonJsonRedisSerializer<CartItem>`, server-authoritative `BigDecimal` pricing (`scale=2`, `HALF_UP`), validated `AddToCartRequest` (`1–10` and stock ceiling checks), `CUSTOMER`-only access |
| **Addresses** | `user/` | Customer address CRUD, default address management, soft delete, `CUSTOMER` role & ownership enforcement |
| **Orders** | `order/` | Checkout orchestration, `BigDecimal` totals, state machine (`CREATED` → `PAYMENT_PENDING` → `PAID` → `FULFILLED` / `PAYMENT_FAILED` / `CANCELLED` / `NOT_COMPLETED`), status timeline history, cancellation & stock restoration, payment retry, scheduled `AutoCancellService` |
| **Payments & Messaging** | `transaction/` | Asynchronous Kafka payment pipeline (`payment.requests` / `payment.results`), Transactional Outbox (`MessageRelayService`), `PaymentConsumer` result processing |
| **Admin** | `AdminController`, `OrderController`, `StockController`, `AuthController` | Payment monitoring, `@Valid` order status updates, stock adjustments, catalog CRUD, and user deactivation (`@PreAuthorize("hasRole('ADMIN')")`) |

---

## Spec-Driven Development (GitHub Spec Kit — Brownfield Policy)

The **core backend modules in this repository are already complete**, and the existing architecture/planning documents (`spring-boot-ecommerce-intern-project.md`, `react-client-plan.md`, `react-client-plan-en.md`) are preserved as-is.

- **Brownfield Rule:** Existing working backend modules (Cart, Address, Order, Payment, Stock, Admin, etc.) are not rewritten or re-documented from scratch. Changes are applied incrementally only where React Client integration or cross-repo analysis (`analyze`) requires API contract alignment, security/RBAC hardening, or bug fixes.
- **Governance & Spec-Per-Implementation Policy:** Every feature implementation aligned with the React Client follows strict 1-to-1 mapping (**1 Feature Implementation = 1 Branch = 1 Focused Spec Folder = 1 PR**) under `.specify/` and `specs/`:
  - **Constitution:** [.specify/memory/constitution.md](.specify/memory/constitution.md) (`v1.1.1` — Thin Controller, zero Repository in controllers, `204 No Content` on DELETE, DTO boundary, `BigDecimal` precision, transactional/idempotent flows, zero PII logging, mandatory tests)
  - **Phase 1 Baseline — Auth & RBAC:** [specs/001-auth-rbac/](specs/001-auth-rbac/) (`spec.md`, `plan.md`, `data-model.md`, `contracts/rest-api.md`, `tasks.md`)
  - **Phase 2 Baseline — Product Catalog & Detail (2.1–2.5):** [specs/002-product-catalog/](specs/002-product-catalog/) (`spec.md`, `plan.md`, `data-model.md`, `contracts/rest-api.md`, `tasks.md`)
  - **Phase 3.1 — Cart Page Support (`003-cart-page`):** [specs/003-cart-page/](specs/003-cart-page/) (`spec.md`, `plan.md`, `data-model.md`, `contracts/rest-api.md`, `tasks.md`)

---

## Local Setup & Running

### 1. Start Infrastructure Services (PostgreSQL 17, Redis 7, Kafka)
```bash
docker compose up -d
```

### 2. Configure Required Environment Variables
`SPRING_DATASOURCE_PASSWORD` and `JWT_SECRET` have no fallback defaults in `application.properties` (the application fails fast on startup if either is missing). For local development, `application.properties` automatically loads a git-ignored `.env` file via `spring.config.import=optional:file:.env[.properties]`:
```bash
cp .env.example .env
# Edit .env with your local PostgreSQL password and a generated Base64 JWT_SECRET
```

### 3. Run the Application
```bash
./mvnw spring-boot:run
```
- **API Base URI:** `http://localhost:8080/api/v1`
- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`

### 4. Environment Variables Reference (`.env.example`)
- `SPRING_DATASOURCE_PASSWORD` *(required)* — PostgreSQL password
- `JWT_SECRET` *(required)* — Base64-encoded HMAC key (`>= 256-bit`, e.g., `openssl rand -base64 48`)
- `APP_REFRESH_COOKIE_SECURE` — Set to `true` in production (`HTTPS`, default: `false`)
- `APP_CORS_ALLOWED_ORIGINS` — Comma-separated allowed origins (default: `http://localhost:5173`)
- `SPRING_JPA_SHOW_SQL` — Set to `false` in production (default: `true`)

---

## Build & Test Commands

```bash
# Clean compile (main + test sources)
./mvnw clean test-compile

# Run all unit & WebMvc tests (no external DB required — 174 tests)
./mvnw test -Dtest='!EcommerceApplicationTests'

# Run full test suite (requires PostgreSQL, Redis, and Kafka running)
./mvnw test
```
