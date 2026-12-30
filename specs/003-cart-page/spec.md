# Feature Specification: Cart Page Backend Support (`003-cart-page`)

**Feature Branch**: `cart-page`  
**Created**: 2026-12-27  
**Status**: Ready for Implementation  
**Scope**: Backend REST API enrichment, batch read performance, mutation sync responses, stale-item retention semantics, and checkout inactive-product safety guard for Phase 3.1 (Cart Page). Zero database schema changes (`Flyway` migrations untouched).

---

## Clarifications

All five cross-repo architectural decisions are finalized and locked:

1. **A1 — Additive Backward-Compatible Cart DTO Enrichment**: Redis storage remains lean (`CartItem` keeps `productId`, `name`, `price`, `quantity`; `RedisConfig` disables `FAIL_ON_UNKNOWN_PROPERTIES`). On read, `CartService` enriches items live from PostgreSQL using batch queries (products with eager category fetch + batch inventory lookup — zero N+1 queries, zero stale stock/image/active state). HTTP responses expose enriched `CartItemResponse` entries inside `Map<Long, CartItemResponse> items` alongside `subtotal`, `totalPrice`, `currency`, and `totalItemCount` on `CartResponse`.
2. **A2 — Unavailable, Out-of-Stock & Insufficient-Stock Cart Items**: Soft-deleted (`deleted = true`) or missing products are pruned from Redis and omitted from `GET /api/v1/cart`. Inactive (`active = false`), out-of-stock (`availableQuantity == 0`), and insufficient-stock (`quantity > availableQuantity`) items are **RETAINED** in the cart response with live `active` and `availableQuantity` fields so the storefront can display warning badges and block checkout until resolved. To preserve domain safety, `OrderService.checkout` MUST explicitly reject any cart containing an inactive product (`ProductNotFoundException` → `404 Not Found`) before reserving stock or creating an order.
3. **A3 — Checkout Navigation Target (Client Scope)**: The client's checkout CTA navigates to a customer-protected `/checkout` placeholder route; no checkout endpoint changes are required beyond the inactive-product safety guard in `OrderService.checkout`.
4. **A4 — Navbar Live Cart Counter Badge Support**: `CartResponse.totalItemCount` provides the authoritative total item quantity across all returned cart entries so the client can hydrate and synchronize the Navbar cart counter badge in one payload.
5. **A5 — Mutation Sync Strategy**: `POST /api/v1/cart/items` and `PUT /api/v1/cart/items/{productId}` return `200 OK` with the updated `CartResponse` in a single round-trip. `PUT /api/v1/cart/items/{productId}` returns `404 Not Found` (`ProductNotFoundException("Product not found in cart")`) if the product is absent from the customer's cart. `DELETE /api/v1/cart/items/{productId}` remains empty-body `204 No Content` (`ResponseEntity<Void>`) per Backend Constitution Principle V.

---

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Retrieve Live-Enriched Cart Summary (Priority: P1) 🎯 MVP

An authenticated customer retrieves their shopping cart and receives every retained item with authoritative live product metadata (name, unit price, line total, image URL, category name, currency, live stock count, active status) plus authoritative cart totals (`subtotal`, `totalPrice`, `currency`, `totalItemCount`), calculated with exact decimal precision and loaded via batch database queries.

**Why this priority**: The Cart Page cannot display product thumbnails, categories, live stock limits, line totals, or the Navbar cart badge without an enriched, authoritative `GET /api/v1/cart` response.

**Independent Test**: Seed Redis cart entries for a customer covering active in-stock, inactive, out-of-stock, insufficient-stock, and soft-deleted products; invoke `GET /api/v1/cart` and verify batch query counts (no N+1), pruning of soft-deleted/missing items only, retention of inactive/out-of-stock/insufficient-stock items with accurate live flags, and exact `BigDecimal` scale-2 (`HALF_UP`) arithmetic.

**Acceptance Scenarios**:

1. **Given** a customer has active products in Redis with stale names/prices, **When** `GET /api/v1/cart` is called, **Then** the response returns `200 OK` with live PostgreSQL `name`, `price` (scale 2, `HALF_UP`), `lineTotal`, `imageUrl`, `categoryName`, `currency`, `availableQuantity`, `active = true`, `subtotal`, `totalPrice`, `currency`, and `totalItemCount`.
2. **Given** a customer has an empty Redis cart, **When** `GET /api/v1/cart` is called, **Then** the response returns `200 OK` with `items: {}`, `subtotal: 0.00`, `totalPrice: 0.00`, `currency: "TRY"`, `totalItemCount: 0`, without querying product or inventory tables.
3. **Given** a customer's Redis cart contains a soft-deleted product (`deleted = true`) and a missing product ID, **When** `GET /api/v1/cart` is called, **Then** both entries are removed from Redis and omitted from `items`.
4. **Given** a customer's Redis cart contains an inactive product (`active = false`), an out-of-stock product (`availableQuantity == 0`), or an item with `quantity > availableQuantity`, **When** `GET /api/v1/cart` is called, **Then** those entries remain in Redis and are returned in `items` with their live `active` and `availableQuantity` values.
5. **Given** a cart contains multiple products, **When** `GET /api/v1/cart` is called, **Then** product + category records are fetched in a single batch query and inventory records are fetched in a single batch query (zero per-item N+1 queries and zero lazy-loading failures).

---

### User Story 2 - Single-Round-Trip Cart Mutations & Stale-Row Guard (Priority: P1)

When an authenticated customer adds an item (`POST /api/v1/cart/items`) or updates an item's quantity (`PUT /api/v1/cart/items/{productId}?quantity={q}`), the backend validates stock, active state, cart membership, and quantity limits (`1..10`), persists the updated lean item in Redis, and returns the updated enriched `CartResponse` in one response. Removing an item (`DELETE /api/v1/cart/items/{productId}`) returns empty-body `204 No Content`.

**Why this priority**: Returning updated `CartResponse` on add/update keeps the Cart Page and Navbar badge synchronized in a single network call while explicit `404` on missing cart rows prevents silent no-op updates on stale clients.

**Independent Test**: Execute `POST /api/v1/cart/items`, `PUT /api/v1/cart/items/{productId}?quantity=3`, `PUT` on a product absent from the cart, and `DELETE /api/v1/cart/items/{productId}` via MockMvc and unit tests, verifying exact HTTP statuses, response DTO payloads, and error envelopes.

**Acceptance Scenarios**:

1. **Given** an active in-stock product, **When** a `CUSTOMER` calls `POST /api/v1/cart/items` with a valid `AddToCartRequest`, **Then** the response returns `200 OK` with the updated `CartResponse` reflecting the accumulated quantity, `lineTotal`, `subtotal`, `totalPrice`, and `totalItemCount`.
2. **Given** an active in-stock product already in the customer's cart, **When** a `CUSTOMER` calls `PUT /api/v1/cart/items/{productId}?quantity={q}` with `1 <= q <= min(10, availableQuantity)`, **Then** Redis is updated, TTL is refreshed, and `200 OK` returns the updated `CartResponse`.
3. **Given** an active in-stock product NOT present in the customer's cart, **When** a `CUSTOMER` calls `PUT /api/v1/cart/items/{productId}?quantity=2`, **Then** the backend throws `ProductNotFoundException("Product not found in cart")` and returns `404 Not Found` with standard `ErrorResponse`.
4. **Given** a customer cart contains an item, **When** `DELETE /api/v1/cart/items/{productId}` is called, **Then** the item is removed from Redis and `204 No Content` with an empty body is returned.
5. **Given** an `ADMIN` or unauthenticated caller targets any `/api/v1/cart` endpoint, **When** the request is processed, **Then** `403 Forbidden` or `401 Unauthorized` JSON `ErrorResponse` is returned and `CartService` is never invoked.

---

### User Story 3 - Checkout Safety Against Retained Inactive Items (Priority: P2)

Because `GET /api/v1/cart` retains inactive (`active = false`) items so the Cart Page can warn the customer, `OrderService.checkout` MUST prevent any direct checkout API call from creating an order or reserving stock when the customer's cart contains an inactive product.

**Why this priority**: Retaining inactive items in `CartResponse` without guarding `OrderService.checkout` would open a domain loophole allowing direct API callers to purchase deactivated products.

**Independent Test**: Mock `cartService.getCart(userId)` returning a cart with one active item and one inactive item (`active = false`), invoke `orderService.checkout(userId)`, and assert `ProductNotFoundException` is thrown with zero calls to `stockService.reserveStock`, `orderRepository.save`, or `cartService.clearCart`.

**Acceptance Scenarios**:

1. **Given** a customer's cart contains at least one item with `active = false`, **When** `OrderService.checkout` runs, **Then** it throws `ProductNotFoundException` before reserving stock, creating an order, or clearing the cart.
2. **Given** a customer's cart contains only active items with sufficient stock, **When** `OrderService.checkout` runs, **Then** it reserves stock, persists `Order` and `OrderItem` rows using authoritative scale-2 `BigDecimal` prices, and clears the cart as before.

---

### Edge Cases

- **Missing inventory row for a retained product**: `availableQuantity` defaults to `0` (never throws NPE or 500 during `GET /api/v1/cart`).
- **Null `imageUrl` or blank `currency` on a product**: `imageUrl` is serialized as `null`; `currency` defaults to `"TRY"`.
- **Legacy Redis `CartItem` JSON containing `@class` or only 4 fields**: Deserializes cleanly via `RedisConfig` (`FAIL_ON_UNKNOWN_PROPERTIES` disabled) and `toCartItem` fallback without breaking existing sessions.
- **Quantity update targeting `quantity > availableQuantity > 0`**: Rejected with `InsufficientStockException` (`400 Bad Request`). Reducing directly to `quantity <= availableQuantity` succeeds with `200 OK`.
- **Quantity update targeting `< 1` or `> 10`**: Rejected with `CartQuantityLimitException` (`400 Bad Request`) before touching Redis or DB.
- **Invalid/missing `quantity` query param on `PUT`**: Handled by `GlobalExceptionHandler` (`MissingServletRequestParameterException` / `MethodArgumentTypeMismatchException` → `400 Bad Request`).
- **PII protection**: No user email, name, or token ever appears in exception messages or log statements (`UserNotFoundException("User not found")`).

---

## Requirements *(mandatory)*

### Functional Requirements (EARS Format)

- **BE-FR-001**: The system MUST keep the Redis cart hash payload (`cart:{userId}`) lean using `CartItem(productId, name, price, quantity)` so existing Redis entries remain backward-compatible with zero Redis migration and zero Flyway DB schema changes.
- **BE-FR-002**: WHEN `GET /api/v1/cart` is requested by an authenticated `CUSTOMER`, the system MUST batch-load all referenced non-deleted `Product` entities with their `Category` eagerly fetched in a single query (`ProductRepository.findByIdInAndDeletedFalse`) and batch-load all referenced `Inventory` rows in a single query (`InventoryRepository.findByProductIdIn`).
- **BE-FR-003**: WHEN a Redis cart entry references a product that does not exist or has `deleted = true`, the system MUST delete that entry from the user's Redis cart hash and exclude it from `CartResponse.items`.
- **BE-FR-004**: WHILE a cart entry references an existing non-deleted product that is inactive (`active = false`), out of stock (`availableQuantity == 0`), or has insufficient stock (`quantity > availableQuantity`), the system MUST retain that entry in Redis and return it in `CartResponse.items` with live `active` and `availableQuantity` values.
- **BE-FR-005**: The system MUST return every item in `CartResponse.items` as an immutable `CartItemResponse` record containing `productId`, `name`, `price`, `quantity`, `lineTotal`, `imageUrl`, `categoryName`, `currency`, `availableQuantity`, and `active`, using live PostgreSQL values and `BigDecimal` scale `2` with `RoundingMode.HALF_UP`.
- **BE-FR-006**: The system MUST return `CartResponse` as an immutable Java record containing `items` (`Map<Long, CartItemResponse>`), `subtotal` (`BigDecimal`, scale `2`, `HALF_UP`), `totalPrice` (`BigDecimal`, scale `2`, `HALF_UP`, equal to `subtotal`), `currency` (first item's non-blank currency or `"TRY"`), and `totalItemCount` (sum of `quantity` across all returned items).
- **BE-FR-007**: WHEN a customer's Redis cart is empty, `CartService.getCart` MUST return `CartResponse({}, 0.00, 0.00, "TRY", 0)` without querying `ProductRepository` or `InventoryRepository`.
- **BE-FR-008**: WHEN `POST /api/v1/cart/items` succeeds for an authenticated `CUSTOMER`, the system MUST persist the authoritative `CartItem` in Redis, refresh the 7-day TTL, and return `200 OK` with the updated enriched `CartResponse`.
- **BE-FR-009**: WHEN `PUT /api/v1/cart/items/{productId}?quantity={q}` succeeds for an authenticated `CUSTOMER`, the system MUST validate `1 <= q <= 10`, product existence/active state, inventory availability (`q <= availableQuantity`), and presence of `productId` in the customer's cart, persist the updated `CartItem` in Redis, refresh the 7-day TTL, and return `200 OK` with the updated enriched `CartResponse`.
- **BE-FR-010**: IF `PUT /api/v1/cart/items/{productId}?quantity={q}` is invoked for a `productId` that is not currently present in the customer's Redis cart hash, THEN the system MUST throw `ProductNotFoundException("Product not found in cart")` yielding HTTP `404 Not Found` with standard `ErrorResponse`.
- **BE-FR-011**: WHEN `DELETE /api/v1/cart/items/{productId}` succeeds for an authenticated `CUSTOMER`, the system MUST remove the item from Redis, refresh TTL, and return HTTP `204 No Content` with an empty response body.
- **BE-FR-012**: IF a customer invokes `OrderService.checkout` while any item in their cart has `active = false`, THEN the system MUST throw `ProductNotFoundException` before reserving any stock, saving an order, or clearing the cart.
- **BE-FR-013**: The system MUST keep `CartController` as a thin HTTP adapter delegating all business logic and repository access exclusively to `CartService`, enforcing `@PreAuthorize("hasRole('CUSTOMER')")`, and never exposing JPA entities or PII in responses, exceptions, or logs.

---

## Success Criteria *(mandatory)*

- **BE-SC-001**: `GET /api/v1/cart` executes at most 2 database queries regardless of cart size (1 batch product+category query + 1 batch inventory query), and 0 database queries when the cart is empty.
- **BE-SC-002**: All monetary fields (`price`, `lineTotal`, `subtotal`, `totalPrice`) across all cart endpoints maintain exact `BigDecimal` scale `2` (`RoundingMode.HALF_UP`) with zero floating-point drift across precision edge cases (`19.99 * 3 = 59.97`, `59999.99 * 2 = 119999.98`, `19.995` rounding to `20.00`).
- **BE-SC-003**: 100% of `/api/v1/cart` endpoints conform strictly to `contracts/rest-api.md` (status codes, DTO JSON schema, RBAC `401`/`403`, error envelopes, and `204 No Content` on `DELETE`).
- **BE-SC-004**: `OrderService.checkout` rejects 100% of carts containing inactive items without mutating inventory, orders, or Redis cart state.
- **BE-SC-005**: `./mvnw test` passes with zero failures or skipped tests, with automated JUnit 5 / MockMvc tests covering all 13 functional requirements (`BE-FR-001`..`BE-FR-013`).

---

## Assumptions

- Existing Flyway migrations (`products.currency`, `products.image_url`, `products.active`, `products.deleted`, `inventory.available_quantity`) already store every column required for cart enrichment; zero schema changes are needed.
- Currency across catalog products defaults to `"TRY"`. Multi-currency conversion is out of scope for `003-cart-page`.
- Shipping fees, promo codes, and tax lines are out of scope for `003-cart-page` (`totalPrice == subtotal`).
