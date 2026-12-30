# Implementation Plan: Cart Page Backend Support (`003-cart-page`)

**Branch**: `cart-page` | **Date**: 2026-12-27 | **Spec**: [spec.md](./spec.md)  
**Input**: Feature specification from `/specs/003-cart-page/spec.md`

---

## Summary

Enrich the Backend `/api/v1/cart` REST contract additively so the Cart Page receives live product metadata (`imageUrl`, `categoryName`, `currency`, `availableQuantity`, `active`, `lineTotal`) and cart aggregates (`subtotal`, `totalPrice`, `currency`, `totalItemCount`) via batch PostgreSQL queries (zero N+1), while keeping Redis storage (`CartItem`) lean and backward-compatible. Return updated `CartResponse` directly from `POST /api/v1/cart/items` and `PUT /api/v1/cart/items/{productId}`, reject `PUT` updates for items absent from the customer's cart with `404 Not Found`, preserve `204 No Content` on `DELETE`, retain inactive/out-of-stock/insufficient-stock items in `GET /api/v1/cart`, and add an explicit inactive-item safety guard in `OrderService.checkout`.

---

## Technical Context

**Language/Version**: Java 17  
**Primary Dependencies**: Spring Boot 4.1.0, Spring Web MVC, Spring Data JPA, Spring Data Redis, Spring Security, Jakarta Validation, Lombok, SpringDoc OpenAPI 3.0.3  
**Storage**: PostgreSQL 17 (read-only queries, **ZERO Flyway migrations**), Redis 7 (`RedisTemplate<String, CartItem>` with `cart:{userId}` hash and 7-day TTL)  
**Testing**: JUnit 5, Mockito, Spring Boot `@WebMvcTest` (`spring-boot-starter-webmvc-test`, `spring-boot-starter-security-test`, `spring-boot-starter-validation-test`), executed via `./mvnw test`  
**Target Platform**: JVM / Linux & macOS server  
**Project Type**: Modular monolith REST API (`com.fatmanur.ecommerce.<domain>`)  
**Performance Goals**: Constant `<= 2` DB queries per non-empty `GET /api/v1/cart` (0 DB queries when empty); single round-trip mutation sync on `POST` and `PUT`  
**Constraints**: Zero Flyway schema changes, zero `float`/`double` monetary calculations, zero entity exposure in controller signatures, zero PII in logs/exceptions  
**Scale/Scope**: Touches `cart`, `product` (repository method only), and `order` (`OrderService.checkout` guard) modules + unit/controller tests

---

## Constitution Check

*GATE: Evaluated against E-Commerce Backend Constitution v1.1.1 before implementation.*

| Principle | Compliance | Plan Verification |
|-----------|------------|-------------------|
| **I. Layered Modular Architecture & DTO-Only Controller Boundary** | PASS | `CartController` stays a thin adapter delegating strictly to `CartService` with zero repository dependencies. Only immutable Java `record` DTOs (`AddToCartRequest`, `CartItemResponse`, `CartResponse`) cross the HTTP boundary. |
| **II. Exact Monetary Precision** | PASS | Every monetary field (`price`, `lineTotal`, `subtotal`, `totalPrice`) uses `BigDecimal` with explicit `setScale(2, RoundingMode.HALF_UP)`. Zero `float`/`double` usage. Prices are always sourced authoritatively from PostgreSQL `Product.price`. |
| **III. Transactional Integrity, Concurrency Safety & Idempotency** | PASS | `OrderService.checkout` remains `@Transactional` and guards against inactive items *before* calling `stockService.reserveStock`. `DELETE /api/v1/cart/items/{productId}` remains idempotent. |
| **IV. Zero PII, Secret & Token Exposure** | PASS | No emails, names, or tokens logged or placed in exception messages (`"User not found"`, `"Product not found"`, `"Product not found in cart"`). |
| **V. Explicit REST API Contracts & Standardized Errors** | PASS | Contract locked in `contracts/rest-api.md` (100% parity with Client). `DELETE` stays `204 No Content` (`ResponseEntity<Void>`). Zero raw `text/plain` responses. `@PreAuthorize("hasRole('CUSTOMER')")` enforced. |
| **VI. Mandatory Automated Testing** | PASS | Comprehensive JUnit 5 tests in `CartServiceTest`, `CartControllerTest`, `OrderServiceTest` (checkout inactive guard), plus compile/contract updates to `RbacAuthorizationTest` and `GlobalExceptionHandlerTest` verified via `./mvnw test`. |

**Gate Result**: PASS (zero violations, zero deviations).

---

## Detailed Design

### 1. Repository Batch Query (`ProductRepository.java`)
- Add:
  ```java
  @EntityGraph(attributePaths = "category")
  List<Product> findByIdInAndDeletedFalse(Collection<Long> ids);
  ```
- Reuses existing `InventoryRepository.findByProductIdIn(Collection<Long> productIds)`.
- Guarantees eager `Category` loading (no `LazyInitializationException`) in 1 SQL query.

### 2. DTO Layer (`com.fatmanur.ecommerce.cart.dto`)
- Keep `CartItem` (`Long productId, String name, BigDecimal price, int quantity`) **unchanged** for Redis persistence.
- Add `CartItemResponse` record (`productId`, `name`, `price`, `quantity`, `lineTotal`, `imageUrl`, `categoryName`, `currency`, `availableQuantity`, `active`).
- Update `CartResponse` record to `(Map<Long, CartItemResponse> items, BigDecimal subtotal, BigDecimal totalPrice, String currency, int totalItemCount)`.

### 3. Service Layer (`CartService.java`)
- **`getCart(Long userId)`**:
  1. Read Redis hash entries `redisTemplate.opsForHash().entries(key)`.
  2. Parse valid `CartItem` entries preserving order (`List<CartItem>`). If none, return empty `CartResponse(Map.of(), ZERO, ZERO, DEFAULT_CURRENCY, 0)` immediately (0 DB queries).
  3. Collect unique `productIds`.
  4. Batch-load products via `productRepository.findByIdInAndDeletedFalse(productIds)` into `Map<Long, Product>`.
  5. Batch-load inventories via `inventoryRepository.findByProductIdIn(productIds)` into `Map<Long, Integer>` (`inv -> inv.getProduct().getId()`, `Inventory::getAvailableQuantity`).
  6. Iterate parsed items:
     - If `product == null` (missing or `deleted = true`): delete `cartItem.productId().toString()` from Redis hash and omit from response.
     - Otherwise (whether `active = true` or `active = false`, whether in stock or out/insufficient stock):
       - Compute `unitPrice = product.getPrice().setScale(2, RoundingMode.HALF_UP)`.
       - Compute `lineTotal = unitPrice.multiply(BigDecimal.valueOf(cartItem.quantity())).setScale(2, RoundingMode.HALF_UP)`.
       - Resolve `currency` (non-blank `product.getCurrency()`, else `"TRY"`), `categoryName` (`product.getCategory() != null ? product.getCategory().getName() : ""`), `availableQuantity = stockByProductId.getOrDefault(product.getId(), 0)`.
       - Put `CartItemResponse` into `LinkedHashMap<Long, CartItemResponse> items`.
       - Accumulate `subtotal` (scale 2, `HALF_UP`) and `totalItemCount += cartItem.quantity()`.
  7. Resolve cart-level `currency` = first returned item's currency if non-empty, else `"TRY"`.
  8. Refresh Redis TTL `redisTemplate.expire(key, CART_TTL)`.
  9. Return `new CartResponse(items, subtotal, subtotal, cartCurrency, totalItemCount)`.
- **`addItem(String userEmail, AddToCartRequest request)` / `addItem(Long userId, AddToCartRequest request)`**:
  - Change return type from `void` to `CartResponse`.
  - Keep existing validation (active non-deleted product, inventory > 0, `newQuantity <= 10`, `newQuantity <= availableQuantity`), write lean `CartItem`, refresh TTL, and return `getCart(userId)`.
- **`updateQuantity(String userEmail, Long productId, int quantity)` / `updateQuantity(Long userId, Long productId, int quantity)`**:
  - Change return type from `void` to `CartResponse`.
  - Keep validation order: quantity range (`1..10`), product active & non-deleted, inventory > 0 & `quantity <= availableQuantity`.
  - Read existing item from Redis hash: if `existingItem == null`, throw `new ProductNotFoundException("Product not found in cart")` (`404 Not Found`).
  - Write updated lean `CartItem`, refresh TTL, and return `getCart(userId)`.
- **`removeItem(...)`**:
  - Keeps `void` return type, deletes hash field, refreshes TTL.

### 4. Controller Layer (`CartController.java`)
- `GET /api/v1/cart` → `ResponseEntity<CartResponse>` (`200 OK`).
- `POST /api/v1/cart/items` → `ResponseEntity<CartResponse>` (`200 OK`), returns `cartService.addItem(user.getUsername(), request)`.
- `PUT /api/v1/cart/items/{productId}?quantity={q}` → `ResponseEntity<CartResponse>` (`200 OK`), returns `cartService.updateQuantity(user.getUsername(), productId, quantity)`.
- `DELETE /api/v1/cart/items/{productId}` → `ResponseEntity<Void>` (`204 No Content`), unchanged.

### 5. Checkout Safety Guard (`OrderService.java`)
- Update `checkout(Long userId)` to consume `CartItemResponse` from `cart.items().entrySet()`.
- Before the `stockService.reserveStock` loop, validate every `CartItemResponse`:
  ```java
  for (CartItemResponse cartItem : cart.items().values()) {
      if (!cartItem.active()) {
          throw new ProductNotFoundException("Product is no longer available");
      }
  }
  ```
- Also filter `.filter(Product::isActive)` when fetching `Product` during `OrderItem` creation as defense-in-depth.

---

## Project Structure

### Documentation (this feature)

```text
specs/003-cart-page/
├── spec.md              # Backend EARS specification & clarified decisions
├── plan.md              # This implementation plan
├── data-model.md        # Redis model vs HTTP DTOs & disposition matrix
├── contracts/
│   └── rest-api.md      # Locked REST API contract (100% parity with Client)
└── tasks.md             # Dependency-ordered Backend SWE + QA tasks
```

### Source Code (affected files)

```text
src/main/java/com/fatmanur/ecommerce/
├── cart/
│   ├── controller/CartController.java          # MODIFIED: POST & PUT return CartResponse
│   ├── dto/CartItem.java                       # UNCHANGED (lean Redis model)
│   ├── dto/CartItemResponse.java               # NEW: enriched item response record
│   ├── dto/CartResponse.java                   # MODIFIED: Map<Long, CartItemResponse>, subtotal, totalPrice, currency, totalItemCount
│   └── service/CartService.java                # MODIFIED: batch queries, retain inactive/OOS, return CartResponse, 404 on missing cart item
├── product/
│   └── repository/ProductRepository.java       # MODIFIED: add @EntityGraph findByIdInAndDeletedFalse
└── order/
    └── service/OrderService.java               # MODIFIED: use CartItemResponse & guard against inactive cart items

src/test/java/com/fatmanur/ecommerce/
├── auth/security/RbacAuthorizationTest.java    # MODIFIED: update CartResponse constructor args
├── cart/
│   ├── controller/CartControllerTest.java      # MODIFIED: verify POST/PUT CartResponse, PUT 404/400/403/401, DELETE 204
│   └── service/CartServiceTest.java            # MODIFIED: verify batch queries, enrichment, inactive retention, PUT missing-item 404, BigDecimal precision
├── handler/GlobalExceptionHandlerTest.java     # VERIFIED/UPDATED: ensure CartService stubs match CartResponse return type
└── order/
    └── service/OrderServiceTest.java           # NEW: verify checkout rejects inactive cart items & succeeds for active in-stock carts
```

---

## Complexity Tracking

No Constitution violations or architectural exceptions. Zero new dependencies and zero database migrations.
