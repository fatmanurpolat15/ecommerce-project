# Implementation Plan: Product Catalog, Discovery & Product Detail (Backend Domain)

**Branch**: `002-product-catalog` | **Date**: 2026-12-07 | **Spec**: [spec.md](./spec.md)

**Input**: Feature specification from `/specs/002-product-catalog/spec.md`

## Summary

Phase 2 (2.1–2.5) completes the public product catalog, unified discovery/filtering, product detail, stock lookup, and customer add-to-cart domain in the Spring Boot modular monolith. Features 2.5 (`GET /api/v1/products/{id}`, `GET /api/v1/stocks/{productId}` zero-stock fallback, and `CUSTOMER`-only `POST /api/v1/cart/items` with `BigDecimal` precision and cumulative stock/10 checks) are already implemented and tested; the remaining Phase 2 backend work unifies catalog filtering via JPA `Specification<Product>` on `GET /api/v1/products` (combining optional `q`/`keyword`, `categoryIds`/`categoryId`, `minPrice`, and `maxPrice` simultaneously with `deleted = false AND active = true`), enriches `ProductResponse` with batch-loaded `availableQuantity` (zero N+1 queries, Redis `"products"` cache evicted alongside `"stocks"` on stock mutations), enforces strict `400 Bad Request` validation across pagination/price bounds and missing required query params (`MissingServletRequestParameterException`), keeps legacy `/products/search`, `/products/price`, and `/products/category/{categoryId}` endpoints backward-compatible, and adds comprehensive unit and WebMvc test coverage across `product`, `category`, `stock`, `cart`, and `handler`.

## Technical Context

**Language/Version**: Java 17 (`maven.compiler` target 17)

**Primary Dependencies**: Spring Boot `4.1.0` (`spring-boot-starter-webmvc`, `spring-boot-starter-data-jpa`, `spring-boot-starter-security`, `spring-boot-starter-validation`, `spring-boot-starter-data-redis`, `spring-boot-starter-cache`, `spring-boot-starter-flyway`), Lombok, `io.jsonwebtoken:jjwt` `0.12.6`, SpringDoc OpenAPI `3.0.3`

**Storage**: PostgreSQL 17 (Flyway-managed schema `V1`–`V12`, `spring.jpa.hibernate.ddl-auto=validate`; zero new migrations required for Phase 2) + Redis 7 (`RedisCacheManager` caches `products`, `categories`, `stocks` with 1-day TTL; `RedisTemplate<String, CartItem>` hash `cart:{userId}` with 7-day sliding TTL)

**Testing**: JUnit 5 + Spring Boot 4 test starters (`spring-boot-starter-webmvc-test`, `spring-boot-starter-data-jpa-test`, `spring-boot-starter-security-test`, `spring-boot-starter-validation-test`) executed via `./mvnw test`

**Target Platform**: Linux/macOS JVM server exposing stateless REST API on port `8080` under `/api/v1`

**Project Type**: web-service (feature-sliced modular monolith)

**Performance Goals**: Zero N+1 queries on paginated catalog reads (max 2–3 SQL statements per page: `products` + `JOIN FETCH`/`@EntityGraph` `category`, count query, and 1 batched `inventory` `IN (...)` lookup for the page's product IDs); sub-100ms p95 catalog queries and sub-20ms Redis-cached product/category/stock reads under local dataset scale

**Constraints**: Strict DTO-only controller boundary; `BigDecimal` (`NUMERIC(38, 2)`, scale 2, `RoundingMode.HALF_UP`) for all prices; zero PII or internal stack traces in logs/errors; maximum page size capped at `50`; no Flyway schema changes required; stateless JWT + RBAC (`CUSTOMER` vs `ADMIN`)

**Scale/Scope**: Phase 2 spans 5 existing domain modules (`product`, `category`, `stock`, `cart`, `handler`), ~26 seeded catalog products across 5 categories scaling cleanly to thousands of products via indexed SQL filtering and batch stock enrichment

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Gate Requirement | Phase 2 Design Status |
|---|---|---|
| **I. Layered Modular Architecture & DTO-Only Boundary** | Feature-sliced `com.fatmanur.ecommerce.<domain>`, strict `controller -> service -> repository`, immutable Java `record` DTOs only, no repository injection in controllers | **PASS** — `ProductController`, `CategoryController`, `StockController`, and `CartController` only inject their respective services and accept/return Java `record` DTOs (`ProductResponse`, `CategoryResponse`, `StockResponse`, `AddToCartRequest`, `CartResponse`, `ErrorResponse`). `ProductSpecification` resides under `product/repository/` (or `product/specification/`). |
| **II. Exact Monetary Precision** | Zero `float`/`double`; `BigDecimal` everywhere with explicit scale `2` and `RoundingMode.HALF_UP`; server-authoritative pricing | **PASS** — `Product.price`, `ProductResponse.price`, `minPrice`/`maxPrice` query params, `CartItem.price`, and `CartResponse.totalPrice` all use `BigDecimal`. `CartService` already computes totals with scale `2` and `RoundingMode.HALF_UP` from persisted `Product` records. |
| **III. Transactional Integrity, Concurrency Safety & Idempotency** | `@Transactional` inventory mutations with `@Version` optimistic locking (`409 Conflict` in `GlobalExceptionHandler`) | **PASS** — Existing `Inventory.@Version` and `@Transactional` methods in `StockService` (`reserveStock`, `consumeStock`, `releaseStock`, `reverseConsumeStock`) are preserved unchanged; adding `@CacheEvict` for `"products"` alongside `"stocks"` does not weaken transactional boundaries. |
| **IV. Zero PII, Secret & Token Exposure** | No email/name/tokens/stack traces in logs or `ErrorResponse`; opaque IDs only | **PASS** — `CartService` throws `"User not found"` without email; catalog/stock/validation errors emit field-level messages or opaque `productId` only; `GlobalExceptionHandler` catches unexpected exceptions into generic `500` `"An unexpected error occurred"`. |
| **V. Explicit REST API Contracts & Standardized Errors** | Versioned `/api/v1` contracts, status codes, `ErrorResponse(status, message, timestamp)`, stateless JWT & RBAC (`CUSTOMER`/`ADMIN`) | **PASS** — Full contract defined in [contracts/rest-api.md](./contracts/rest-api.md). `GlobalExceptionHandler` adds `MissingServletRequestParameterException`, `InvalidCatalogQueryException` (or `IllegalArgumentException`), and `HandlerMethodValidationException` mapped to `400 Bad Request` `ErrorResponse`. |
| **VI. Mandatory Automated Testing** | JUnit 5 + Spring Boot test starters covering critical rules; `./mvnw test` green | **PASS** — Existing `CartServiceTest`, `CartControllerTest`, `StockServiceTest`, and `GlobalExceptionHandlerTest` are extended with `ProductServiceTest`, `ProductControllerTest`, `CategoryControllerTest` (and `CategoryServiceTest`), and updated `GlobalExceptionHandlerTest` / `StockServiceTest` assertions. |

**Post-Design Re-Check**: All six principles PASS with zero violations or exceptions required.

## Project Structure

### Documentation (this feature)

```text
specs/002-product-catalog/
├── spec.md                  # Approved Phase 2 backend specification
├── plan.md                  # This file (/speckit-plan output)
├── data-model.md            # Entities, schemas, indexes, Redis structures
├── contracts/
│   └── rest-api.md          # Complete Phase 2 REST API contract & delta matrix
└── tasks.md                 # Step 4 output (/speckit-tasks - not created here)
```

### Source Code (repository root)

```text
src/main/java/com/fatmanur/ecommerce/
├── product/
│   ├── controller/
│   │   └── ProductController.java           # Unified GET /products + validated legacy /search, /price, /category/{id}
│   ├── dto/
│   │   ├── ProductRequest.java              # Existing admin DTO (unchanged)
│   │   └── ProductResponse.java             # Target: add int availableQuantity (plus serialVersionUID)
│   ├── entity/
│   │   └── Product.java                     # Existing entity (unchanged)
│   ├── exception/
│   │   ├── ProductNotFoundException.java    # Existing 404 exception
│   │   └── InvalidCatalogQueryException.java # Target: 400 exception for pagination/price bound violations
│   ├── repository/
│   │   ├── ProductRepository.java           # Target: extend JpaSpecificationExecutor<Product> + @EntityGraph(attributePaths = "category")
│   │   └── ProductSpecification.java        # Target: composable Specification<Product> predicates
│   └── service/
│       └── ProductService.java              # Target: unified filterProducts(), batch inventory lookup, validation
├── category/
│   ├── controller/
│   │   └── CategoryController.java          # Existing public GET /categories, GET /categories/{id}
│   ├── dto/
│   │   └── CategoryResponse.java            # Existing record
│   ├── entity/
│   │   └── Category.java                    # Existing entity
│   ├── repository/
│   │   └── CategoryRepository.java          # Existing findByDeletedFalse()
│   └── service/
│       └── CategoryService.java             # Existing cached category reads (evict hygiene optional)
├── stock/
│   ├── controller/
│   │   └── StockController.java             # Existing public GET /stocks/{productId}, ADMIN PUT /stocks/{productId}
│   ├── dto/
│   │   ├── StockRequest.java                # Existing @Min(0) record
│   │   └── StockResponse.java               # Existing record
│   ├── entity/
│   │   └── Inventory.java                   # Existing entity with @Version
│   ├── repository/
│   │   └── InventoryRepository.java         # Target: add List<Inventory> findByProductIdIn(Collection<Long> productIds)
│   └── service/
│       └── StockService.java                # Target: evict "products" cache alongside "stocks" on stock mutations
├── cart/
│   ├── controller/
│   │   └── CartController.java              # Existing @PreAuthorize("hasRole('CUSTOMER')") endpoints (verified)
│   ├── dto/
│   │   ├── AddToCartRequest.java            # Existing validated record (verified)
│   │   ├── CartItem.java                    # Existing BigDecimal record (verified)
│   │   └── CartResponse.java                # Existing BigDecimal record (verified)
│   ├── exception/
│   │   └── CartQuantityLimitException.java  # Existing 400 exception (verified)
│   └── service/
│       └── CartService.java                 # Existing server-authoritative cart rules (verified)
└── handler/
    └── GlobalExceptionHandler.java          # Target: handle InvalidCatalogQueryException, MissingServletRequestParameterException, HandlerMethodValidationException -> 400

src/test/java/com/fatmanur/ecommerce/
├── product/
│   ├── controller/
│   │   └── ProductControllerTest.java       # Target: WebMvc tests for unified/legacy queries, 400 bounds, active/deleted rules
│   └── service/
│       └── ProductServiceTest.java          # Target: unit tests for specs, batch stock enrichment (zero N+1), validation, cache behavior
├── category/
│   └── controller/
│       └── CategoryControllerTest.java      # Target: WebMvc tests for public GET /categories & soft-delete exclusion
├── stock/
│   └── service/
│       └── StockServiceTest.java            # Existing + verify cache eviction alignment
├── cart/
│   ├── controller/
│   │   └── CartControllerTest.java          # Existing (verified)
│   └── service/
│       └── CartServiceTest.java             # Existing (verified)
└── handler/
    └── GlobalExceptionHandlerTest.java      # Existing + tests for MissingServletRequestParameterException & InvalidCatalogQueryException
```

**Structure Decision**: Retain the single-project Maven modular monolith layout (`src/main/java/com/fatmanur/ecommerce/<domain>`) mandated by Backend Constitution Principle I. All new classes (`ProductSpecification`, `InvalidCatalogQueryException`) live directly inside `com.fatmanur.ecommerce.product`. No new modules, services, or Flyway migrations are introduced.

## Architectural Design

### 1. Unified Catalog Querying via JPA `Specification<Product>`

To satisfy Q5 (unified keyword + multi-category + optional single-sided/two-sided price bounds) and Q6 (`active = false` hidden from all public listings, `active = true && stock = 0` visible), `ProductRepository` extends `JpaSpecificationExecutor<Product>` and overrides:

```java
@EntityGraph(attributePaths = "category")
Page<Product> findAll(Specification<Product> spec, Pageable pageable);
```

Adding `@EntityGraph(attributePaths = "category")` ensures Hibernate fetches the `ManyToOne(fetch = LAZY)` `Category` association in the same SQL join rather than issuing N extra `SELECT * FROM categories WHERE id = ?` queries when mapping `product.getCategory().getName()`.

`ProductSpecification` builds composable predicates for public catalog reads:
1. **Mandatory public baseline predicate**: `deleted = false` AND `active = true`.
2. **Optional keyword predicate (`q` or `keyword`)**: If `q` is non-blank, use `q.trim()`; else if `keyword` is non-blank, use `keyword.trim()`. Apply case-insensitive substring match: `cb.like(cb.lower(root.get("name")), "%" + normalized.toLowerCase(Locale.ROOT) + "%")`. Note: escape SQL LIKE wildcards (`%`, `_`, `\`) or pass cleanly so user input never breaks query semantics. Blank/whitespace-only keywords produce no predicate (conjunction).
3. **Optional category filter (`categoryIds` / `categoryId`)**: Resolve `categoryIds` if non-null and non-empty; otherwise fall back to `List.of(categoryId)` if `categoryId != null`. Apply `root.get("category").get("id").in(targetCategoryIds)`.
4. **Optional lower price bound (`minPrice`)**: If `minPrice != null`, apply `cb.greaterThanOrEqualTo(root.get("price"), minPrice)`.
5. **Optional upper price bound (`maxPrice`)**: If `maxPrice != null`, apply `cb.lessThanOrEqualTo(root.get("price"), maxPrice)`.

**Deterministic Ordering (Q7)**: All catalog queries enforce `Sort.by(Sort.Direction.DESC, "id")` (newest-first) in `PageRequest.of(page, size, Sort.by("id").descending())`. User-selectable sorting is explicitly deferred to a future phase.

**Legacy Endpoint Backward Compatibility (Q5)**:
- `GET /api/v1/products/category/{categoryId}`: validates `page`/`size`, delegates to `ProductService.searchCatalog(null, List.of(categoryId), null, null, pageable)` (`deleted = false AND active = true`).
- `GET /api/v1/products/search?keyword=...`: keeps `@RequestParam String keyword` required (so missing `keyword` triggers `MissingServletRequestParameterException` -> `400`), validates `page`/`size`, delegates to `ProductService.searchCatalog(keyword, null, null, null, pageable)`.
- `GET /api/v1/products/price?minPrice=...&maxPrice=...`: keeps `@RequestParam BigDecimal minPrice` and `@RequestParam BigDecimal maxPrice` required (backward-compatible signature; missing param -> `400`), validates bounds + `page`/`size`, delegates to `ProductService.searchCatalog(null, resolvedCategoryIds, minPrice, maxPrice, pageable)`.

### 2. Zero-N+1 Batch Stock Enrichment & Cache Consistency (Q6)

To display `"Tükendi"` / `"Out of Stock"` badges on `ProductCard` for active products with zero stock WITHOUT issuing N per-product `GET /stocks/{id}` HTTP calls from the client or N `SELECT * FROM inventory` SQL queries on the backend:

1. **DTO Enrichment**: Extend `ProductResponse` with `int availableQuantity` (and declare `private static final long serialVersionUID = 2L;` because `CacheConfig` uses default JDK serialization for Redis cache values):
   ```java
   public record ProductResponse(
           Long id,
           String name,
           String description,
           BigDecimal price,
           String currency,
           String imageUrl,
           String categoryName,
           Boolean active,
           int availableQuantity
   ) implements Serializable {
       private static final long serialVersionUID = 2L;
   }
   ```
   > **Deployment Note (Redis Serialization)**: Because `CacheConfig` uses default JDK serialization for Redis cache entries, existing cached `"products"` entries serialized prior to adding `availableQuantity` should be flushed (`FLUSHDB` or `DEL products::*`) when deploying the updated DTO, or `CacheConfig` can continue using JDK serialization cleanly after cache flush.
2. **Batch Query for Paged Listings**: Add `List<Inventory> findByProductIdIn(Collection<Long> productIds)` to `InventoryRepository`. Inside `ProductService.mapPageWithStock(Page<Product> page)`:
   - If `page.isEmpty()`, return `page.map(...)` immediately (0 inventory queries).
   - Otherwise extract `List<Long> productIds = page.getContent().stream().map(Product::getId).toList()`.
   - Execute ONE batch query `inventoryRepository.findByProductIdIn(productIds)` and collect into `Map<Long, Integer> stockByProductId` (`productId -> availableQuantity`).
   - Map each `Product` to `ProductResponse` using `stockByProductId.getOrDefault(product.getId(), 0)`.
   - Total SQL queries per catalog page: **1** (`products` JOIN `categories`) + **1** (`count(products)`) + **1** (`inventory WHERE product_id IN (...)`) = **constant O(1) queries regardless of page size**.
3. **Single-Product Lookup (`GET /api/v1/products/{id}`)**:
   - Queries `productRepository.findByIdAndDeletedFalse(id)` (intentionally NOT filtering by `active = true` so direct links to `active = false` products succeed and let the storefront show `"Satışta Değil"` / `"Unavailable"`).
   - Queries `inventoryRepository.findByProductId(id).map(Inventory::getAvailableQuantity).orElse(0)`.
   - Cached via `@Cacheable(value = "products", key = "#id")`.
   - `ProductService#create`, `update`, `toggleActive` also supply the current `availableQuantity` (`0` on create, lookup on `update`/`toggleActive`).
4. **Cross-Cache Eviction in `StockService`**:
   - Every `StockService` method that mutates `availableQuantity` (`adjust`, `reserveStock`, `releaseStock`, `reverseConsumeStock`) MUST evict BOTH `"stocks"` and `"products"` caches for `#productId`:
     ```java
     @Caching(evict = {
             @CacheEvict(value = "stocks", key = "#productId"),
             @CacheEvict(value = "products", key = "#productId")
     })
     ```
   - `consumeStock` only decrements `reservedQuantity` (not `availableQuantity`), so evicting `"stocks"` remains sufficient (evicting `"products"` as well is harmless and optional).
   - Because catalog list endpoints (`GET /api/v1/products`) are NOT `@Cacheable`, list responses always read live `inventory` via the single batched `IN` query and never serve stale stock badges.

### 3. Strict Query Parameter Validation & Error Standardization (Q8)

Validate all catalog query inputs centrally before constructing `PageRequest` or running repository queries (a helper in `ProductService` or dedicated validator invoked by `ProductController` / `ProductService`):

| Parameter | Valid Rule | Violation Result (`400 Bad Request`) |
|---|---|---|
| `page` | `page >= 0` | `"Page index must not be negative"` |
| `size` | `1 <= size <= 50` | `"Page size must be between 1 and 50"` |
| `minPrice` | `null` or `minPrice.compareTo(BigDecimal.ZERO) >= 0` | `"Minimum price must not be negative"` |
| `maxPrice` | `null` or `maxPrice.compareTo(BigDecimal.ZERO) >= 0` | `"Maximum price must not be negative"` |
| `minPrice` & `maxPrice` | If both non-null, `minPrice.compareTo(maxPrice) <= 0` | `"Minimum price cannot be greater than maximum price"` |
| `categoryIds` elements | Each ID `> 0` (if provided) | `"Category IDs must be positive"` |
| Param types (`id`, `page`, `size`, `minPrice`, `maxPrice`, `categoryIds`) | Parseable numeric type | `MethodArgumentTypeMismatchException` -> `"Invalid parameter: <name>"` (already handled) |
| Required params (`keyword` on `/search`, `minPrice`/`maxPrice` on `/price`, `quantity` on `PUT /cart/items/{productId}`) | Must be present | `MissingServletRequestParameterException` -> `"Missing required parameter: <name>"` |

**`GlobalExceptionHandler` additions**:
- `@ExceptionHandler(InvalidCatalogQueryException.class)` -> `400 Bad Request`, `ErrorResponse(400, ex.getMessage(), LocalDateTime.now())`.
- `@ExceptionHandler(MissingServletRequestParameterException.class)` -> `400 Bad Request`, `ErrorResponse(400, "Missing required parameter: " + ex.getParameterName(), LocalDateTime.now())`.
- `@ExceptionHandler(HandlerMethodValidationException.class)` -> `400 Bad Request`, `ErrorResponse(400, "Invalid request parameters", LocalDateTime.now())` (defensive coverage for Spring Boot 4 method-level Bean Validation).

### 4. Preserved Feature 2.5 Architecture (Stock & Cart)

No breaking changes to the already-shipped and tested Feature 2.5 components:
- `StockService#getByProductId`: `@Cacheable(value = "stocks", key = "#productId")`; returns `StockResponse(null, productId, 0, 0)` when `inventory` is absent and `productRepository.existsByIdAndDeletedFalse(productId)` is true; throws `StockNotFoundException` (`404`) otherwise.
- `CartController`: class-level `@PreAuthorize("hasRole('CUSTOMER')")` enforces `CUSTOMER`-only access (`401` for anonymous, `403` for `ADMIN`).
- `CartService#addItem`: verifies `product` is non-deleted and `active = true` (`404` otherwise), verifies `inventory.availableQuantity > 0` (`400` otherwise), enforces `existingQuantity + request.quantity() <= 10` (`CartQuantityLimitException` -> `400`) and `<= inventory.availableQuantity` (`InsufficientStockException` -> `400`), stores server-authoritative name & `BigDecimal` price (`scale = 2, RoundingMode.HALF_UP`) in Redis hash `cart:{userId}` with 7-day sliding TTL, and uses `"User not found"` without leaking email PII.

## Complexity Tracking

> No Constitution Check violations exist. This section is intentionally empty.

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| None | — | — |
