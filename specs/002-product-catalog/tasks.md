# Tasks: Product Catalog, Discovery & Product Detail (Backend Domain)

**Input**: Design documents from `/specs/002-product-catalog/`

**Prerequisites**: [plan.md](./plan.md), [spec.md](./spec.md), [data-model.md](./data-model.md), [contracts/rest-api.md](./contracts/rest-api.md)

**Tests**: Included — required by Backend Constitution Principle VI (Mandatory Automated Testing for Critical Business Rules) and Feature 002 specification.

**Organization**: Tasks are grouped by user story in priority order (P1 → P2) to enable independent implementation and testing of each increment. Status checkboxes (`[x]` vs `[ ]`) are audited against the actual current codebase.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: Which user story this task belongs to (`[US1]`–`[US5]`; omitted for Setup, Foundational, and Polish phases)
- Exact file paths are included in every task description

## Path Conventions

- Single Spring Boot Maven modular monolith at repository root: `src/main/java/com/fatmanur/ecommerce/` and `src/test/java/com/fatmanur/ecommerce/`

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Verify existing database schema, security rules, and Redis caching infrastructure required by Phase 2

- [x] T001 Verify Flyway-managed PostgreSQL schema (`categories`, `products`, `inventory`, `idx_products_category_deleted`) and Hibernate `ddl-auto=validate` configuration in `src/main/resources/db/migration/V1__init.sql`, `src/main/resources/db/migration/V3__add_indexes.sql`, and `src/main/resources/application.properties` (zero new migrations required)
- [x] T002 Verify stateless JWT security, `@EnableMethodSecurity`, and public `GET` rules for `/api/v1/categories/**`, `/api/v1/products/**`, and `/api/v1/stocks/**` in `src/main/java/com/fatmanur/ecommerce/auth/security/SecurityConfig.java`
- [x] T003 [P] Verify Redis `RedisCacheManager` regions (`products`, `categories`, `stocks`) and `RedisTemplate<String, CartItem>` serialization setup in `src/main/java/com/fatmanur/ecommerce/config/CacheConfig.java` and `src/main/java/com/fatmanur/ecommerce/config/RedisConfig.java`

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Core entities, DTO contracts, JPA Specification infrastructure, batch stock lookup, cross-cache eviction, and standardized `400` error handling that MUST be complete before catalog user stories can be finalized

**⚠️ CRITICAL**: Remaining unchecked foundational tasks (`T008`–`T014`) block the new unified catalog query, stock-enriched responses, and `400` validation tasks in Phases 3–7.

- [x] T004 [P] Verify relational JPA entities and column constraints (`Category.id`, `Category.name`, `Category.description`, `Category.deleted`; `Product.id`, `Product.name`, `Product.description`, `Product.price`, `Product.currency`, `Product.imageUrl`, `Product.category`, `Product.deleted`, `Product.active`; `Inventory.id`, `Inventory.product`, `Inventory.availableQuantity`, `Inventory.reservedQuantity`, `Inventory.version` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/category/entity/Category.java`, `src/main/java/com/fatmanur/ecommerce/product/entity/Product.java`, and `src/main/java/com/fatmanur/ecommerce/stock/entity/Inventory.java`
- [x] T005 [P] Verify existing immutable response and request DTO records (`CategoryResponse.id`, `CategoryResponse.name`, `CategoryResponse.description`; `StockResponse.id`, `StockResponse.productId`, `StockResponse.availableQuantity`, `StockResponse.reservedQuantity`; `StockRequest.quantity`; `ErrorResponse.status`, `ErrorResponse.message`, `ErrorResponse.timestamp` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/category/dto/CategoryResponse.java`, `src/main/java/com/fatmanur/ecommerce/stock/dto/StockResponse.java`, `src/main/java/com/fatmanur/ecommerce/stock/dto/StockRequest.java`, and `src/main/java/com/fatmanur/ecommerce/auth/dto/ErrorResponse.java`
- [x] T006 [P] Verify baseline exception handlers (`MethodArgumentTypeMismatchException`, `HttpMessageNotReadableException`, `MethodArgumentNotValidException`, `ProductNotFoundException`, `StockNotFoundException`, `InsufficientStockException`, `CartQuantityLimitException`, `AccessDeniedException`, `ObjectOptimisticLockingFailureException`, and sanitized `500` fallback) in `src/main/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandler.java`
- [x] T007 [P] Verify existing exception-handler WebMvc tests for invalid path variable type mismatch, `ProductNotFoundException`, `InsufficientStockException`, `CartQuantityLimitException`, and sanitized `500` fallback in `src/test/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandlerTest.java`
- [x] T008 [P] Create `InvalidCatalogQueryException` runtime exception for catalog pagination, price bound, and category ID validation failures in `src/main/java/com/fatmanur/ecommerce/product/exception/InvalidCatalogQueryException.java`
- [x] T009 [P] Enrich `ProductResponse` immutable record with `int availableQuantity` and `private static final long serialVersionUID = 2L;` (`ProductResponse.id`, `ProductResponse.name`, `ProductResponse.description`, `ProductResponse.price`, `ProductResponse.currency`, `ProductResponse.imageUrl`, `ProductResponse.categoryName`, `ProductResponse.active`, `ProductResponse.availableQuantity` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/product/dto/ProductResponse.java`
- [x] T010 [P] Add batched inventory lookup method `List<Inventory> findByProductIdIn(Collection<Long> productIds)` (`Inventory.product`, `Inventory.availableQuantity` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/stock/repository/InventoryRepository.java`
- [x] T011 Extend `ProductRepository` with `JpaSpecificationExecutor<Product>` and override `@EntityGraph(attributePaths = "category") Page<Product> findAll(Specification<Product> spec, Pageable pageable)` (`Product.category` per `data-model.md`) to prevent N+1 category queries in `src/main/java/com/fatmanur/ecommerce/product/repository/ProductRepository.java`
- [x] T012 Create composable `ProductSpecification` predicates enforcing public baseline `deleted = false AND active = true` plus optional case-insensitive escaped keyword match, category ID union (`IN`), and optional inclusive `minPrice`/`maxPrice` bounds (`Product.deleted`, `Product.active`, `Product.name`, `Product.category`, `Product.price` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/product/specification/ProductSpecification.java`
- [x] T013 Add `@ExceptionHandler` methods for `InvalidCatalogQueryException`, `MissingServletRequestParameterException`, and `HandlerMethodValidationException` returning standardized `400 Bad Request` `ErrorResponse` payloads (`ErrorResponse.status`, `ErrorResponse.message`, `ErrorResponse.timestamp` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandler.java`
- [x] T014 Update `StockService` (`adjust`, `reserveStock`, `releaseStock`, `reverseConsumeStock`) with `@Caching(evict = { @CacheEvict(value = "stocks", key = "#productId"), @CacheEvict(value = "products", key = "#productId") })` so cached `ProductResponse.availableQuantity` never serves stale stock after mutations in `src/main/java/com/fatmanur/ecommerce/stock/service/StockService.java`

**Checkpoint**: Foundation ready — unified catalog query, stock enrichment, cache eviction, and `400` error mapping are in place for all user stories.

---

## Phase 3: User Story 1 - Public Product Catalog Listing & Pagination (Priority: P1) 🎯 MVP

**Goal**: Serve paginated active non-deleted products with zero-N+1 `availableQuantity` enrichment, newest-first ordering, strict pagination bounds validation, and the public non-deleted category directory without authentication.

**Independent Test**: Request `GET /api/v1/products` and `GET /api/v1/categories` anonymously; verify soft-deleted and `active = false` items are excluded, active zero-stock products remain listed with `availableQuantity = 0`, pagination metadata and `id DESC` ordering are accurate, out-of-range pages return empty content with accurate totals, and invalid `page`/`size` values return `400 Bad Request`.

### Tests for User Story 1

> **NOTE: Write failing tests FIRST before completing the remaining US1 implementation tasks**

- [x] T015 [P] [US1] Create WebMvc tests for public `GET /api/v1/categories` verifying anonymous `200 OK`, soft-deleted category exclusion, and `CategoryResponse` JSON fields in `src/test/java/com/fatmanur/ecommerce/category/controller/CategoryControllerTest.java`
- [x] T016 [P] [US1] Create unit tests in `ProductServiceTest` verifying public catalog listing applies `deleted = false AND active = true`, populates `availableQuantity` via a single batched `inventoryRepository.findByProductIdIn` call (defaulting missing inventory rows to `0` and issuing 0 inventory queries for empty pages), and rejects `page < 0`, `size < 1`, and `size > 50` with `InvalidCatalogQueryException` in `src/test/java/com/fatmanur/ecommerce/product/service/ProductServiceTest.java`
- [x] T017 [P] [US1] Create WebMvc tests in `ProductControllerTest` verifying anonymous `GET /api/v1/products` returns `Page<ProductResponse>` with `availableQuantity`, newest-first `id DESC` sort, accurate out-of-range page metadata, and standardized `400 Bad Request` `ErrorResponse` for `page=-1`, `size=0`, `size=51`, and non-numeric `page`/`size` in `src/test/java/com/fatmanur/ecommerce/product/controller/ProductControllerTest.java`

### Implementation for User Story 1

- [x] T018 [P] [US1] Verify public `GET /api/v1/categories` endpoint and soft-delete query `CategoryRepository#findByDeletedFalse` (`Category.deleted` per `data-model.md`) in `src/main/java/com/fatmanur/ecommerce/category/controller/CategoryController.java`, `src/main/java/com/fatmanur/ecommerce/category/service/CategoryService.java`, and `src/main/java/com/fatmanur/ecommerce/category/repository/CategoryRepository.java`
- [x] T019 [P] [US1] Verify `CategoryService` caching (`@Cacheable("categories")`) and `CategoryResponse` DTO mapping in `src/main/java/com/fatmanur/ecommerce/category/service/CategoryService.java`
- [x] T020 [US1] Verify deterministic newest-first `Sort.by("id").descending()` ordering (`Product.id` per `data-model.md`) on catalog endpoints in `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java`
- [x] T021 [US1] Implement centralized catalog query parameter validation (`page >= 0`, `1 <= size <= 50`, `minPrice >= 0`, `maxPrice >= 0`, `minPrice <= maxPrice`, positive category IDs) throwing `InvalidCatalogQueryException` in `src/main/java/com/fatmanur/ecommerce/product/service/ProductService.java`
- [x] T022 [US1] Implement `mapPageWithStock(Page<Product>)` batch stock enrichment using `inventoryRepository.findByProductIdIn` (skipping query on empty page, defaulting missing rows to `0`) and migrate public catalog listing to `ProductRepository#findAll(Specification, Pageable)` (`deleted = false AND active = true`) in `src/main/java/com/fatmanur/ecommerce/product/service/ProductService.java`
- [x] T023 [US1] Update `ProductController#getAll` to validate `page` and `size` before constructing `PageRequest.of(page, size, Sort.by("id").descending())` and delegate to the unified `ProductService` catalog query in `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java`

**Checkpoint**: User Story 1 (MVP) is independently functional and tested — public catalog listing, pagination, stock-enriched cards, and category directory work end-to-end.

---

## Phase 4: User Story 2 - Product Detail, Stock Availability & Customer Add-to-Cart (Priority: P1)

**Goal**: Return complete single-product details (including `availableQuantity` and `active` flag, keeping direct `active = false` links readable as unavailable) and real-time stock status publicly, while enforcing strict `CUSTOMER`-only, server-authoritative `BigDecimal` add-to-cart rules.

**Independent Test**: Request `GET /api/v1/products/{id}` and `GET /api/v1/stocks/{productId}` anonymously across active in-stock, active zero-stock (missing inventory row), inactive, soft-deleted, and non-numeric IDs; exercise `POST /api/v1/cart/items` as Guest (`401`), `ADMIN` (`403`), and `CUSTOMER` (`200` / `400` / `404`).

### Tests for User Story 2

- [x] T024 [P] [US2] Verify unit tests for `StockService#getByProductId` (persisted inventory, missing inventory zero-stock fallback for existing non-deleted product, `StockNotFoundException` for missing or soft-deleted product) in `src/test/java/com/fatmanur/ecommerce/stock/service/StockServiceTest.java`
- [x] T025 [P] [US2] Verify unit tests for `CartService` (`addItem`, `getCart`, `updateQuantity`, exact `BigDecimal` scale `2` `HALF_UP` totals, cumulative `<= 10` and `<= availableQuantity` caps, inactive/deleted rejection, zero-PII `UserNotFoundException`, Redis serializer compatibility) in `src/test/java/com/fatmanur/ecommerce/cart/service/CartServiceTest.java`
- [x] T026 [P] [US2] Verify WebMvc tests for `CartController` (`CUSTOMER` `200 OK`, `ADMIN` `403 Forbidden`, unauthenticated rejection, `@Valid` `AddToCartRequest` `400` validation, malformed JSON `400`) in `src/test/java/com/fatmanur/ecommerce/cart/controller/CartControllerTest.java`
- [x] T027 [P] [US2] Add unit and WebMvc tests covering `GET /api/v1/products/{id}` for active in-stock product, active product without inventory row (`availableQuantity = 0`), inactive product (`active = false` still returns `200 OK`), soft-deleted/missing product (`404 Not Found`), and non-numeric ID (`400 Bad Request`) in `src/test/java/com/fatmanur/ecommerce/product/service/ProductServiceTest.java` and `src/test/java/com/fatmanur/ecommerce/product/controller/ProductControllerTest.java`
- [x] T028 [P] [US2] Extend `StockServiceTest` with unit tests verifying stock mutations (`adjust`, `reserveStock`, `releaseStock`, `reverseConsumeStock`) and dual `@CacheEvict` metadata for both `"stocks"` and `"products"` caches in `src/test/java/com/fatmanur/ecommerce/stock/service/StockServiceTest.java`

### Implementation for User Story 2

- [x] T029 [P] [US2] Verify public `GET /api/v1/stocks/{productId}` with zero-stock fallback for existing non-deleted products without inventory rows (`Inventory.availableQuantity`, `Inventory.reservedQuantity` per `data-model.md`) and `ADMIN`-only `PUT /api/v1/stocks/{productId}` in `src/main/java/com/fatmanur/ecommerce/stock/controller/StockController.java` and `src/main/java/com/fatmanur/ecommerce/stock/service/StockService.java`
- [x] T030 [P] [US2] Verify `AddToCartRequest` (`AddToCartRequest.productId`, `AddToCartRequest.quantity` per `data-model.md`), `CartItem` (`CartItem.productId`, `CartItem.name`, `CartItem.price`, `CartItem.quantity` per `data-model.md`), and `CartResponse` (`CartResponse.items`, `CartResponse.totalPrice` per `data-model.md`) immutable records in `src/main/java/com/fatmanur/ecommerce/cart/dto/AddToCartRequest.java`, `src/main/java/com/fatmanur/ecommerce/cart/dto/CartItem.java`, and `src/main/java/com/fatmanur/ecommerce/cart/dto/CartResponse.java`
- [x] T031 [US2] Verify `CUSTOMER`-only `@PreAuthorize("hasRole('CUSTOMER')")` access control and `@Valid` request binding on `CartController` in `src/main/java/com/fatmanur/ecommerce/cart/controller/CartController.java`
- [x] T032 [US2] Verify `CartService` active/non-deleted product validation, missing/zero-stock rejection, cumulative quantity `<= 10` and `<= availableQuantity` guards, server-authoritative `BigDecimal` (`scale = 2`, `RoundingMode.HALF_UP`) pricing, 7-day sliding TTL, read-time stale item pruning, and zero-PII `"User not found"` error handling in `src/main/java/com/fatmanur/ecommerce/cart/service/CartService.java`
- [x] T033 [US2] Update `ProductService#getById` to populate `ProductResponse.availableQuantity` via `inventoryRepository.findByProductId(id).map(Inventory::getAvailableQuantity).orElse(0)` while keeping `findByIdAndDeletedFalse(id)` (so `active = false` products remain readable directly) and `@Cacheable(value = "products", key = "#id")` in `src/main/java/com/fatmanur/ecommerce/product/service/ProductService.java`
- [x] T034 [US2] Update `ProductService#create`, `update`, and `toggleActive` mapping to populate `ProductResponse.availableQuantity` (`0` on create, live lookup or `0` on update/toggleActive) in `src/main/java/com/fatmanur/ecommerce/product/service/ProductService.java`

**Checkpoint**: User Stories 1 AND 2 are independently functional and verified — core catalog browsing, product detail, stock lookup, cache consistency, and customer add-to-cart are complete.

---

## Phase 5: User Story 3 - Keyword Product Search (Priority: P2)

**Goal**: Enable case-insensitive partial product name search via `q` (and fallback `keyword` alias) on the unified `GET /api/v1/products` endpoint while preserving backward compatibility and `400` missing-param validation on legacy `GET /api/v1/products/search`.

**Independent Test**: Query `GET /api/v1/products?q=pro`, `?q=%20%20`, `?keyword=Mac`, and legacy `GET /api/v1/products/search?keyword=pro` (plus missing `keyword`); verify case-insensitive matching, wildcard escaping, exclusion of soft-deleted/inactive items, and `400 Bad Request` when legacy `keyword` is omitted.

### Tests for User Story 3

- [x] T035 [P] [US3] Add unit tests in `ProductServiceTest` for keyword search (exact, partial, mixed-case, trimmed whitespace, SQL LIKE wildcard escaping `%`/`_`/`\`, blank keyword no-op on unified query, exclusion of inactive and soft-deleted products) in `src/test/java/com/fatmanur/ecommerce/product/service/ProductServiceTest.java`
- [x] T036 [P] [US3] Add WebMvc tests in `ProductControllerTest` and `GlobalExceptionHandlerTest` verifying `GET /api/v1/products?q=...`, `?keyword=...` fallback alias precedence, legacy `GET /api/v1/products/search?keyword=...`, and `400 Bad Request` (`MissingServletRequestParameterException`) when required `keyword` is omitted in `src/test/java/com/fatmanur/ecommerce/product/controller/ProductControllerTest.java` and `src/test/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandlerTest.java`

### Implementation for User Story 3

- [x] T037 [US3] Wire optional `q` (preferred) and `keyword` (fallback alias) parameters on `GET /api/v1/products` and refactor legacy `GET /api/v1/products/search` (`@RequestParam String keyword`) to delegate to the unified `Specification`-backed `ProductService` query with validated `page`/`size` in `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java` and `src/main/java/com/fatmanur/ecommerce/product/service/ProductService.java`
- [x] T038 [US3] Implement and verify trimmed case-insensitive `LIKE` keyword predicate with `%`/`_`/`\` escaping and blank-string no-op semantics in `src/main/java/com/fatmanur/ecommerce/product/specification/ProductSpecification.java`

**Checkpoint**: User Story 3 is independently functional — unified and legacy keyword searches exclude inactive/deleted products and validate parameters cleanly.

---

## Phase 6: User Story 4 - Multi-Category Product Filtering (Priority: P2)

**Goal**: Filter active non-deleted products by one or multiple categories using union (OR) semantics via `categoryIds` / `categoryId` on `GET /api/v1/products` and legacy `GET /api/v1/products/category/{categoryId}`.

**Independent Test**: Query `GET /api/v1/products?categoryIds=1,2`, `?categoryIds=1&categoryIds=2`, `?categoryId=1`, `?categoryIds=9999`, and `GET /api/v1/products/category/1`; verify union matching, inactive/deleted exclusion, empty page for unknown category, and `400 Bad Request` for non-positive or non-numeric category IDs.

### Tests for User Story 4

- [x] T039 [P] [US4] Add unit tests in `ProductServiceTest` verifying single-category (`categoryId`), multi-category union (`categoryIds`), unknown category empty page, inactive/deleted exclusion, and `InvalidCatalogQueryException` on non-positive category IDs (`<= 0`) in `src/test/java/com/fatmanur/ecommerce/product/service/ProductServiceTest.java`
- [x] T040 [P] [US4] Add WebMvc tests in `ProductControllerTest` verifying `GET /api/v1/products?categoryIds=1,2`, repeated `?categoryIds=1&categoryIds=2`, legacy `GET /api/v1/products/category/{categoryId}`, and `400 Bad Request` for non-positive or non-numeric category IDs in `src/test/java/com/fatmanur/ecommerce/product/controller/ProductControllerTest.java`

### Implementation for User Story 4

- [x] T041 [US4] Refactor `ProductService` category resolution (`categoryIds` precedence over legacy `categoryId`), positive-ID validation, and legacy `getByCategoryId` delegation to the unified `Specification`-backed catalog query (`deleted = false AND active = true`) in `src/main/java/com/fatmanur/ecommerce/product/service/ProductService.java`
- [x] T042 [US4] Update legacy `ProductController#getByCategoryId` to validate `categoryId`/`page`/`size` and return `availableQuantity`-enriched active products in `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java`

**Checkpoint**: User Story 4 is independently functional — single- and multi-category filtering work across both unified and legacy endpoints.

---

## Phase 7: User Story 5 - Price Range & Unified Combined Filtering (Priority: P2)

**Goal**: Support inclusive `minPrice`-only, `maxPrice`-only, and two-sided `BigDecimal` price filtering simultaneously alongside keyword search and multi-category selection on `GET /api/v1/products`, while keeping legacy `GET /api/v1/products/price` backward-compatible with strict `400` validation.

**Independent Test**: Query boundary prices (`minPrice`-only, `maxPrice`-only, two-sided inclusive), full combined `GET /api/v1/products?q=pro&categoryIds=1,3&minPrice=5000&maxPrice=70000&page=0&size=12`, legacy `GET /api/v1/products/price`, and invalid bounds (`minPrice < 0`, `maxPrice < 0`, `minPrice > maxPrice`, missing legacy params, non-numeric prices).

### Tests for User Story 5

- [x] T043 [P] [US5] Add unit tests in `ProductServiceTest` covering inclusive two-sided `BigDecimal` price bounds, `minPrice`-only, `maxPrice`-only, simultaneous `q` + `categoryIds` + `minPrice` + `maxPrice` intersection, and `InvalidCatalogQueryException` for negative `minPrice`, negative `maxPrice`, and `minPrice > maxPrice` in `src/test/java/com/fatmanur/ecommerce/product/service/ProductServiceTest.java`
- [x] T044 [P] [US5] Add WebMvc tests in `ProductControllerTest` and `GlobalExceptionHandlerTest` verifying unified `GET /api/v1/products` with combined `q` + `categoryIds` + `minPrice` + `maxPrice`, legacy `GET /api/v1/products/price`, and `400 Bad Request` for missing required legacy `minPrice`/`maxPrice`, negative prices, `minPrice > maxPrice`, and non-numeric price type mismatch in `src/test/java/com/fatmanur/ecommerce/product/controller/ProductControllerTest.java` and `src/test/java/com/fatmanur/ecommerce/handler/GlobalExceptionHandlerTest.java`

### Implementation for User Story 5

- [x] T045 [US5] Expose optional `minPrice` and `maxPrice` (`BigDecimal`) query parameters alongside `q`/`keyword` and `categoryIds`/`categoryId` on `GET /api/v1/products` in `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java`
- [x] T046 [US5] Refactor legacy `GET /api/v1/products/price` (keeping required `minPrice`/`maxPrice` backward-compatible) to delegate to the unified `ProductService` query with strict bound validation (`minPrice >= 0`, `maxPrice >= 0`, `minPrice <= maxPrice`) in `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java` and `src/main/java/com/fatmanur/ecommerce/product/service/ProductService.java`
- [x] T047 [US5] Audit and remove unused non-active legacy finder methods in `ProductRepository` (preserving `findByIdAndDeletedFalse` and `existsByIdAndDeletedFalse`) so no public catalog path can bypass `active = true` in `src/main/java/com/fatmanur/ecommerce/product/repository/ProductRepository.java`

**Checkpoint**: All five backend user stories (US1–US5) are independently functional and verified.

---

## Phase 8: Polish & Cross-Cutting Concerns

**Purpose**: Final constitutional compliance audit, OpenAPI accuracy, category service tests, and full test-suite verification

- [x] T048 [P] Audit `ProductController`, `ProductService`, `StockService`, `CartService`, and `GlobalExceptionHandler` to confirm zero `float`/`double` monetary math, zero PII or stack trace leaks in logs/errors, and strict DTO-only controller boundaries across `src/main/java/com/fatmanur/ecommerce/`
- [ ] T049 [P] Verify SpringDoc OpenAPI documentation accurately reflects unified `GET /api/v1/products` query parameters, updated `ProductResponse.availableQuantity`, and legacy endpoints in `src/main/java/com/fatmanur/ecommerce/product/controller/ProductController.java`
- [x] T050 [P] Add unit tests for `CategoryService` verifying `findByDeletedFalse` filtering, `CategoryResponse` mapping, and `CategoryNotFoundException` handling in `src/test/java/com/fatmanur/ecommerce/category/service/CategoryServiceTest.java`
- [x] T051 Run the full backend automated test suite (`./mvnw test`) and confirm 100% pass rate with zero failing or skipped tests across `product`, `category`, `stock`, `cart`, and `handler` packages

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: Complete (`T001`–`T003` all `[x]`).
- **Foundational (Phase 2)**: Remaining tasks `T008`–`T014` BLOCK remaining implementation work in Phases 3–7.
- **User Stories (Phases 3–7)**:
  - **US1 (P1 - MVP)** depends on `T008`–`T013`.
  - **US2 (P1)** remaining tasks (`T027`, `T028`, `T033`, `T034`) depend on `T009`, `T010`, and `T014`.
  - **US3 (P2)**, **US4 (P2)**, and **US5 (P2)** depend on Foundational (`T008`–`T013`) and US1's unified `ProductService` query (`T021`–`T023`); US3–US5 can be implemented sequentially or in parallel on separate query dimensions.
- **Polish (Phase 8)**: Depends on all User Stories (Phases 3–7) completing.

### User Story Dependencies

- **US1 (P1)**: Independent after Foundational (`T008`–`T013`).
- **US2 (P1)**: Independent after Foundational (`T009`, `T010`, `T014`); stock & cart core already shipped (`T024`–`T026`, `T029`–`T032`).
- **US3 (P2)**: Extends US1's unified `GET /api/v1/products` and legacy `/products/search`.
- **US4 (P2)**: Extends US1's unified `GET /api/v1/products` and legacy `/products/category/{categoryId}`.
- **US5 (P2)**: Completes combined price + keyword + category intersection on `GET /api/v1/products` and legacy `/products/price`.

### Within Each User Story

- Write/update tests first (`ProductServiceTest`, `ProductControllerTest`, `CategoryControllerTest`, `StockServiceTest`, `GlobalExceptionHandlerTest`), confirm they fail before implementation.
- Update DTOs/specifications/repositories → service validation & batch stock mapping → controller endpoints.
- Verify `./mvnw test` after each checkpoint.

### Parallel Opportunities

- **Foundational**: `T008` (`InvalidCatalogQueryException`), `T009` (`ProductResponse`), `T010` (`InventoryRepository`), `T011` (`ProductRepository`), `T012` (`ProductSpecification`), `T013` (`GlobalExceptionHandler`), and `T014` (`StockService`) touch distinct files (`T013` needs `T008`; `T012` is independent of `T008`–`T011`).
- **US1 Tests**: `T015` (`CategoryControllerTest`), `T016` (`ProductServiceTest`), and `T017` (`ProductControllerTest`) run in parallel.
- **US2 Tests**: `T027` (`ProductServiceTest`/`ProductControllerTest`) and `T028` (`StockServiceTest`) run in parallel.
- **Polish**: `T048`, `T049`, and `T050` run in parallel prior to final `T051` (`./mvnw test`).

---

## Parallel Example: Foundational Phase (Remaining Tasks)

```bash
# Launch independent foundational files together:
Task: "T008 Create InvalidCatalogQueryException in src/main/java/com/fatmanur/ecommerce/product/exception/InvalidCatalogQueryException.java"
Task: "T009 Enrich ProductResponse with availableQuantity in src/main/java/com/fatmanur/ecommerce/product/dto/ProductResponse.java"
Task: "T010 Add findByProductIdIn in src/main/java/com/fatmanur/ecommerce/stock/repository/InventoryRepository.java"
Task: "T011 Extend ProductRepository with JpaSpecificationExecutor + @EntityGraph in src/main/java/com/fatmanur/ecommerce/product/repository/ProductRepository.java"
Task: "T012 Create ProductSpecification in src/main/java/com/fatmanur/ecommerce/product/repository/ProductSpecification.java"
Task: "T014 Add dual CacheEvict ('stocks' + 'products') in src/main/java/com/fatmanur/ecommerce/stock/service/StockService.java"
```

---

## Implementation Strategy

### MVP First (Phase 2 Foundational + US1 & US2)

1. Complete remaining Foundational tasks (`T008`–`T014`).
2. Complete US1 (`T015`–`T017`, `T021`–`T023`) and US2 (`T027`–`T028`, `T033`–`T034`).
3. **STOP and VALIDATE**: Run `./mvnw test` to confirm public catalog listing, pagination, `availableQuantity` enrichment, dual cache eviction, product detail, stock lookup, and customer add-to-cart are 100% green.

### Incremental Delivery

1. Deliver US3 (Keyword Search: `T035`–`T038`) → validate independently.
2. Deliver US4 (Multi-Category Filtering: `T039`–`T042`) → validate independently.
3. Deliver US5 (Price Range & Combined Filtering: `T043`–`T047`) → validate independently.
4. Complete Polish & Cross-Cutting (`T048`–`T051`) → final `./mvnw test` gate.

---

## Summary Count

| Phase / Scope | Total Tasks | Completed `[x]` | Remaining `[ ]` |
|---|---:|---:|---:|
| Phase 1: Setup | 3 | 3 | 0 |
| Phase 2: Foundational | 11 | 11 | 0 |
| Phase 3: US1 — Public Catalog Listing & Pagination (P1) | 9 | 9 | 0 |
| Phase 4: US2 — Product Detail, Stock & Add-to-Cart (P1) | 11 | 11 | 0 |
| Phase 5: US3 — Keyword Product Search (P2) | 4 | 4 | 0 |
| Phase 6: US4 — Multi-Category Filtering (P2) | 4 | 4 | 0 |
| Phase 7: US5 — Price Range & Unified Combined Filtering (P2) | 5 | 5 | 0 |
| Phase 8: Polish & Cross-Cutting | 4 | 3 | 1 |
| **Backend Total** | **51** | **50** | **1** |
