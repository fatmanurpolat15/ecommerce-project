# Data Model: Product Catalog, Discovery & Product Detail (Backend Domain)

**Feature**: `002-product-catalog` | **Date**: 2026-12-07 | **Database**: PostgreSQL 17 + Redis 7

**Migration Impact**: **Zero new Flyway migrations required.** All required tables, columns, foreign keys, and constraints already exist in `V1__init.sql` and `V3__add_indexes.sql`, verified by `spring.jpa.hibernate.ddl-auto=validate`.

---

## 1. Relational Entities (PostgreSQL 17)

### 1.1 `categories` (`com.fatmanur.ecommerce.category.entity.Category`)

| Column | SQL Type | Constraints | Java Field & Type | Notes |
|---|---|---|---|---|
| `id` | `BIGINT` | `PRIMARY KEY`, identity (`categories_id_seq`) | `Long id` | Auto-generated |
| `name` | `VARCHAR(255)` | `NOT NULL`, `UNIQUE` (`ukt8o6pivur7nn124jehx7cygw5`) | `String name` | Canonical Turkish category name (e.g., `Bilgisayar`, `Telefon`, `Kulaklık`, `Klavye`, `Mouse`) |
| `description` | `VARCHAR(255)` | Nullable | `String description` | Optional category summary |
| `deleted` | `BOOLEAN` | `NOT NULL`, `DEFAULT false` | `boolean deleted` | Soft-delete flag; all public queries enforce `deleted = false` |

**Relationships**:
- One-to-many with `products` (`products.category_id -> categories.id`).

---

### 1.2 `products` (`com.fatmanur.ecommerce.product.entity.Product`)

| Column | SQL Type | Constraints | Java Field & Type | Notes |
|---|---|---|---|---|
| `id` | `BIGINT` | `PRIMARY KEY`, identity (`products_id_seq`) | `Long id` | Used for default newest-first ordering (`ORDER BY id DESC`) |
| `name` | `VARCHAR(255)` | `NOT NULL` | `String name` | Target of case-insensitive keyword search |
| `description` | `TEXT` | Nullable | `String description` | Full product description |
| `price` | `NUMERIC(38, 2)` | `NOT NULL` | `BigDecimal price` | Exact decimal monetary value (Constitution Principle II) |
| `currency` | `VARCHAR(255)` | `NOT NULL` | `String currency` | ISO 4217 code, defaults to `"TRY"` |
| `image_url` | `VARCHAR(255)` | Nullable | `String imageUrl` | Optional product image URL |
| `category_id` | `BIGINT` | `NOT NULL`, `FK -> categories(id)` | `Category category` (`@ManyToOne(fetch = LAZY)`) | Fetched via `@EntityGraph(attributePaths = "category")` on Specification queries to avoid N+1 |
| `deleted` | `BOOLEAN` | `NOT NULL`, `DEFAULT false` | `boolean deleted` | Soft-delete flag; excluded from ALL public reads and cart operations |
| `active` | `BOOLEAN` | `NOT NULL`, `DEFAULT true` (DB) / `false` (JPA builder default) | `boolean active` | Publication flag: `false` hides product from public listing/search/filter and blocks cart addition, while remaining readable on direct `GET /products/{id}` |

**Existing Indexes**:
- `products_pkey` on `(id)`
- `idx_products_category_deleted` on `(category_id, deleted)` (`V3__add_indexes.sql`)

**Visibility State Matrix**:

| `deleted` | `active` | `inventory.available_quantity` | Public List / Search / Filter | `GET /products/{id}` | `GET /stocks/{id}` | `POST /cart/items` |
|---|---|---|---|---|---|---|
| `true` | any | any | Excluded | `404 Not Found` | `404 Not Found` | `404 Not Found` |
| `false` | `false` | any | **Excluded** (Q6) | `200 OK` (`active: false`) | `200 OK` (actual or `0`) | `404 Not Found` |
| `false` | `true` | `0` or no row | **Included** (`availableQuantity: 0`) (Q6) | `200 OK` (`active: true, availableQuantity: 0`) | `200 OK` (`availableQuantity: 0`) | `400 Bad Request` (Insufficient stock) |
| `false` | `true` | `> 0` | **Included** (`availableQuantity: N`) | `200 OK` (`active: true, availableQuantity: N`) | `200 OK` (`availableQuantity: N`) | `200 OK` (if cumulative `<= min(10, N)`) |

---

### 1.3 `inventory` (`com.fatmanur.ecommerce.stock.entity.Inventory`)

| Column | SQL Type | Constraints | Java Field & Type | Notes |
|---|---|---|---|---|
| `id` | `BIGINT` | `PRIMARY KEY`, identity (`inventory_id_seq`) | `Long id` | Auto-generated |
| `product_id` | `BIGINT` | `NOT NULL`, `UNIQUE` (`ukce3rbi3bfstbvvyne34c1dvyv`), `FK -> products(id)` | `Product product` (`@OneToOne`) | Unique index backs `findByProductId` and batch `findByProductIdIn` |
| `available_quantity` | `INTEGER` | `NOT NULL` | `int availableQuantity` | Non-negative available units (`>= 0`) |
| `reserved_quantity` | `INTEGER` | `NOT NULL` | `int reservedQuantity` | Non-negative reserved units (`>= 0`) |
| `version` | `INTEGER` | `NOT NULL`, `DEFAULT 0` | `int version` (`@Version`) | JPA optimistic lock preventing concurrent overselling (`409 Conflict`) |

**Missing Inventory Row Semantics**:
- A non-deleted product in `products` may have no corresponding row in `inventory` (e.g., seeded products 2–16 and 18–26 in `V1__init.sql`).
- Both `ProductService` (catalog + detail `availableQuantity`) and `StockService#getByProductId` treat a missing `inventory` row for an existing non-deleted product as `availableQuantity = 0, reservedQuantity = 0`.
- `CartService` rejects additions to any product with a missing `inventory` row or `availableQuantity <= 0` via `InsufficientStockException` (`400 Bad Request`).

---

## 2. Ephemeral & Cached Structures (Redis 7)

### 2.1 Shopping Cart Hash (`cart:{userId}`)

Managed by `CartService` via `RedisTemplate<String, CartItem>` with a sliding **7-day TTL** (`Duration.ofDays(7)`).

- **Redis Key**: `cart:{userId}` (e.g., `cart:42`)
- **Hash Field**: `productId.toString()` (e.g., `"1"`)
- **Hash Value**: JSON-serialized `CartItem`:
  - `productId: Long` (positive server product ID)
  - `name: String` (server-authoritative `Product.name`)
  - `price: BigDecimal` (server-authoritative `Product.price`, scale `2`, `RoundingMode.HALF_UP`)
  - `quantity: int` (`1..10`, bounded by `min(10, inventory.availableQuantity)`)

**Invariants**:
- Read-time reconciliation (`getCart`): removes hash entries whose product has been soft-deleted or set `active = false`, refreshes `name` and `price` from PostgreSQL, recomputes `totalPrice` with `BigDecimal` scale `2` (`RoundingMode.HALF_UP`), and refreshes the 7-day TTL.
- Write-time accumulation (`addItem`): `newQuantity = existingQuantity + request.quantity()`; rejects if `newQuantity > 10` (`CartQuantityLimitException`) or `newQuantity > inventory.availableQuantity` (`InsufficientStockException`) without mutating Redis.

### 2.2 Spring Cache Regions (`RedisCacheManager`, TTL = 1 day)

| Cache Name | Key Pattern | Cached DTO | Eviction Triggers |
|---|---|---|---|
| `products` | `#id` (`products::{id}`) | `ProductResponse` (with `availableQuantity`) | `ProductService`: `update`, `delete`, `toggleActive`; **`StockService`: `adjust`, `reserveStock`, `releaseStock`, `reverseConsumeStock`** (target addition to keep `availableQuantity` fresh) |
| `stocks` | `#productId` (`stocks::{productId}`) | `StockResponse` | `StockService`: `adjust`, `reserveStock`, `consumeStock`, `releaseStock`, `reverseConsumeStock` |
| `categories` | default / `#id` | `List<CategoryResponse>` / `CategoryResponse` | `CategoryService`: `update`, `delete` |

---

## 3. DTO Summary (Immutable Java `record`s)

| DTO | Package | Fields | Validation / Serialization |
|---|---|---|---|
| `ProductResponse` | `product.dto` | `Long id`, `String name`, `String description`, `BigDecimal price`, `String currency`, `String imageUrl`, `String categoryName`, `Boolean active`, **`int availableQuantity`** *(target)* | `implements Serializable` (`serialVersionUID = 2L`) |
| `CategoryResponse` | `category.dto` | `Long id`, `String name`, `String description` | `implements Serializable` |
| `StockResponse` | `stock.dto` | `Long id` (nullable), `Long productId`, `int availableQuantity`, `int reservedQuantity` | `implements Serializable` |
| `StockRequest` | `stock.dto` | `@Min(0) int quantity` | Bean Validation (`@Valid`) |
| `AddToCartRequest` | `cart.dto` | `@NotNull @Positive Long productId`, `@Min(1) @Max(10) int quantity` | Bean Validation (`@Valid`) |
| `CartItem` | `cart.dto` | `Long productId`, `String name`, `BigDecimal price`, `int quantity` | JSON in Redis & `CartResponse` |
| `CartResponse` | `cart.dto` | `Map<Long, CartItem> items`, `BigDecimal totalPrice` | Exact decimal scale `2` |
| `ErrorResponse` | `auth.dto` | `int status`, `String message`, `LocalDateTime timestamp` | Standardized across all `4xx`/`5xx` responses |
