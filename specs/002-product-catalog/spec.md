# Feature Specification: Product Catalog, Discovery & Product Detail (Backend Domain)

**Feature Branch**: `002-product-catalog`

**Created**: 2026-12-07

**Status**: Approved

**Input**: Phase 2 (2.1–2.5): Public product catalog listing and pagination, keyword search, multi-category filtering, price range filtering, product detail and stock lookup, and customer add-to-cart domain rules.

## Clarifications

### Session 2026-12-07

- Q: Should keyword search, multi-category selection, and optional single-sided or two-sided price bounds work together simultaneously, or remain mutually exclusive? → A: Unified combined filtering is required: keyword search, multi-category selection, and optional single-sided or two-sided price range bounds MUST work together simultaneously in a single catalog query, while keeping legacy dedicated search and price-range entry points backward-compatible.
- Q: How should inactive (`active = false`) products versus active out-of-stock (`active = true`, `stock = 0`) products behave in public catalog listings and product detail views? → A: Inactive (`active = false`) products MUST be excluded from all public catalog listing, search, and filter results, while remaining readable by direct identifier lookup so shoppers opening a direct link see them as unavailable ("Satışta Değil" / "Unavailable"). Active products with zero available stock (`active = true`, `availableQuantity = 0`) MUST remain visible in catalog listings, search, and filter results and MUST expose their available stock quantity in catalog summaries so storefronts can clearly mark them as Out of Stock ("Tükendi" / "Out of Stock").
- Q: Should user-selectable catalog sorting be included in Phase 2, and how should catalog state persistence behave? → A: User-selectable sorting is deferred to a future phase; Phase 2 retains deterministic newest-first default ordering across all catalog queries (with storefront URL persistence covering search keyword, selected categories, price bounds, and page position).
- Q: How should the system handle invalid catalog pagination or filter query parameters? → A: The system MUST strictly reject invalid catalog query parameters—including negative page index, page size below 1 or above 50, negative minimum or maximum price, minimum price greater than maximum price, syntactically invalid parameter types, and missing required parameters on legacy endpoints—with a standardized `400 Bad Request` error response.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Public Product Catalog Listing & Pagination (Priority: P1)

Any visitor (unauthenticated guest, customer, or administrator) requests the public product catalog in paginated slices along with the list of available product categories, receiving accurate active product summaries (including current stock availability), pagination metadata, and consistent ordering without requiring authentication.

**Why this priority**: The browsable catalog and category directory are the entry point to the entire storefront; without reliable public catalog reads, stock visibility, and pagination, shoppers cannot discover products accurately.

**Independent Test**: Can be fully tested by requesting paginated product lists and the category directory as an anonymous user, verifying that soft-deleted and inactive items are excluded, active out-of-stock products remain listed with `0` available quantity, pagination metadata accurately reflects total counts and page boundaries, and responses return complete product summaries with exact decimal prices.

**Acceptance Scenarios**:

1. **Given** an active catalog containing multiple non-deleted active products and categories, **When** a visitor requests the first page of products with a valid page number and page size, **Then** the system returns that page of products ordered newest-first by default—each including its current available stock quantity—along with total item count, total page count, current page index, page size, and first/last/empty indicators.
2. **Given** a catalog containing soft-deleted products, inactive (`active = false`) products, and soft-deleted categories, **When** a visitor requests the product list or category directory, **Then** soft-deleted products, inactive products, and soft-deleted categories are excluded from all listing results and totals.
3. **Given** an active product has `0` available stock (or no inventory record yet), **When** a visitor requests the public product catalog, **Then** the product remains included in the catalog results and reports `0` available quantity so storefronts can display an "Out of Stock" indicator.
4. **Given** a catalog with more active products than fit on a single page, **When** a visitor requests subsequent pages, **Then** each page returns the corresponding non-overlapping slice of products with consistent ordering.

---

### User Story 2 - Product Detail, Stock Availability & Customer Add-to-Cart (Priority: P1)

A visitor retrieves complete details and real-time stock availability for a single product, and an authenticated customer adds a chosen quantity of an in-stock active product to their personal shopping cart under strict server-side pricing, stock, and per-item quantity limits.

**Why this priority**: Viewing product details, verifying stock availability, and adding items to the cart form the core shopping conversion path and enforce critical financial, inventory, and authorization invariants.

**Independent Test**: Can be fully tested by retrieving active, inactive, and out-of-stock products and their stock status anonymously, attempting cart additions across guest, administrator, and customer personas, and verifying stock checks, cumulative quantity limits, and server-authoritative pricing.

**Acceptance Scenarios**:

1. **Given** a non-deleted active product exists with an inventory record showing 10 available units, **When** any visitor requests the product detail and stock status, **Then** the system returns full product information (identifier, name, description, exact decimal price, currency, image reference, category name, active status, available quantity) and stock availability (10 available, 0 reserved).
2. **Given** a non-deleted inactive (`active = false`) product exists, **When** any visitor opens it directly by its product identifier, **Then** the product detail request succeeds with `active = false` (allowing the storefront to present it as unavailable), while any attempt to add it to a shopping cart is rejected with a not-found error.
3. **Given** a non-deleted product exists without an inventory record yet, **When** any visitor requests its product detail or stock status, **Then** both succeed and report `0` available units (and `0` reserved units on stock lookup) rather than failing with a not-found error.
4. **Given** an authenticated customer requests to add 2 units of an active product that has 10 available units and 0 units currently in their cart, **When** the cart addition is processed, **Then** the system records 2 units in the customer's cart using the server's authoritative product name and exact decimal price.
5. **Given** an authenticated customer already has 8 units of a product in their cart and the product has 10 available units, **When** the customer adds 3 more units, **Then** the system rejects the request because the cumulative quantity (11) exceeds the maximum limit of 10 units per product.
6. **Given** an authenticated customer requests to add 4 units of an active product that only has 3 available units, **When** the cart addition is processed, **Then** the system rejects the request with an insufficient-stock error and leaves the cart unchanged.
7. **Given** an authenticated administrator or an unauthenticated guest attempts to add a product to the cart, **When** the request is received, **Then** the system rejects the request as unauthorized or forbidden without modifying any cart.

---

### User Story 3 - Keyword Product Search (Priority: P2)

A visitor searches the catalog by entering a text keyword—either alone or combined with category and price filters—and receives paginated active products matching the keyword regardless of letter casing.

**Why this priority**: Direct keyword search allows shoppers who already know what product or brand they want to locate items immediately without paging through the full catalog.

**Independent Test**: Can be fully tested by querying the catalog with exact, partial, mixed-case, whitespace-only, and non-matching keywords—alone and combined with category and price criteria—verifying case-insensitive partial matching, exclusion of inactive/deleted items, and accurate pagination metadata.

**Acceptance Scenarios**:

1. **Given** active products named "MacBook Pro 14" and "AirPods Pro 2" exist in the catalog, **When** a visitor searches with the keyword "pro", **Then** the system returns a paginated result containing both products regardless of letter case.
2. **Given** a catalog with no active products matching the keyword "NonExistentGadget", **When** a visitor submits that search keyword, **Then** the system returns an empty paginated result with zero total elements.
3. **Given** a soft-deleted or inactive (`active = false`) product whose name matches the search keyword, **When** a visitor searches for that keyword, **Then** that product is excluded from search results.

---

### User Story 4 - Multi-Category Product Filtering (Priority: P2)

A visitor filters the catalog by selecting one or multiple product categories simultaneously—alone or alongside keyword search and price bounds—and receives paginated active products belonging to any of the selected categories.

**Why this priority**: Technology shoppers frequently compare products across related categories (for example, Keyboards and Mice together) and rely on category filtering to narrow the catalog quickly.

**Independent Test**: Can be fully tested by requesting products with a single category identifier, multiple category identifiers, and non-existent category identifiers, verifying union (OR) matching across selected categories, exclusion of inactive/deleted items, and pagination accuracy.

**Acceptance Scenarios**:

1. **Given** active products exist in categories "Computers", "Phones", and "Keyboards", **When** a visitor filters by both "Computers" and "Phones", **Then** the system returns a paginated list containing only non-deleted active products from either "Computers" or "Phones".
2. **Given** a visitor filters by a single category identifier, **When** the request is processed, **Then** the system returns only non-deleted active products belonging to that category.
3. **Given** a visitor filters by a category identifier that has no matching active products or does not exist, **When** the request is processed, **Then** the system returns an empty paginated result with zero total elements.

---

### User Story 5 - Price Range & Unified Combined Filtering (Priority: P2)

A visitor filters the catalog by specifying a minimum price, a maximum price, or both—alone or combined simultaneously with selected categories and a keyword search—and receives paginated active products satisfying all supplied criteria.

**Why this priority**: Budget-based filtering is a primary decision factor for e-commerce buyers and must compose cleanly with keyword search and category selection without artificial bounds or dropped filters.

**Independent Test**: Can be fully tested by querying boundary prices (exact minimum, exact maximum, min-only, max-only, below minimum, above maximum), combined keyword + multi-category + price queries, and invalid filter inputs.

**Acceptance Scenarios**:

1. **Given** active products priced at 1,499.99, 5,999.99, and 12,999.99, **When** a visitor filters for prices between 1,499.99 and 5,999.99 inclusive, **Then** the system returns both the 1,499.99 and 5,999.99 products and excludes the 12,999.99 product.
2. **Given** active products priced at 1,499.99, 5,999.99, and 12,999.99, **When** a visitor provides only a minimum price of 5,000.00 (no maximum bound), **Then** the system returns the 5,999.99 and 12,999.99 products; **And When** a visitor provides only a maximum price of 5,999.99 (no minimum bound), **Then** the system returns the 1,499.99 and 5,999.99 products.
3. **Given** active products across multiple categories at varied prices and names, **When** a visitor supplies a keyword, multiple categories, and price bounds simultaneously, **Then** the system returns only active non-deleted products that match the keyword AND belong to one of the selected categories AND fall inclusively within the supplied price bounds.
4. **Given** a visitor submits invalid bounds such as a negative price or a minimum price greater than the maximum price, **When** the request is processed, **Then** the system rejects the request with a standardized bad-request error.

---

### Edge Cases

- **Invalid resource identifier format**: Requesting a product or stock lookup with a non-numeric identifier (e.g., `"abc"`) returns a standardized `400 Bad Request` error (never `500`), while unknown numeric identifiers return `404 Not Found`.
- **Soft-deleted vs. inactive vs. active out-of-stock products**:
  - Soft-deleted (`deleted = true`): hidden from all catalog listings/search/filters and returns `404 Not Found` on detail, stock, and cart operations.
  - Inactive (`deleted = false`, `active = false`): hidden from all public catalog listings, search, and filter results; remains readable on direct product detail lookup (`active = false`) so direct links render as unavailable; rejected with `404 Not Found` on add-to-cart.
  - Active out-of-stock (`deleted = false`, `active = true`, `availableQuantity = 0` or missing inventory row): remains visible in catalog listings, search, and filter results with `availableQuantity = 0`; readable on detail and stock lookup as `0` available; rejected with `400 Bad Request` insufficient-stock error on add-to-cart.
- **Product without an inventory record**: A non-deleted product with no inventory entry reports `0` available (and `0` reserved on stock lookup) without error, and any attempt to add it to a cart is rejected with an insufficient-stock error.
- **Stock freshness on catalog and detail reads**: When inventory changes (stock adjustment, reservation, release, or reversal), subsequent product detail and catalog reads reflect updated `availableQuantity` without serving stale cached stock figures.
- **Cumulative cart additions hitting limits**: Adding a product already in the customer's cart accumulates onto the existing cart quantity rather than overwriting it; if `existingQuantity + requestedQuantity` exceeds either 10 or the product's available stock, the addition is rejected and the previous cart quantity remains intact.
- **Stale/deactivated product already in cart**: When a customer's cart is later read, any item whose product has since been soft-deleted or deactivated is removed from the cart, and remaining items reflect current authoritative server names and prices.
- **Invalid pagination or filter bounds**: Requests with `page < 0`, `size < 1`, `size > 50`, `minPrice < 0`, `maxPrice < 0`, `minPrice > maxPrice`, invalid parameter types, or missing required query parameters on legacy endpoints are deterministically rejected with a standardized `400 Bad Request` error response.
- **Out-of-range page index**: Requesting a valid non-negative page number greater than or equal to the total available pages returns an empty page while preserving accurate total element and total page metadata.
- **Empty or whitespace-only search keyword**: Submitting a blank or whitespace-only keyword in the unified catalog query is treated as no keyword filter (returning all matching active products under any other active filters) without failing.
- **PII protection in errors and logs**: No customer email address, personal details, credentials, tokens, or internal system traces are ever included in error responses or operational logs during catalog, stock, or cart operations.

## Requirements *(mandatory)*

### Functional Requirements

#### Catalog Listing, Categories & Pagination (2.1)

- **FR-001**: WHEN any visitor (unauthenticated or authenticated) requests the product catalog, THE SYSTEM SHALL return a paginated list of non-deleted active products including identifier, name, description, exact decimal price, currency code, image reference, category name, active status, and current available stock quantity (`0` if no inventory record exists), along with total item count, total pages, current page index, page size, and boundary flags.
- **FR-002**: WHEN any visitor requests the category directory, THE SYSTEM SHALL return all non-deleted categories including identifier, name, and description without requiring authentication.
- **FR-003**: WHEN products are queried from the public catalog listing, search, category filter, or price filter, THE SYSTEM SHALL exclude all soft-deleted (`deleted = true`) AND all inactive (`active = false`) products from results and totals, while retaining active products that have zero available stock (`active = true`, `availableQuantity = 0`).
- **FR-004**: WHEN any catalog listing, search, or filter request is processed in Phase 2, THE SYSTEM SHALL order results deterministically newest-first (descending by product identifier). User-selectable sorting is explicitly deferred to a future phase.
- **FR-005**: IF a catalog request specifies invalid query parameters—specifically `page < 0`, `size < 1`, `size > 50`, `minPrice < 0`, `maxPrice < 0`, `minPrice > maxPrice`, a syntactically invalid parameter type, or a missing required query parameter on legacy search/price endpoints—THEN THE SYSTEM SHALL reject the request with a standardized `400 Bad Request` error response.
- **FR-006**: WHEN a catalog request specifies a valid non-negative page index beyond the last available page, THE SYSTEM SHALL return an empty item list while reporting accurate total element and total page counts.

#### Search, Multi-Category & Price Range Filtering (2.2, 2.3, 2.4)

- **FR-007**: WHEN a visitor submits a non-blank search keyword, THE SYSTEM SHALL trim surrounding whitespace, match non-deleted active products whose names contain the keyword using case-insensitive matching, and return paginated results; blank or whitespace-only keywords on the unified catalog endpoint SHALL be treated as no keyword filter.
- **FR-008**: WHEN a visitor selects one or more category identifiers, THE SYSTEM SHALL return paginated non-deleted active products belonging to any of the specified categories (union/OR semantics).
- **FR-009**: WHEN a visitor specifies a minimum price, a maximum price, or both, THE SYSTEM SHALL return paginated non-deleted active products whose exact decimal prices satisfy the supplied inclusive bound(s) (`price >= minPrice` when minimum is provided, `price <= maxPrice` when maximum is provided).
- **FR-010**: WHEN a visitor supplies any combination of keyword search, one or more category identifiers, and optional minimum and/or maximum price bounds on the primary catalog endpoint, THE SYSTEM SHALL evaluate all supplied criteria simultaneously (intersection/AND across filter dimensions, union/OR within selected categories), while maintaining backward compatibility for legacy dedicated category, search, and price-range query endpoints.

#### Product Detail & Stock Lookup (2.5)

- **FR-011**: WHEN any visitor requests a product by its identifier and a matching non-deleted product exists (whether `active = true` or `active = false`), THE SYSTEM SHALL return the complete product details including its active status and current available stock quantity (`0` if no inventory record exists) without requiring authentication.
- **FR-012**: IF a requested product does not exist or is soft-deleted, THEN THE SYSTEM SHALL return a standardized `404 Not Found` error without exposing internal system details.
- **FR-013**: WHEN any visitor requests stock availability for an existing non-deleted product that has an inventory record, THE SYSTEM SHALL return the product's available quantity and reserved quantity without requiring authentication.
- **FR-014**: IF a visitor requests stock availability for an existing non-deleted product that has no inventory record, THEN THE SYSTEM SHALL return a successful response reporting `0` available quantity and `0` reserved quantity.
- **FR-015**: IF a visitor requests stock availability for a product that does not exist or is soft-deleted, THEN THE SYSTEM SHALL return a standardized `404 Not Found` error.
- **FR-016**: IF a visitor provides a syntactically invalid product identifier (such as non-numeric text), THEN THE SYSTEM SHALL return a standardized `400 Bad Request` error rather than an internal server error.

#### Customer Add-to-Cart Rules (2.5)

- **FR-017**: WHEN an authenticated user with the Customer role submits a valid add-to-cart request containing a positive product identifier and a quantity between 1 and 10 inclusive, THE SYSTEM SHALL verify that the product exists, is not soft-deleted, and is active.
- **FR-018**: IF an add-to-cart request targets a product that does not exist, is soft-deleted, or is inactive, THEN THE SYSTEM SHALL reject the request with a standardized `404 Not Found` error and leave the cart unchanged.
- **FR-019**: IF an add-to-cart request targets a product with no inventory record or zero available stock, THEN THE SYSTEM SHALL reject the request with a standardized `400 Bad Request` insufficient-stock error and leave the cart unchanged.
- **FR-020**: WHEN an authenticated customer adds a product that already exists in their cart, THE SYSTEM SHALL accumulate the requested quantity onto the existing cart quantity rather than replacing it.
- **FR-021**: IF the resulting cumulative quantity for a product in the customer's cart would exceed 10 units, THEN THE SYSTEM SHALL reject the request with a standardized `400 Bad Request` quantity-limit error and preserve the existing cart state.
- **FR-022**: IF the resulting cumulative quantity for a product in the customer's cart would exceed the product's current available stock, THEN THE SYSTEM SHALL reject the request with a standardized `400 Bad Request` insufficient-stock error and preserve the existing cart state.
- **FR-023**: WHEN adding an item to a customer's cart, THE SYSTEM SHALL source the product name and exact decimal unit price (two fractional digits, half-up rounding) exclusively from the server's persisted product record and ignore any client-supplied pricing data.
- **FR-024**: IF an add-to-cart request is submitted by an unauthenticated visitor or an authenticated Administrator, THEN THE SYSTEM SHALL deny access (`401`/`403`) and make no changes to any shopping cart.
- **FR-025**: IF an add-to-cart request contains missing, malformed, non-positive product identifier, or out-of-range quantity values (below 1 or above 10), THEN THE SYSTEM SHALL reject the request with a standardized `400 Bad Request` validation error.
- **FR-026**: WHILE processing catalog, stock, and cart operations and reporting any resulting errors, THE SYSTEM SHALL never include customer personal identifying information (such as email addresses or names), credentials, tokens, or internal technical traces in logs or error responses.

### Key Entities

- **Product**: A catalog item available for discovery and potential purchase. Attributes include unique identifier, name, optional description, exact decimal price, ISO currency code (defaulting to Turkish Lira), optional image reference, associated category, active availability flag, soft-delete flag, and derived available stock quantity (`0` when no inventory record exists) exposed in catalog and detail views.
- **Category**: A classification grouping for products. Attributes include unique identifier, unique name, optional description, and soft-delete flag. One category contains zero or more products.
- **Inventory (Stock)**: Real-time stock availability associated one-to-one with a product. Attributes include unique identifier, associated product reference, available quantity (non-negative integer), reserved quantity (non-negative integer), and optimistic concurrency version. A product may temporarily have no inventory record, which represents zero available stock.
- **Shopping Cart & Cart Item**: A customer-scoped temporary collection of intended purchase items with an automatic expiration window. Each cart item holds the product identifier, server-authoritative product name, server-authoritative exact decimal unit price, and integer quantity (1 to 10). The cart exposes item entries and the exact decimal total price computed server-side.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of public catalog read operations (unified listing/filtering, category directory, legacy search/price/category reads, product detail, and stock lookup) succeed without authentication, exclude 100% of soft-deleted records, and exclude 100% of inactive (`active = false`) products from listing/search/filter responses while keeping active zero-stock products visible with `availableQuantity = 0`.
- **SC-002**: 100% of combined filter queries (any combination of keyword, multi-category, min-only/max-only/two-sided price bounds, and pagination) return accurate intersection results, accurate pagination totals, and deterministic newest-first ordering across consecutive pages with zero duplicate or skipped items under static data.
- **SC-003**: 100% of add-to-cart requests enforce server-authoritative pricing, exact two-decimal precision, Customer-only role access, stock sufficiency, and the maximum 10-units-per-product cumulative cap, rejecting 100% of invalid, unauthorized, inactive, or over-stock attempts with appropriate standardized error responses.
- **SC-004**: 0% of malformed identifiers, out-of-bounds pagination (`page < 0`, `size < 1`, `size > 50`), invalid price bounds (`minPrice < 0`, `maxPrice < 0`, `minPrice > maxPrice`), missing required query parameters, or invalid request bodies trigger unhandled `500` server errors; 100% return deterministic `400 Bad Request` error responses with zero leaked PII or stack traces.
- **SC-005**: 100% of existing non-deleted products without an inventory record report `0` available stock cleanly on catalog, detail, and stock lookups, and block cart addition cleanly with an insufficient-stock error.

## Assumptions

- **Approved Feature 2.5 Decisions Preserved**: All five previously approved product-detail and add-to-cart decisions remain locked and are incorporated into this specification: (1) guest add-to-cart flow redirects to sign-in on the storefront, (2) cart endpoints are strictly restricted to the Customer role (`ADMIN` denied), (3) add-to-cart validates `1..10` quantity, verifies server product/active/inventory state, accumulates quantities up to `min(10, availableQuantity)`, uses exact decimal precision, and eliminates email PII from error messages, (4) missing inventory records for existing non-deleted products return `0` available quantity rather than failing, and inactive products remain readable on direct detail as unavailable while blocked from cart addition, and (5) critical domain rules are covered by automated tests.
- **Currency Scope**: All products carry an explicit ISO currency code (defaulting to Turkish Lira, `TRY`); multi-currency conversion is out of scope for Phase 2.
- **Product & Category Administration Out of Scope**: Administrative creation, editing, deletion, activation toggling, and stock adjustment are administrative workflows outside Phase 2 shopper catalog scope, though their mutations must keep public catalog and stock reads consistent.
- **Search Scope**: Keyword search matches product names; full-text description search, fuzzy/typo tolerance, and relevance ranking are out of scope for Phase 2.
- **Sorting Scope**: User-selectable sorting (e.g., price ascending/descending) is deferred to a future phase; Phase 2 enforces deterministic newest-first ordering.
- **Cart Persistence Window**: Customer shopping carts are ephemeral and retain items for a sliding 7-day inactivity window.
