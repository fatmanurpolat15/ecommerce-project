# REST API Contract: Product Catalog, Discovery & Product Detail (Phase 2)

**Feature**: `002-product-catalog` | **Base URL**: `/api/v1` | **Date**: 2026-12-07

**Alignment**: This contract is 100% synchronized with `ecommerce-client/specs/002-product-catalog/contracts/rest-api.md`. All endpoints return `application/json` (except `void` `200 OK` cart mutations).

---

## 1. Common Envelopes

### 1.1 `Page<T>` (Spring Data Pagination Envelope)

```json
{
  "content": [],
  "totalPages": 3,
  "totalElements": 26,
  "number": 0,
  "size": 12,
  "first": true,
  "last": false,
  "empty": false
}
```

### 1.2 `ErrorResponse` (Standardized Error Envelope)

Returned by `GlobalExceptionHandler` for all `4xx` and `5xx` responses (zero PII, zero stack traces):

```json
{
  "status": 400,
  "message": "Minimum price cannot be greater than maximum price",
  "timestamp": "2026-12-07T18:50:57.123456"
}
```

### 1.3 `ProductResponse`

```json
{
  "id": 1,
  "name": "MacBook Pro 14",
  "description": "M3 Pro, 18GB RAM, 512GB SSD",
  "price": 59999.99,
  "currency": "TRY",
  "imageUrl": null,
  "categoryName": "Bilgisayar",
  "active": true,
  "availableQuantity": 10
}
```

> **Delta vs. Current Code**: `availableQuantity` (`int`, defaulting to `0` when no `inventory` row exists) is added to `ProductResponse` in Phase 2 so catalog cards can render `"Tükendi"` / `"Out of Stock"` badges for active zero-stock products with zero N+1 requests.

---

## 2. Category Endpoints

### 2.1 `GET /api/v1/categories`

- **Auth**: Public (`permitAll`)
- **Behavior**: Returns all non-deleted (`deleted = false`) categories.
- **Response `200 OK`**: `CategoryResponse[]`

```json
[
  {
    "id": 1,
    "name": "Bilgisayar",
    "description": "Desktop ve Laptop"
  }
]
```

- **Status Codes**: `200 OK`, `500 Internal Server Error`

---

## 3. Product Catalog & Detail Endpoints

### 3.1 `GET /api/v1/products` *(Primary Unified Catalog Query)*

- **Auth**: Public (`permitAll`)
- **Behavior**:
  - Evaluates all provided filter parameters simultaneously (AND across filter dimensions, OR within `categoryIds`).
  - Always enforces `deleted = false AND active = true` (excludes soft-deleted and inactive products; retains active products with `availableQuantity = 0`).
  - Always orders newest-first (`id DESC`).
  - Batch-loads `availableQuantity` for the returned page in a single `inventory` `IN` query.

**Query Parameters** (all optional):

| Parameter | Type | Default | Constraints & Semantics |
|---|---|---|---|
| `q` | `String` | `null` | Case-insensitive substring match on `product.name`; trimmed; blank/whitespace ignored. Preferred parameter name. |
| `keyword` | `String` | `null` | Optional alias for `q` (used only when `q` is absent/blank). |
| `categoryIds` | `List<Long>` | `null` | Comma-separated or repeated positive IDs (`?categoryIds=1,2` or `?categoryIds=1&categoryIds=2`). Union (OR) match. Each ID must be `> 0`. |
| `categoryId` | `Long` | `null` | Legacy single-category alias (used only when `categoryIds` is absent/empty; must be `> 0`). |
| `minPrice` | `BigDecimal` | `null` | Optional inclusive lower bound (`price >= minPrice`). Must be `>= 0`. |
| `maxPrice` | `BigDecimal` | `null` | Optional inclusive upper bound (`price <= maxPrice`). Must be `>= 0`. If both `minPrice` and `maxPrice` are provided, `minPrice <= maxPrice`. |
| `page` | `int` | `0` | Zero-based page index. Must be `>= 0`. |
| `size` | `int` | `10` | Page size (storefront requests `size=12`). Must satisfy `1 <= size <= 50`. |

- **Response `200 OK`**: `Page<ProductResponse>`
- **Error Responses**:
  - `400 Bad Request` (`ErrorResponse`): `page < 0`, `size < 1`, `size > 50`, `minPrice < 0`, `maxPrice < 0`, `minPrice > maxPrice`, non-positive category ID, or type mismatch (e.g., `minPrice=abc`, `page=foo`).
  - `500 Internal Server Error` (`ErrorResponse`): unexpected failure.

---

### 3.2 `GET /api/v1/products/category/{categoryId}` *(Legacy Backward-Compatible)*

- **Auth**: Public (`permitAll`)
- **Path Parameters**: `categoryId` (`Long`, positive)
- **Query Parameters**: `page` (`int`, default `0`, `>= 0`), `size` (`int`, default `10`, `1..50`)
- **Behavior**: Delegates to unified catalog query with `categoryIds = [categoryId]` and `deleted = false AND active = true`, ordered `id DESC`.
- **Response `200 OK`**: `Page<ProductResponse>`
- **Error Responses**: `400 Bad Request` (non-numeric path ID, invalid `page`/`size`), `500 Internal Server Error`.

---

### 3.3 `GET /api/v1/products/search` *(Legacy Backward-Compatible)*

- **Auth**: Public (`permitAll`)
- **Query Parameters**:
  - `keyword` (`String`, **required** — missing triggers `MissingServletRequestParameterException` -> `400 Bad Request`)
  - `page` (`int`, default `0`, `>= 0`)
  - `size` (`int`, default `10`, `1..50`)
- **Behavior**: Delegates to unified catalog query with `q = keyword` and `deleted = false AND active = true`, ordered `id DESC`.
- **Response `200 OK`**: `Page<ProductResponse>`
- **Error Responses**: `400 Bad Request` (missing `keyword`, invalid `page`/`size`, type mismatch), `500 Internal Server Error`.

---

### 3.4 `GET /api/v1/products/price` *(Legacy Backward-Compatible)*

- **Auth**: Public (`permitAll`)
- **Query Parameters**:
  - `minPrice` (`BigDecimal`, **required**, `>= 0`)
  - `maxPrice` (`BigDecimal`, **required**, `>= 0`, `minPrice <= maxPrice`)
  - `categoryIds` (`List<Long>`, optional)
  - `categoryId` (`Long`, optional)
  - `page` (`int`, default `0`, `>= 0`)
  - `size` (`int`, default `10`, `1..50`)
- **Behavior**: Delegates to unified catalog query with `deleted = false AND active = true`, ordered `id DESC`.
- **Response `200 OK`**: `Page<ProductResponse>`
- **Error Responses**: `400 Bad Request` (missing `minPrice`/`maxPrice`, negative price, `minPrice > maxPrice`, invalid `page`/`size`, type mismatch), `500 Internal Server Error`.

---

### 3.5 `GET /api/v1/products/{id}`

- **Auth**: Public (`permitAll`)
- **Path Parameters**: `id` (`Long`)
- **Behavior**:
  - Returns any non-deleted (`deleted = false`) product—**including `active = false`** so direct product links can render `"Satışta Değil"` / `"Unavailable"`.
  - Populates `availableQuantity` (`0` if no `inventory` row exists).
  - Served from Redis `"products"` cache (`key = "#id"`), evicted on product and stock mutations.
- **Response `200 OK`**: `ProductResponse`
- **Error Responses**:
  - `400 Bad Request` (`ErrorResponse`): non-numeric `{id}` (`"Invalid parameter: id"`).
  - `404 Not Found` (`ErrorResponse`): product does not exist or `deleted = true` (`"Product not found"`).
  - `500 Internal Server Error` (`ErrorResponse`).

---

## 4. Stock Endpoints

### 4.1 `GET /api/v1/stocks/{productId}`

- **Auth**: Public (`permitAll`)
- **Path Parameters**: `productId` (`Long`)
- **Behavior**:
  - If `inventory` row exists, returns persisted stock quantities.
  - If no `inventory` row exists AND product exists with `deleted = false`, returns `200 OK` with `{ "id": null, "productId": <id>, "availableQuantity": 0, "reservedQuantity": 0 }`.
  - Otherwise throws `StockNotFoundException` (`404 Not Found`).
- **Response `200 OK`**: `StockResponse`

```json
{
  "id": 1,
  "productId": 1,
  "availableQuantity": 10,
  "reservedQuantity": 0
}
```

- **Error Responses**: `400 Bad Request` (non-numeric `{productId}`), `404 Not Found`, `500 Internal Server Error`.

---

### 4.2 `PUT /api/v1/stocks/{productId}` *(Admin Mutation Affecting Catalog Cache)*

- **Auth**: Bearer JWT + `@PreAuthorize("hasRole('ADMIN')")`
- **Request Body**: `StockRequest`

```json
{
  "quantity": 25
}
```

- **Validation**: `quantity >= 0` (`@Min(0)`).
- **Behavior**: Upserts `inventory.availableQuantity` for `productId` and evicts BOTH `"stocks"` and `"products"` caches for `#productId`.
- **Response `200 OK`**: `StockResponse`
- **Error Responses**: `400 Bad Request`, `401 Unauthorized`, `403 Forbidden`, `404 Not Found`, `500 Internal Server Error`.

---

## 5. Customer Cart Endpoints (Phase 2.5 Scope)

All `/api/v1/cart/**` endpoints require Bearer JWT authentication AND `@PreAuthorize("hasRole('CUSTOMER')")`.

### 5.1 `POST /api/v1/cart/items`

- **Auth**: `CUSTOMER` only (`401` anonymous, `403` `ADMIN`)
- **Request Body**: `AddToCartRequest`

```json
{
  "productId": 1,
  "quantity": 2
}
```

- **Validation & Domain Rules**:
  - `productId`: `@NotNull`, `@Positive`
  - `quantity`: `@Min(1)`, `@Max(10)`
  - Product must exist, `deleted = false`, `active = true` (else `404 Not Found`).
  - Inventory must exist with `availableQuantity > 0` (else `400 Bad Request`, `"Product is out of stock"`).
  - Cumulative `existingQuantity + quantity <= 10` (else `400 Bad Request`, `"Maximum 10 items per product allowed in cart"`).
  - Cumulative `existingQuantity + quantity <= availableQuantity` (else `400 Bad Request`, `"Insufficient stock for requested quantity"`).
  - Server overwrites name & unit price (`BigDecimal`, scale `2`, `HALF_UP`) from persisted `Product`.
- **Response `200 OK`**: empty body.
- **Error Responses**: `400 Bad Request`, `401 Unauthorized`, `403 Forbidden`, `404 Not Found`, `500 Internal Server Error`.

### 5.2 `PUT /api/v1/cart/items/{productId}`

- **Auth**: `CUSTOMER` only (`401` anonymous, `403` `ADMIN`)
- **Path Parameter**: `productId` (`Long`)
- **Query Parameter**: `quantity` (`int`, required; `1..10`)
- **Response `200 OK`**: empty body.
- **Error Responses**: `400 Bad Request` (missing `quantity`, out of `1..10`, insufficient stock), `401 Unauthorized`, `403 Forbidden`, `404 Not Found`, `500 Internal Server Error`.

### 5.3 `GET /api/v1/cart`

- **Auth**: `CUSTOMER` only (`401` anonymous, `403` `ADMIN`)
- **Response `200 OK`**: `CartResponse`

```json
{
  "items": {
    "1": {
      "productId": 1,
      "name": "MacBook Pro 14",
      "price": 59999.99,
      "quantity": 2
    }
  },
  "totalPrice": 119999.98
}
```

- **Error Responses**: `401 Unauthorized`, `403 Forbidden`, `404 Not Found`, `500 Internal Server Error`.

---

## 6. Current Code vs. Target Contract Delta Matrix (For `/speckit-tasks` & `/speckit-analyze`)

| Area | Current Implementation | Target Phase 2 Contract | Action Needed |
|---|---|---|---|
| `GET /api/v1/products` | Supports only `categoryIds`/`categoryId`, `page`, `size`; queries `deleted = false` ONLY (includes `active = false`) | Supports optional `q`/`keyword`, `categoryIds`/`categoryId`, `minPrice`, `maxPrice`, `page`, `size` simultaneously via JPA `Specification`; enforces `deleted = false AND active = true` | Refactor `ProductController`, `ProductService`, `ProductRepository`, add `ProductSpecification` |
| `ProductResponse` | 8 fields (no `availableQuantity`) | 9 fields including `int availableQuantity` (batch-loaded via `inventoryRepository.findByProductIdIn` on lists, single lookup on detail; defaults to `0`) | Update `ProductResponse`, `InventoryRepository`, `ProductService` |
| Stock → Product cache eviction | `StockService` evicts `"stocks"` only | `StockService` (`adjust`, `reserveStock`, `releaseStock`, `reverseConsumeStock`) evicts BOTH `"stocks"` and `"products"` for `#productId` | Update `StockService` annotations |
| Legacy `/products/search`, `/products/price`, `/products/category/{id}` | Separate repo methods returning `active = false` products, no price/size validation | Backward-compatible signatures delegating to unified query (`deleted = false AND active = true`, `availableQuantity` populated, validated `page`/`size`/bounds) | Refactor `ProductController` & `ProductService` |
| Query validation & `400` handling | No `page < 0` / `size > 50` / negative price / `min > max` validation; `MissingServletRequestParameterException` falls through to `500` | Strict `400 Bad Request` (`ErrorResponse`) for all invalid bounds, type mismatches, and missing required query params | Add `InvalidCatalogQueryException` + handlers in `GlobalExceptionHandler` |
| `GET /products/{id}`, `GET /stocks/{id}`, `CartController`/`CartService` | Already shipped and tested in Feature 2.5 | Preserved (only `ProductResponse.availableQuantity` added to `GET /products/{id}`) | Verify & keep tests green |
