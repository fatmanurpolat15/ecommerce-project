# REST API Contract: Cart Page (`003-cart-page`)

**Feature Branch**: `cart-page`  
**Contract Version**: `1.0.0` (Additive, backward-compatible `/api/v1/cart` contract)  
**Date**: 2026-12-27  
**Base URL**: `/api/v1` (Backend `${api.base-uri}`, Client `VITE_API_URL ?? "/api/v1"`)  
**Parity**: This contract is identical across Backend (`ecommerce/specs/003-cart-page/contracts/rest-api.md`) and Client (`ecommerce-client/specs/003-cart-page/contracts/rest-api.md`).

---

## 1. Authentication, Authorization & Error Envelope

- **Authentication**: Stateless JWT Bearer access token (`Authorization: Bearer <token>`).
- **Authorization**: All `/api/v1/cart` endpoints require `@PreAuthorize("hasRole('CUSTOMER')")`.
  - Unauthenticated requests → `401 Unauthorized` (JSON `ErrorResponse`, `message: "Authentication required"`).
  - Authenticated `ADMIN` requests → `403 Forbidden` (JSON `ErrorResponse`, `message: "Access denied"`).
- **Resource Scoping**: Every operation resolves the authenticated user exclusively from the JWT principal (`UserDetails.getUsername()` → `userId`). Client-supplied user IDs are never accepted.
- **Standard Error Envelope (`ErrorResponse` / `ApiErrorResponse`)**:

```json
{
  "status": 400,
  "message": "Insufficient stock for requested quantity",
  "timestamp": "2026-12-27T17:30:00.123456"
}
```

| Field | Type | Description |
|-------|------|-------------|
| `status` | `integer` | HTTP status code (`400`, `401`, `403`, `404`, `409`, `500`) |
| `message` | `string` | Technical/domain error message (never contains PII, tokens, or stack traces) |
| `timestamp` | `string` (ISO-8601) | Server timestamp when the error occurred |

---

## 2. Shared Response Schemas

### 2.1 `CartResponse`

```json
{
  "items": {
    "1": {
      "productId": 1,
      "name": "MacBook Pro 14",
      "price": 59999.99,
      "quantity": 2,
      "lineTotal": 119999.98,
      "imageUrl": "https://cdn.example.com/macbook-pro-14.jpg",
      "categoryName": "Bilgisayar",
      "currency": "TRY",
      "availableQuantity": 5,
      "active": true
    }
  },
  "subtotal": 119999.98,
  "totalPrice": 119999.98,
  "currency": "TRY",
  "totalItemCount": 2
}
```

#### Empty Cart Example

```json
{
  "items": {},
  "subtotal": 0.00,
  "totalPrice": 0.00,
  "currency": "TRY",
  "totalItemCount": 0
}
```

| Field | JSON Type | Nullable | Constraints & Semantics |
|-------|-----------|----------|-------------------------|
| `items` | `object` (`Map<Long, CartItemResponse>` / `Record<string, CartItem>`) | No | JSON object keyed by stringified `productId` (`"1"`, `"42"`). Preserves insertion order (`LinkedHashMap`). Empty object `{}` when cart has no items. |
| `subtotal` | `number` (`BigDecimal`, scale `2`, `HALF_UP`) | No | Authoritative sum of `lineTotal` across all returned entries in `items`. `0.00` when empty. |
| `totalPrice` | `number` (`BigDecimal`, scale `2`, `HALF_UP`) | No | Authoritative grand total; equals `subtotal` in `003-cart-page` (no shipping/tax/discount). `0.00` when empty. |
| `currency` | `string` (ISO 4217) | No | Currency code of the first returned item if non-blank, otherwise `"TRY"`. |
| `totalItemCount` | `integer` (`>= 0`) | No | Sum of `quantity` across all returned entries in `items`. `0` when empty. |

### 2.2 `CartItemResponse` (`CartItem` on Client)

| Field | JSON Type | Nullable | Constraints & Semantics |
|-------|-----------|----------|-------------------------|
| `productId` | `integer` (`Long` / `number`, `> 0`) | No | Unique product identifier matching the map key. |
| `name` | `string` | No | Live authoritative product name from PostgreSQL `Product.name`. |
| `price` | `number` (`BigDecimal`, scale `2`, `HALF_UP`) | No | Live authoritative unit price from PostgreSQL `Product.price`. |
| `quantity` | `integer` (`1..10`) | No | Quantity currently stored in the customer's cart. |
| `lineTotal` | `number` (`BigDecimal`, scale `2`, `HALF_UP`) | No | Live authoritative `price * quantity` rounded with `HALF_UP` to scale `2`. |
| `imageUrl` | `string \| null` | Yes | Live product image URL from PostgreSQL `Product.imageUrl`, or `null`. |
| `categoryName` | `string` | No | Live category name from PostgreSQL `Product.category.name`. |
| `currency` | `string` (ISO 4217) | No | Live currency code from PostgreSQL `Product.currency` (defaults to `"TRY"` if blank). |
| `availableQuantity` | `integer` (`>= 0`) | No | Live available inventory count from PostgreSQL `Inventory.availableQuantity` (`0` if no inventory row exists). |
| `active` | `boolean` | No | Live active flag from PostgreSQL `Product.active`. |

---

## 3. Endpoints

### 3.1 `GET /api/v1/cart` — Retrieve Enriched Customer Cart

- **Auth**: `Bearer <JWT>` with role `CUSTOMER`.
- **Request Parameters / Body**: None.
- **Behavior**:
  - Reads the customer's cart hash (`cart:{userId}`) from Redis.
  - Enriches all items live from PostgreSQL using batch queries (1 product query with category fetch + 1 inventory query; zero N+1 queries).
  - **Deleted / Missing Products**: Items whose product no longer exists or has `deleted = true` are pruned from Redis and omitted from `items`.
  - **Inactive / Out-of-Stock / Insufficient-Stock Products**: Items with `active = false`, `availableQuantity == 0`, or `quantity > availableQuantity` are **RETAINED** in Redis and returned in `items` with their live `active` and `availableQuantity` flags so the client can render clear warning badges and block checkout until resolved.
  - Refreshes cart Redis TTL (`7 days`) when cart entries exist.
- **Responses**:
  - `200 OK` — `application/json` — `CartResponse`.
  - `401 Unauthorized` — Missing/invalid JWT (`ErrorResponse`).
  - `403 Forbidden` — Authenticated as `ADMIN` (`ErrorResponse`).
  - `404 Not Found` — Authenticated user record missing or soft-deleted (`ErrorResponse`).
  - `500 Internal Server Error` — Unexpected server error (`ErrorResponse`, sanitized message `"An unexpected error occurred"`).

---

### 3.2 `POST /api/v1/cart/items` — Add Product to Cart

- **Auth**: `Bearer <JWT>` with role `CUSTOMER`.
- **Request Body (`application/json`, `AddToCartRequest`)**:

```json
{
  "productId": 1,
  "quantity": 2
}
```

| Field | Type | Validation Constraints |
|-------|------|------------------------|
| `productId` | `integer` (`Long`) | `@NotNull`, `@Positive` (`>= 1`) |
| `quantity` | `integer` (`int`) | `@Min(1)`, `@Max(10)` |

- **Behavior**:
  - Validates product exists, `deleted = false`, and `active = true`.
  - Validates inventory exists with `availableQuantity > 0`.
  - Computes `newQuantity = existingCartQuantity + request.quantity`.
  - Validates `newQuantity <= 10` and `newQuantity <= availableQuantity`.
  - Persists authoritative item (`productId`, `name`, `price` scale 2 `HALF_UP`, `newQuantity`) in Redis (`cart:{userId}`), refreshes 7-day TTL, and returns the updated enriched `CartResponse` in a single round-trip.
- **Responses**:
  - `200 OK` — `application/json` — Updated `CartResponse`.
  - `400 Bad Request` — Validation error (`MethodArgumentNotValidException`), malformed JSON (`HttpMessageNotReadableException`), cumulative quantity > 10 (`CartQuantityLimitException`), or out of stock / insufficient stock (`InsufficientStockException`).
  - `401 Unauthorized` — Missing/invalid JWT (`ErrorResponse`).
  - `403 Forbidden` — Authenticated as `ADMIN` (`ErrorResponse`).
  - `404 Not Found` — Product not found, soft-deleted, or inactive (`ProductNotFoundException`), or user not found (`UserNotFoundException`).
  - `500 Internal Server Error` — Unexpected server error (`ErrorResponse`).

---

### 3.3 `PUT /api/v1/cart/items/{productId}?quantity={q}` — Update Cart Item Quantity

- **Auth**: `Bearer <JWT>` with role `CUSTOMER`.
- **Path Parameters**:
  - `productId` (`Long`, required, positive integer).
- **Query Parameters**:
  - `quantity` (`int`, required, `1 <= quantity <= 10`).
- **Behavior**:
  - Validates `1 <= quantity <= 10` (else `CartQuantityLimitException` → `400`).
  - Validates product exists, `deleted = false`, and `active = true` (else `ProductNotFoundException("Product not found")` → `404`).
  - Validates inventory exists with `availableQuantity > 0` and `quantity <= availableQuantity` (else `InsufficientStockException` → `400`).
  - Validates `productId` is currently present in the customer's Redis cart hash (else `ProductNotFoundException("Product not found in cart")` → `404`).
  - Persists updated authoritative `CartItem` in Redis (`cart:{userId}`), refreshes 7-day TTL, and returns the updated enriched `CartResponse` in a single round-trip.
  - **Client Decrement Clamp Rule**: When `quantity > availableQuantity > 0`, clicking decrement (`-`) sends `quantity = Math.max(1, Math.min(item.quantity - 1, item.availableQuantity))` so a single click brings the item within valid stock and succeeds with `200 OK`.
- **Responses**:
  - `200 OK` — `application/json` — Updated `CartResponse`.
  - `400 Bad Request` — Missing `quantity` param (`MissingServletRequestParameterException`), invalid parameter type (`MethodArgumentTypeMismatchException`), `quantity < 1` or `quantity > 10` (`CartQuantityLimitException`), or out of stock / `quantity > availableQuantity` (`InsufficientStockException`).
  - `401 Unauthorized` — Missing/invalid JWT (`ErrorResponse`).
  - `403 Forbidden` — Authenticated as `ADMIN` (`ErrorResponse`).
  - `404 Not Found` — Product not found / soft-deleted / inactive (`ProductNotFoundException`), product not present in user's cart (`ProductNotFoundException("Product not found in cart")`), or user not found (`UserNotFoundException`).
  - `409 Conflict` — Concurrency conflict if surfaced (`ErrorResponse`).
  - `500 Internal Server Error` — Unexpected server error (`ErrorResponse`).

---

### 3.4 `DELETE /api/v1/cart/items/{productId}` — Remove Item from Cart

- **Auth**: `Bearer <JWT>` with role `CUSTOMER`.
- **Path Parameters**:
  - `productId` (`Long`, required, positive integer).
- **Behavior**:
  - Removes `productId` from the customer's Redis cart hash (`cart:{userId}`) and refreshes TTL (idempotent if item was already absent).
  - Returns empty-body **`204 No Content`** per Backend Constitution Principle V.
  - Client MUST call `GET /api/v1/cart` after `204 No Content` to resynchronize authoritative cart totals, items, and Navbar badge count.
- **Responses**:
  - `204 No Content` — Empty body.
  - `400 Bad Request` — Invalid `productId` type (`MethodArgumentTypeMismatchException`).
  - `401 Unauthorized` — Missing/invalid JWT (`ErrorResponse`).
  - `403 Forbidden` — Authenticated as `ADMIN` (`ErrorResponse`).
  - `404 Not Found` — User not found (`UserNotFoundException`).
  - `500 Internal Server Error` — Unexpected server error (`ErrorResponse`).

---

## 4. Client Resynchronization & Checkout Safety Contract

1. **Single Round-Trip Mutations**: `POST /api/v1/cart/items` and `PUT /api/v1/cart/items/{productId}` return the updated `CartResponse` directly; the client applies it immediately to cart view state and Navbar badge count without an extra `GET /api/v1/cart`.
2. **Delete Resync**: After `DELETE /api/v1/cart/items/{productId}` returns `204 No Content`, the client calls `GET /api/v1/cart` to refresh cart items, totals, and Navbar badge count.
3. **Conflict/Validation Error Resync**: When `PUT /api/v1/cart/items/{productId}` or `DELETE /api/v1/cart/items/{productId}` fails with HTTP `400`, `404`, or `409`, the client displays a localized error toast via `apiErrorMessage` and calls `GET /api/v1/cart` to resynchronize with live backend stock/product state.
4. **Backend Checkout Safety Guard (`OrderService.checkout`)**: Because `GET /api/v1/cart` now retains `active = false` items, `OrderService.checkout` MUST reject any cart containing an inactive item with `ProductNotFoundException` (`404 Not Found`) before reserving stock or creating an order (out-of-stock / insufficient-stock items continue to be rejected by `stockService.reserveStock` with `InsufficientStockException` → `400 Bad Request`).
