# Data Model: Cart Page Backend (`003-cart-page`)

**Feature Branch**: `cart-page`  
**Date**: 2026-12-27  
**Database Schema Changes**: **NONE** (Zero Flyway migrations modified or added; `spring.jpa.hibernate.ddl-auto=validate` remains satisfied).

---

## 1. Ephemeral Redis Persistence Model (Unchanged)

Stored in Redis Hash under key `cart:{userId}` with hash field `String.valueOf(productId)` and TTL `Duration.ofDays(7)`.

### `CartItem` (`com.fatmanur.ecommerce.cart.dto.CartItem`)

| Field | Java Type | Nullable | Constraints | Notes |
|-------|-----------|----------|-------------|-------|
| `CartItem.productId` | `Long` | No | `> 0` | Product primary key; matches Redis hash field key |
| `CartItem.name` | `String` | No | Non-blank | Cached snapshot; overwritten on read from live `Product.name` |
| `CartItem.price` | `BigDecimal` | No | `>= 0`, scale `2`, `RoundingMode.HALF_UP` | Cached snapshot; overwritten on read from live `Product.price` |
| `CartItem.quantity` | `int` | No | `1 <= quantity <= 10` | Authoritative cart quantity stored per user/product |

> **Compatibility**: `RedisConfig` configures `JacksonJsonRedisSerializer<>(mapper, CartItem.class)` with `DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES` disabled. Keeping `CartItem` unchanged guarantees zero deserialization breaks for live Redis sessions.

---

## 2. HTTP Request DTOs

### `AddToCartRequest` (`com.fatmanur.ecommerce.cart.dto.AddToCartRequest`, existing)

| Field | Java Type | Nullable | Constraints |
|-------|-----------|----------|-------------|
| `AddToCartRequest.productId` | `Long` | No | `@NotNull`, `@Positive` (`>= 1`) |
| `AddToCartRequest.quantity` | `int` | No | `@Min(1)`, `@Max(10)` |

### `PUT /api/v1/cart/items/{productId}?quantity={q}` Parameters

| Parameter | Java Type | Nullable | Constraints |
|-----------|-----------|----------|-------------|
| `UpdateCartQuantity.productId` | `Long` | No | Positive path variable (`>= 1`); must exist in PostgreSQL (`deleted=false, active=true`) and in user's Redis cart hash |
| `UpdateCartQuantity.quantity` | `int` | No | Required query param; `1 <= quantity <= 10` and `quantity <= availableQuantity` |

---

## 3. HTTP Response DTOs (Java `record`s)

### `CartItemResponse` (`com.fatmanur.ecommerce.cart.dto.CartItemResponse`, NEW)

| Field | Java Type | Nullable | Constraints & Derivation |
|-------|-----------|----------|--------------------------|
| `CartItemResponse.productId` | `Long` | No | `> 0`; from `Product.id` / `CartItem.productId` |
| `CartItemResponse.name` | `String` | No | Live `Product.name` |
| `CartItemResponse.price` | `BigDecimal` | No | Live `Product.price.setScale(2, RoundingMode.HALF_UP)` |
| `CartItemResponse.quantity` | `int` | No | `1 <= quantity <= 10`; from Redis `CartItem.quantity` |
| `CartItemResponse.lineTotal` | `BigDecimal` | No | `price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP)` |
| `CartItemResponse.imageUrl` | `String` | Yes | Live `Product.imageUrl` (`null` allowed) |
| `CartItemResponse.categoryName` | `String` | No | Live `Product.category.getName()` (empty string fallback only if category absent in unit mock) |
| `CartItemResponse.currency` | `String` | No | Live `Product.currency` when non-blank, otherwise `"TRY"` |
| `CartItemResponse.availableQuantity` | `int` | No | `>= 0`; live `Inventory.availableQuantity`, or `0` if no inventory row exists |
| `CartItemResponse.active` | `boolean` | No | Live `Product.isActive()` |

### `CartResponse` (`com.fatmanur.ecommerce.cart.dto.CartResponse`, UPDATED)

| Field | Java Type | Nullable | Constraints & Derivation |
|-------|-----------|----------|--------------------------|
| `CartResponse.items` | `Map<Long, CartItemResponse>` | No | `LinkedHashMap` keyed by `productId`; empty map `{}` when cart has no retained items |
| `CartResponse.subtotal` | `BigDecimal` | No | Sum of `CartItemResponse.lineTotal` across all returned entries in `items`, scale `2`, `RoundingMode.HALF_UP`; `0.00` when empty |
| `CartResponse.totalPrice` | `BigDecimal` | No | Equals `CartResponse.subtotal` (scale `2`, `RoundingMode.HALF_UP`); `0.00` when empty |
| `CartResponse.currency` | `String` | No | Non-blank ISO 4217 currency of first returned item in `items`, or `"TRY"` when empty |
| `CartResponse.totalItemCount` | `int` | No | `>= 0`; sum of `CartItemResponse.quantity` across all returned entries in `items`; `0` when empty |

---

## 4. Read-Time Item Disposition Rules (`CartService.getCart`)

| Product / Inventory Live State | Redis Action | Included in `CartResponse.items`? | Checkout Allowed (`OrderService.checkout`)? |
|--------------------------------|--------------|-----------------------------------|----------------------------------------------|
| Missing from DB or `deleted = true` | Delete from `cart:{userId}` | No (omitted) | N/A (pruned) |
| `deleted = false` & `active = false` | Retain | Yes (`active = false`) | **NO** — throws `ProductNotFoundException` (`404`) |
| `deleted = false` & `active = true` & `availableQuantity == 0` | Retain | Yes (`availableQuantity = 0`) | **NO** — `reserveStock` throws `InsufficientStockException` (`400`) |
| `deleted = false` & `active = true` & `0 < availableQuantity < quantity` | Retain | Yes (`availableQuantity < quantity`) | **NO** — `reserveStock` throws `InsufficientStockException` (`400`) |
| `deleted = false` & `active = true` & `quantity <= availableQuantity` | Retain | Yes (`active = true`, sufficient stock) | Yes |

---

## 5. Referenced Existing JPA Entities (Read-Only, Unmodified Schema)

- `Product` (`products` table): `id`, `name`, `price`, `currency`, `imageUrl`, `category` (`@ManyToOne(fetch = LAZY)` — fetched via `@EntityGraph(attributePaths = "category")` in `ProductRepository.findByIdInAndDeletedFalse`), `deleted`, `active`.
- `Category` (`categories` table): `id`, `name`.
- `Inventory` (`inventory` table): `product`, `availableQuantity` — batch-fetched via existing `InventoryRepository.findByProductIdIn(Collection<Long>)`.
