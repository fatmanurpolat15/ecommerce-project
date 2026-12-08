# REST API Contract: Foundation, Authentication & RBAC (Backend)

**Feature**: `001-auth-rbac` | **Version**: `v1` (`/api/v1`) | **Date**: 2026-12-07  
**Spec**: [spec.md](../spec.md) | **Plan**: [plan.md](../plan.md) | **Data Model**: [data-model.md](../data-model.md)  
**Cross-Repo Alignment**: 100% aligned with Client contract `ecommerce-client/specs/001-auth-rbac/contracts/rest-api.md`.

---

## 1. Transport, Auth & Cookie Conventions

- **Base URI**: `/api/v1` (`${api.base-uri}`)
- **Content-Type**: `application/json` for all JSON request/response payloads; plain text (`text/plain;charset=UTF-8`) for existing string confirmations (`register`, `logout`, `admin/dashboard`, `deleteUser`).
- **Stateless Bearer Auth**: Protected endpoints require header:
  ```http
  Authorization: Bearer <jwt_access_token>
  ```
  - Access JWT lifetime: default `15` minutes (`900000` ms, `jwt.access-expiration-ms`).
  - Claims: `sub` (normalized lowercase email), `role` (`CUSTOMER` | `ADMIN`), `iat`, `exp`.
- **Refresh Session Cookie (`Set-Cookie`)**:
  - Name: `refreshToken`
  - Attributes on issue (`/login`, `/refresh`): `HttpOnly; SameSite=Strict; Path=/api/v1/auth; Max-Age=2592000` (+ `Secure` when `app.refresh-cookie-secure=true`, mandatory in production).
  - Attributes on clear (`/logout`): `refreshToken=; HttpOnly; SameSite=Strict; Path=/api/v1/auth; Max-Age=0` (+ `Secure` matching environment).
- **CORS**:
  - Allowed Origins: configured via `app.cors.allowed-origins` (default `http://localhost:5173`).
  - Allowed Methods: `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`.
  - Allowed Headers: `Authorization`, `Content-Type`.
  - Allow Credentials: `true`.

---

## 2. Standardized Error Envelope (`ErrorResponse`)

All `4xx` and `5xx` error responses (including Spring Security `401` and `403` filter-level rejections once remediated) MUST return:

```json
{
  "status": 401,
  "message": "Invalid email or password",
  "timestamp": "2026-12-07T18:30:00.123456"
}
```

| HTTP Status | Meaning | Typical Triggers in `001-auth-rbac` |
|-------------|---------|-------------------------------------|
| `400 Bad Request` | Validation or malformed payload error | Missing/invalid email, blank name/password, password violating `6–72` + uppercase/digit/special rules, unreadable JSON, invalid path param type |
| `401 Unauthorized` | Missing, invalid, expired, or deactivated credentials | Wrong email/password, soft-deleted user login, missing/unknown/revoked/expired/deleted-user refresh cookie, missing/expired/corrupt/deleted-user Bearer JWT on protected route |
| `403 Forbidden` | Authenticated user lacks required role | `CUSTOMER` calling `ADMIN`-only endpoint, or `ADMIN` calling `CUSTOMER`-only shopping endpoint (`/cart`, customer `/orders`, `/addresses`) |
| `404 Not Found` | Target active resource not found | `ADMIN` deactivating a non-existent or already-deactivated user ID |
| `409 Conflict` | Resource state / uniqueness invariant violation | Duplicate email registration (active or permanently reserved deactivated email), `ADMIN` self-deactivation, deactivating the last active `ADMIN` |
| `500 Internal Server Error` | Sanitized unexpected server error | Unhandled internal failure (`message`: `"An unexpected error occurred"`, zero stack/PII leakage) |

---

## 3. Phase 1 Authentication & Identity Endpoints

### 3.1 `POST /api/v1/auth/register`

Creates a new active `CUSTOMER` account.

- **Auth**: Public (`permitAll`)
- **Request Body** (`RegisterRequest`, `application/json`):
  ```json
  {
    "email": "shopper@example.com",
    "password": "Password1!",
    "name": "Jane Doe"
  }
  ```
- **Normalization & Validation Constraints**:
  - `email`: trimmed and lowercased (`Locale.ROOT`) prior to validation & lookup; `@NotBlank`, `@Email`.
  - `password`: `@NotBlank`, `6–72` chars, ≥ 1 uppercase letter (`\p{Lu}`), ≥ 1 digit (`\p{Nd}`), ≥ 1 special character (`[^\p{L}\p{N}\s]`).
  - `name`: trimmed; `@NotBlank`.
- **Responses**:
  - `200 OK` (`text/plain`): `"User registered successfully"`
  - `400 Bad Request` (`ErrorResponse`): Field validation failure(s) (e.g., `"password: ..."`).
  - `409 Conflict` (`ErrorResponse`): `"Email already registered"` (both active and permanently reserved deactivated emails).
  - `500 Internal Server Error` (`ErrorResponse`): `"An unexpected error occurred"`.

---

### 3.2 `POST /api/v1/auth/login`

Authenticates an active `CUSTOMER` or `ADMIN` account, returning an access JWT and setting the `HttpOnly` refresh cookie.

- **Auth**: Public (`permitAll`)
- **Request Body** (`LoginRequest`, `application/json`):
  ```json
  {
    "email": "shopper@example.com",
    "password": "Password1!"
  }
  ```
- **Normalization & Validation Constraints**:
  - `email`: trimmed and lowercased (`Locale.ROOT`); `@NotBlank`, `@Email`.
  - `password`: `@NotBlank`.
- **Responses**:
  - `200 OK` (`LoginResponse`, `application/json`) + `Set-Cookie: refreshToken=<raw>; Path=/api/v1/auth; Max-Age=2592000; HttpOnly; SameSite=Strict[; Secure]`:
    ```json
    {
      "id": 1,
      "token": "eyJhbGciOiJIUzI1NiJ9...",
      "email": "shopper@example.com",
      "name": "Jane Doe",
      "role": "CUSTOMER"
    }
    ```
  - `400 Bad Request` (`ErrorResponse`): Missing/malformed email or blank password.
  - `401 Unauthorized` (`ErrorResponse`): `"Invalid email or password"` (uniform across unknown email, wrong password, and soft-deactivated account).
  - `500 Internal Server Error` (`ErrorResponse`): `"An unexpected error occurred"`.

---

### 3.3 `POST /api/v1/auth/refresh`

Rotates a valid, active refresh session cookie into a fresh short-lived access JWT and a new single-use refresh cookie.

- **Auth**: Public (`permitAll`); requires `Cookie: refreshToken=<raw>` (sent automatically with `withCredentials: true`)
- **Request Body**: Empty (`{}` or none)
- **Responses**:
  - `200 OK` (`RefreshResponse`, `application/json`) + rotated `Set-Cookie: refreshToken=<new_raw>; Path=/api/v1/auth; Max-Age=2592000; HttpOnly; SameSite=Strict[; Secure]`:
    ```json
    {
      "token": "eyJhbGciOiJIUzI1NiJ9..."
    }
    ```
  - `401 Unauthorized` (`ErrorResponse`):
    - Missing/blank cookie: `"Refresh token missing"`
    - Unknown, already-revoked, or deactivated-user token: `"Invalid refresh token"` (deactivated-user token is revoked atomically)
    - Expired token: `"Refresh token expired"` (expired token is marked `revoked = true` atomically)
  - `500 Internal Server Error` (`ErrorResponse`): `"An unexpected error occurred"`.

---

### 3.4 `POST /api/v1/auth/logout`

Revokes the presented refresh session (if active) and clears the `refreshToken` cookie idempotently.

- **Auth**: Public (`permitAll`); optional `Cookie: refreshToken=<raw>`
- **Request Body**: Empty
- **Responses**:
  - `200 OK` (`text/plain`) + `Set-Cookie: refreshToken=; Path=/api/v1/auth; Max-Age=0; HttpOnly; SameSite=Strict[; Secure]`:
    `"Logged out successfully"` (succeeds idempotently even if cookie is missing, unknown, or already revoked).
  - `500 Internal Server Error` (`ErrorResponse`): `"An unexpected error occurred"`.

---

### 3.5 `GET /api/v1/auth/me`

Returns the authoritative profile of the currently authenticated active user.

- **Auth**: Authenticated (`CUSTOMER` or `ADMIN`, Bearer JWT required)
- **Responses**:
  - `200 OK` (`UserResponse`, `application/json`):
    ```json
    {
      "id": 1,
      "email": "shopper@example.com",
      "name": "Jane Doe",
      "role": "CUSTOMER"
    }
    ```
  - `401 Unauthorized` (`ErrorResponse`): Missing, malformed, invalid-signature, expired Bearer JWT, or token referencing a soft-deactivated user (triggers Client silent refresh).
  - `500 Internal Server Error` (`ErrorResponse`): `"An unexpected error occurred"`.

---

### 3.6 `GET /api/v1/auth/admin/dashboard`

Administrative verification endpoint confirming `ADMIN` privilege enforcement.

- **Auth**: `ADMIN` only (`@PreAuthorize("hasRole('ADMIN')")`)
- **Responses**:
  - `200 OK` (`text/plain`): `"Welcome to admin dashboard"`
  - `401 Unauthorized` (`ErrorResponse`): Unauthenticated / invalid or expired JWT.
  - `403 Forbidden` (`ErrorResponse`): `"Access denied"` (for `CUSTOMER` role).

---

### 3.7 `DELETE /api/v1/auth/users/{id}`

Soft-deactivates an active user account and atomically revokes all active refresh sessions for that user.

- **Auth**: `ADMIN` only (`@PreAuthorize("hasRole('ADMIN')")`)
- **Path Parameters**: `id` (`Long`, positive numeric user identifier)
- **Business Rules**:
  - Target user must exist and be active (`deleted = false`).
  - Acting `ADMIN` cannot deactivate their own account (`409 Conflict`).
  - Cannot deactivate the last remaining active `ADMIN` account (`409 Conflict`).
  - Deactivated account's email remains permanently reserved (`users.email` unique constraint).
- **Responses**:
  - `204 No Content` (empty body)
  - `400 Bad Request` (`ErrorResponse`): Invalid non-numeric `id` path parameter.
  - `401 Unauthorized` (`ErrorResponse`): Unauthenticated / invalid or expired JWT.
  - `403 Forbidden` (`ErrorResponse`): `"Access denied"` (for `CUSTOMER` role).
  - `404 Not Found` (`ErrorResponse`): `"User not found"` (non-existent or already deactivated).
  - `409 Conflict` (`ErrorResponse`): `"Administrators cannot deactivate their own account"` or `"Cannot deactivate the last active administrator"`.
  - `500 Internal Server Error` (`ErrorResponse`): `"An unexpected error occurred"`.

> **Current-Code Delta**: `AuthController` currently binds `@DeleteMapping("/{id}")` (`DELETE /api/v1/auth/{id}`). No client calls this endpoint yet; `tasks.md` tracks aligning `AuthController` to expose `DELETE /api/v1/auth/users/{id}` (retaining `/{id}` as a deprecated alias or documenting the non-breaking transition per Backend Constitution Principle V).

---

## 4. Cross-Domain RBAC Authorization Matrix

| Access Tier | HTTP Method & Path | Controller / Config | Guest | `CUSTOMER` | `ADMIN` |
|-------------|--------------------|---------------------|-------|------------|---------|
| **Public** | `POST /api/v1/auth/{register,login,refresh,logout}` | `AuthController` / `SecurityConfig` | `200`* | `200`* | `200`* |
| **Public** | `GET /api/v1/categories`, `/categories/**` | `CategoryController` / `SecurityConfig` | `200` | `200` | `200` |
| **Public** | `GET /api/v1/products`, `/products/**` | `ProductController` / `SecurityConfig` | `200` | `200` | `200` |
| **Public** | `GET /api/v1/stocks`, `/stocks/**` | `StockController` / `SecurityConfig` | `200` | `200` | `200` |
| **Public** | `GET /swagger-ui/**`, `/v3/api-docs/**`, `/swagger-ui.html` | `SecurityConfig` / `OpenApiConfig` | `200` | `200` | `200` |
| **Any Authenticated** | `GET /api/v1/auth/me` | `AuthController` | `401` | `200` | `200` |
| **`CUSTOMER` Only** | `GET /api/v1/cart`, `POST /api/v1/cart/items`, `PUT/DELETE /api/v1/cart/items/{productId}` | `CartController` | `401` | `200`/`204` | `403` |
| **`CUSTOMER` Only** | `POST /api/v1/orders/checkout`, `GET /api/v1/orders`, `GET /api/v1/orders/{orderId}`, `PATCH /api/v1/orders/{orderId}/cancel`, `POST /api/v1/orders/{orderId}/retry-payment` | `OrderController` *(delta: add `CUSTOMER` guard)* | `401` | `200` | `403` |
| **`CUSTOMER` Only** | `POST/GET /api/v1/addresses`, `GET/DELETE /api/v1/addresses/{addressId}`, `PUT /api/v1/addresses/{addressId}/default` | `AddressController` *(delta: add `CUSTOMER` guard)* | `401` | `200`/`204` | `403` |
| **`ADMIN` Only** | `GET /api/v1/auth/admin/dashboard` | `AuthController` | `401` | `403` | `200` |
| **`ADMIN` Only** | `DELETE /api/v1/auth/users/{id}` | `AuthController` *(delta: path + self/last-admin guards)* | `401` | `403` | `204` |
| **`ADMIN` Only** | `PATCH /api/v1/orders/{orderId}/status` | `OrderController` *(delta: add `@Valid`)* | `401` | `403` | `200` |
| **`ADMIN` Only** | `GET /api/v1/admin/orders/{orderId}/payments`, `GET /api/v1/admin/payments`, `/api/v1/admin/**` | `AdminController` / `SecurityConfig` | `401` | `403` | `200` |
| **`ADMIN` Only** | `GET /api/v1/transactions/**` | `SecurityConfig` | `401` | `403` | `200` |
| **`ADMIN` Only** | `POST/PUT/DELETE /api/v1/categories/**` | `CategoryController` | `401` | `403` | `200`/`204` |
| **`ADMIN` Only** | `POST/PUT/DELETE/PATCH /api/v1/products/**` | `ProductController` | `401` | `403` | `200`/`204` |
| **`ADMIN` Only** | `PUT /api/v1/stocks/{productId}` | `StockController` | `401` | `403` | `200` |

\* Subject to valid payload/credentials (`400`/`401`/`409` on invalid inputs).

---

## 5. Current-Code Deltas Tracked for `tasks.md`

| # | Area | Current Code Behavior | Target Contract Behavior |
|---|------|-----------------------|--------------------------|
| D1 | `SecurityConfig` error handling | No custom `AuthenticationEntryPoint` or `AccessDeniedHandler` (returns `403` empty body for anonymous calls) | Custom `RestAuthenticationEntryPoint` (`401` JSON `ErrorResponse`) & `RestAccessDeniedHandler` (`403` JSON `ErrorResponse`) |
| D2 | `JwtAuthenticationFilter` | `ExpiredJwtException`/`JwtException`/`UsernameNotFoundException` propagate uncaught (`500`) | Caught safely, `SecurityContextHolder.clearContext()`, delegated to `401` JSON `ErrorResponse` |
| D3 | `RegisterRequest` / `LoginRequest` / `AuthService` | Only password length `6–72`; no complexity check; no email trim+lowercase normalization | `6–72` + uppercase + digit + special char on register; trim+lowercase email normalization on register & login |
| D4 | `OrderController` & `AddressController` | Customer endpoints allow `ADMIN`; `OrderController#updateOrderStatus` omits `@Valid` | Strict `@PreAuthorize("hasRole('CUSTOMER')")` on customer endpoints; `@Valid` added to `updateOrderStatus` |
| D5 | `AuthController` (`/me`, `deleteUser`) | Injects `UserRepository` directly in `/me`; maps `DELETE /api/v1/auth/{id}` | Delegate `/me` to `AuthService.getCurrentUser`; expose `DELETE /api/v1/auth/users/{id}` (with non-breaking alias/migration note) |
| D6 | `AuthService#deleteUser` | Allows self-deactivation and deleting last active `ADMIN` | Reject both with `AdminDeactivationNotAllowedException` -> `409 Conflict` |
| D7 | `AuthService#refresh` | Does not check `refreshToken.getUser().isDeleted()` | Revoke token & throw `InvalidCredentialsException` (`401`) if user is soft-deleted |
| D8 | `CustomUserDetailsService` | Includes raw email in `UsernameNotFoundException` message | Sanitize to `"User not found"` (zero PII) |
| D9 | `application.properties` / `SecurityConfig` | Hardcoded local `jwt.secret`, `app.refresh-cookie-secure=false`, hardcoded CORS origin | Env-driven placeholders with safe local defaults |
