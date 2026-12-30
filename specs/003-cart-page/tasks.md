# Tasks: Cart Page Backend Support (`003-cart-page`)

**Input**: Design documents from `/specs/003-cart-page/`  
**Prerequisites**: `spec.md`, `plan.md`, `data-model.md`, `contracts/rest-api.md`  
**Constraint**: Zero Flyway database migrations. All tasks MUST preserve Backend Constitution v1.1.1.

---

## Phase 1: Foundational DTOs & Batch Repository Query (Backend SWE)

**Purpose**: Establish enriched HTTP response DTOs and batch DB lookup without touching Redis persistence or Flyway schema.

- [x] T001 [P] Create immutable `CartItemResponse` record in `src/main/java/com/fatmanur/ecommerce/cart/dto/CartItemResponse.java` implementing all fields and constraints defined in `data-model.md` (`CartItemResponse.productId`, `CartItemResponse.name`, `CartItemResponse.price`, `CartItemResponse.quantity`, `CartItemResponse.lineTotal`, `CartItemResponse.imageUrl`, `CartItemResponse.categoryName`, `CartItemResponse.currency`, `CartItemResponse.availableQuantity`, `CartItemResponse.active`) (`BE-FR-005`)
- [x] T002 [P] Add `@EntityGraph(attributePaths = "category") List<Product> findByIdInAndDeletedFalse(Collection<Long> ids)` to `src/main/java/com/fatmanur/ecommerce/product/repository/ProductRepository.java` for single-query batch product + category loading (`BE-FR-002`)
- [x] T003 Update `CartResponse` record in `src/main/java/com/fatmanur/ecommerce/cart/dto/CartResponse.java` per `data-model.md` (`CartResponse.items`, `CartResponse.subtotal`, `CartResponse.totalPrice`, `CartResponse.currency`, `CartResponse.totalItemCount`), keeping `CartItem` (`CartItem.productId`, `CartItem.name`, `CartItem.price`, `CartItem.quantity`) unchanged in `src/main/java/com/fatmanur/ecommerce/cart/dto/CartItem.java` (`BE-FR-001`, `BE-FR-006`)

**Checkpoint**: DTO records and batch repository method compile cleanly; Redis `CartItem` untouched.

---

## Phase 2: User Story 1 — Enriched Batch Cart Read (Priority: P1) 🎯 MVP (Backend SWE)

**Goal**: `GET /api/v1/cart` returns live-enriched `CartResponse` with constant `<= 2` DB queries, pruning only missing/deleted products and retaining inactive/out-of-stock/insufficient-stock items.

**Independent Test**: `CartServiceTest` verifies batch calls (`findByIdInAndDeletedFalse` + `findByProductIdIn`), zero DB queries on empty cart, pruning vs. retention matrix, and exact `BigDecimal` scale-2 (`HALF_UP`) math.

- [x] T004 [US1] Refactor `CartService.getCart(Long userId)` in `src/main/java/com/fatmanur/ecommerce/cart/service/CartService.java` to short-circuit empty carts (0 DB queries), batch-fetch products via `ProductRepository.findByIdInAndDeletedFalse` and inventories via `InventoryRepository.findByProductIdIn`, prune only missing/deleted products from Redis, retain inactive/out-of-stock/insufficient-stock items, and compute authoritative `CartItemResponse` (`CartItemResponse.price`, `CartItemResponse.lineTotal`, `CartItemResponse.imageUrl`, `CartItemResponse.categoryName`, `CartItemResponse.currency`, `CartItemResponse.availableQuantity`, `CartItemResponse.active`) and `CartResponse` (`CartResponse.items`, `CartResponse.subtotal`, `CartResponse.totalPrice`, `CartResponse.currency`, `CartResponse.totalItemCount`) per `data-model.md` (`BE-FR-002`, `BE-FR-003`, `BE-FR-004`, `BE-FR-005`, `BE-FR-006`, `BE-FR-007`)

**Checkpoint**: `GET /api/v1/cart` serves live enriched cart state with zero N+1 queries.

---

## Phase 3: User Story 2 — Single-Round-Trip Cart Mutations & Stale-Row Guard (Priority: P1) (Backend SWE)

**Goal**: `POST /api/v1/cart/items` and `PUT /api/v1/cart/items/{productId}` return updated `CartResponse` (`200 OK`); `PUT` rejects items absent from cart with `404 Not Found`; `DELETE` stays `204 No Content`.

**Independent Test**: `CartServiceTest` and `CartControllerTest` confirm all mutation return payloads, validation constraints, `404` missing-cart-item handling, RBAC (`401`/`403`), and `204 No Content` on `DELETE`.

- [x] T005 [US2] Update `CartService.addItem` and `CartService.updateQuantity` in `src/main/java/com/fatmanur/ecommerce/cart/service/CartService.java` to return `CartResponse` (calling `getCart(userId)` after Redis persistence), enforce `AddToCartRequest.productId`, `AddToCartRequest.quantity`, `UpdateCartQuantity.productId`, and `UpdateCartQuantity.quantity` constraints from `data-model.md`, throw `ProductNotFoundException("Product not found in cart")` when `updateQuantity` targets a `productId` absent from Redis, and preserve `removeItem` idempotency (`BE-FR-008`, `BE-FR-009`, `BE-FR-010`, `BE-FR-011`)
- [x] T006 [US2] Update thin HTTP adapter `CartController` in `src/main/java/com/fatmanur/ecommerce/cart/controller/CartController.java` so `POST /api/v1/cart/items` and `PUT /api/v1/cart/items/{productId}` return `ResponseEntity<CartResponse>` (`200 OK`) while keeping `DELETE /api/v1/cart/items/{productId}` as `ResponseEntity<Void>` (`204 No Content`) and preserving `@PreAuthorize("hasRole('CUSTOMER')")` (`BE-FR-008`, `BE-FR-009`, `BE-FR-011`, `BE-FR-013`)

**Checkpoint**: All 4 `/api/v1/cart` endpoints conform strictly to `contracts/rest-api.md`.

---

## Phase 4: User Story 3 — Checkout Inactive-Item Safety Guard (Priority: P2) (Backend SWE)

**Goal**: Prevent `OrderService.checkout` from reserving stock or creating orders when a retained cart item is inactive (`active = false`).

**Independent Test**: `OrderServiceTest` verifies inactive item rejection (`ProductNotFoundException`) with zero stock/order/cart mutations, and confirms happy-path checkout still works with `CartItemResponse`.

- [x] T007 [US3] Update `OrderService.checkout(Long userId)` in `src/main/java/com/fatmanur/ecommerce/order/service/OrderService.java` to consume `CartItemResponse` from `CartResponse.items`, reject any item where `!cartItem.active()` with `ProductNotFoundException("Product is no longer available")` prior to `stockService.reserveStock`, and enforce `.filter(Product::isActive)` when loading `Product` entities for `OrderItem` creation (`BE-FR-012`)

**Checkpoint**: Backend production code is complete and compiles cleanly.

---

## Phase 5: Automated QA & Verification (Backend QA)

**Purpose**: Update existing test fixtures for the enriched `CartResponse` and add full unit/MockMvc coverage across all 13 requirements (`BE-FR-001`..`BE-FR-013`) and success criteria (`BE-SC-001`..`BE-SC-005`).

- [x] T008 [P] Update `CartResponse` constructor calls in `src/test/java/com/fatmanur/ecommerce/auth/security/RbacAuthorizationTest.java` and verify `CartService` exception stubs in `src/test/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandlerTest.java` compile and pass against the updated `CartService` method signatures (`BE-FR-006`, `BE-FR-013`)
- [x] T009 [P] [US1] [US2] Update and expand unit tests in `src/test/java/com/fatmanur/ecommerce/cart/service/CartServiceTest.java` covering: empty cart (0 DB queries), batch `findByIdInAndDeletedFalse` + `findByProductIdIn` invocation counts (zero N+1), soft-deleted/missing pruning vs. inactive/OOS/insufficient-stock retention, missing inventory row (`availableQuantity = 0`), `BigDecimal` scale-2 (`HALF_UP`) `lineTotal`/`subtotal`/`totalPrice` and `totalItemCount`, `addItem` and `updateQuantity` returning enriched `CartResponse`, `updateQuantity` throwing `ProductNotFoundException("Product not found in cart")` when item is absent from Redis, PII-free error messages, and `RedisConfig` legacy deserialization (`BE-FR-001`..`BE-FR-011`, `BE-SC-001`, `BE-SC-002`)
- [x] T010 [P] [US1] [US2] Update and expand MockMvc tests in `src/test/java/com/fatmanur/ecommerce/cart/controller/CartControllerTest.java` verifying full enriched JSON response fields (`items`, `lineTotal`, `imageUrl`, `categoryName`, `currency`, `availableQuantity`, `active`, `subtotal`, `totalPrice`, `totalItemCount`) on `GET`, `POST`, and `PUT`, `PUT` `400` (invalid/missing quantity, stock/limit error) and `404` (missing product or product not in cart), `DELETE` `204 No Content` empty body, and `401`/`403` RBAC enforcement (`BE-FR-005`, `BE-FR-006`, `BE-FR-008`..`BE-FR-011`, `BE-FR-013`, `BE-SC-003`)
- [x] T011 [P] [US3] Create `src/test/java/com/fatmanur/ecommerce/order/service/OrderServiceTest.java` verifying `OrderService.checkout` throws `ProductNotFoundException` when any cart item has `active = false` (asserting zero interactions with `stockService.reserveStock`, `orderRepository.save`, and `cartService.clearCart`) and succeeds when all cart items are active and in stock (`BE-FR-012`, `BE-SC-004`)
- [x] T012 Run `./mvnw test` and verify 100% passing test suite with zero failures, zero skipped tests, and zero Flyway migration changes (`BE-SC-005`)

---

## Dependencies & Execution Order

- **Phase 1**: `T001` and `T002` run in parallel; `T003` depends on `T001`.
- **Phase 2 (`US1`)**: `T004` depends on `T001`, `T002`, `T003`.
- **Phase 3 (`US2`)**: `T005` depends on `T004`; `T006` depends on `T005`.
- **Phase 4 (`US3`)**: `T007` depends on `T001`, `T003` (can run in parallel with `T005`/`T006`).
- **Phase 5 (QA)**: `T008`, `T009`, `T010`, `T011` can run in parallel once `T006` and `T007` are complete; `T012` runs last as the final build & test gate.
