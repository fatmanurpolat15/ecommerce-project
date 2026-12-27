package com.fatmanur.ecommerce.product.service;

import com.fatmanur.ecommerce.category.entity.Category;
import com.fatmanur.ecommerce.category.repository.CategoryRepository;
import com.fatmanur.ecommerce.product.dto.ProductRequest;
import com.fatmanur.ecommerce.product.dto.ProductResponse;
import com.fatmanur.ecommerce.product.entity.Product;
import com.fatmanur.ecommerce.product.exception.InvalidCatalogQueryException;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.repository.ProductRepository;
import com.fatmanur.ecommerce.product.specification.ProductSpecification;
import com.fatmanur.ecommerce.stock.entity.Inventory;
import com.fatmanur.ecommerce.stock.repository.InventoryRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private InventoryRepository inventoryRepository;

    @InjectMocks
    private ProductService productService;

    private Category category(Long id, String name) {
        return Category.builder()
                .id(id)
                .name(name)
                .description(name + " description")
                .deleted(false)
                .build();
    }

    private Product product(Long id, String name, String price, Category category, boolean active) {
        return Product.builder()
                .id(id)
                .name(name)
                .description(name + " desc")
                .price(new BigDecimal(price))
                .currency("TRY")
                .imageUrl("https://cdn.example.com/" + id + ".png")
                .category(category)
                .active(active)
                .deleted(false)
                .build();
    }

    private Inventory inventory(Product product, int available) {
        return Inventory.builder()
                .id(100L + product.getId())
                .product(product)
                .availableQuantity(available)
                .reservedQuantity(0)
                .build();
    }

    // ==================== US1: Public Catalog Listing, Stock Enrichment & Pagination ====================

    @Test
    @DisplayName("getProducts enriches page via single batched findByProductIdIn call, defaults missing stock to 0, and sorts id DESC")
    @SuppressWarnings("unchecked")
    void getProducts_nonEmptyPage_batchesInventoryLookupAndDefaultsMissingToZero() {
        Category electronics = category(1L, "Electronics");
        Product p1 = product(10L, "Pro Laptop", "55000.00", electronics, true);
        Product p2 = product(9L, "Zero Stock Mouse", "999.90", electronics, true);

        Pageable expectedPageable = PageRequest.of(0, 12, Sort.by("id").descending());
        Page<Product> productPage = new PageImpl<>(List.of(p1, p2), expectedPageable, 2);

        when(productRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(productPage);
        when(inventoryRepository.findByProductIdIn(List.of(10L, 9L))).thenReturn(List.of(inventory(p1, 7)));

        Page<ProductResponse> result = productService.getProducts(null, null, null, null, 0, 12);

        assertEquals(2, result.getContent().size());
        assertEquals(7, result.getContent().get(0).availableQuantity());
        assertEquals(0, result.getContent().get(1).availableQuantity());
        assertEquals("Electronics", result.getContent().get(0).categoryName());

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(productRepository).findAll(any(Specification.class), pageableCaptor.capture());
        assertEquals(0, pageableCaptor.getValue().getPageNumber());
        assertEquals(12, pageableCaptor.getValue().getPageSize());
        assertEquals(Sort.by("id").descending(), pageableCaptor.getValue().getSort());

        verify(inventoryRepository, times(1)).findByProductIdIn(List.of(10L, 9L));
        verifyNoMoreInteractions(inventoryRepository);
    }

    @Test
    @DisplayName("getProducts skips inventoryRepository completely when page is empty")
    @SuppressWarnings("unchecked")
    void getProducts_emptyPage_skipsInventoryLookup() {
        Pageable pageable = PageRequest.of(5, 12, Sort.by("id").descending());
        when(productRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));

        Page<ProductResponse> result = productService.getProducts(null, List.of(9999L), null, null, 5, 12);

        assertTrue(result.isEmpty());
        assertEquals(0, result.getTotalElements());
        verifyNoInteractions(inventoryRepository);
    }

    @Test
    @DisplayName("getProducts rejects invalid pagination, price bounds, and non-positive category IDs with InvalidCatalogQueryException")
    void getProducts_invalidQueryParams_throwsInvalidCatalogQueryException() {
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, null, null, null, -1, 12));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, null, null, null, 0, 0));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, null, null, null, 0, 51));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, null, new BigDecimal("-0.01"), null, 0, 12));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, null, null, new BigDecimal("-1.00"), 0, 12));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, null, new BigDecimal("500.00"), new BigDecimal("100.00"), 0, 12));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, List.of(0L), null, null, 0, 12));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, List.of(1L, -2L), null, null, 0, 12));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getProducts(null, Arrays.asList(1L, null), null, null, 0, 12));

        verifyNoInteractions(productRepository, inventoryRepository);
    }

    // ==================== Specification Predicates: US1, US3, US4, US5 ====================

    @Test
    @DisplayName("ProductSpecification.escapeLikePattern escapes backslash, percent, and underscore")
    void escapeLikePattern_escapesSqlWildcards() {
        assertEquals("100\\%\\_\\\\pro", ProductSpecification.escapeLikePattern("100%_\\pro"));
        assertEquals("macbook pro", ProductSpecification.escapeLikePattern("macbook pro"));
    }

    @Test
    @DisplayName("ProductSpecification applies deleted=false, active=true, escaped keyword LIKE, category IN, and inclusive min/max price")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void buildPublicCatalogSpec_allFilters_buildsAllExpectedPredicates() {
        Root<Product> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Path deletedPath = mock(Path.class);
        Path activePath = mock(Path.class);
        Path namePath = mock(Path.class);
        Path categoryPath = mock(Path.class);
        Path categoryIdPath = mock(Path.class);
        Path pricePath = mock(Path.class);
        Expression<String> lowerName = mock(Expression.class);

        when(root.get("deleted")).thenReturn(deletedPath);
        when(root.get("active")).thenReturn(activePath);
        when(root.get("name")).thenReturn(namePath);
        when(root.get("category")).thenReturn(categoryPath);
        when(categoryPath.get("id")).thenReturn(categoryIdPath);
        when(root.get("price")).thenReturn(pricePath);
        when(cb.lower(namePath)).thenReturn(lowerName);

        Predicate pDeleted = mock(Predicate.class);
        Predicate pActive = mock(Predicate.class);
        Predicate pKeyword = mock(Predicate.class);
        Predicate pCategory = mock(Predicate.class);
        Predicate pMinPrice = mock(Predicate.class);
        Predicate pMaxPrice = mock(Predicate.class);
        Predicate pCombined = mock(Predicate.class);

        when(cb.isFalse(deletedPath)).thenReturn(pDeleted);
        when(cb.isTrue(activePath)).thenReturn(pActive);
        when(cb.like(lowerName, "%50\\%\\_pro%", '\\')).thenReturn(pKeyword);
        when(categoryIdPath.in(List.of(1L, 3L))).thenReturn(pCategory);
        when(cb.greaterThanOrEqualTo(pricePath, new BigDecimal("5000.00"))).thenReturn(pMinPrice);
        when(cb.lessThanOrEqualTo(pricePath, new BigDecimal("70000.00"))).thenReturn(pMaxPrice);
        when(cb.and(any(Predicate[].class))).thenReturn(pCombined);

        Specification<Product> spec = ProductSpecification.buildPublicCatalogSpec(
                "  50%_Pro  ",
                List.of(1L, 3L),
                new BigDecimal("5000.00"),
                new BigDecimal("70000.00"));

        Predicate result = spec.toPredicate(root, query, cb);

        assertSame(pCombined, result);
        verify(cb).isFalse(deletedPath);
        verify(cb).isTrue(activePath);
        verify(cb).like(lowerName, "%50\\%\\_pro%", '\\');
        verify(categoryIdPath).in(List.of(1L, 3L));
        verify(cb).greaterThanOrEqualTo(pricePath, new BigDecimal("5000.00"));
        verify(cb).lessThanOrEqualTo(pricePath, new BigDecimal("70000.00"));
    }

    @Test
    @DisplayName("ProductSpecification treats blank keyword as no-op and supports single-sided minPrice-only or maxPrice-only")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void buildPublicCatalogSpec_blankKeywordAndSingleSidedPrices_appliesOnlyPresentPredicates() {
        Root<Product> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Path deletedPath = mock(Path.class);
        Path activePath = mock(Path.class);
        Path pricePath = mock(Path.class);
        when(root.get("deleted")).thenReturn(deletedPath);
        when(root.get("active")).thenReturn(activePath);
        when(root.get("price")).thenReturn(pricePath);
        when(cb.isFalse(deletedPath)).thenReturn(mock(Predicate.class));
        when(cb.isTrue(activePath)).thenReturn(mock(Predicate.class));
        when(cb.greaterThanOrEqualTo(pricePath, new BigDecimal("100.00"))).thenReturn(mock(Predicate.class));
        when(cb.lessThanOrEqualTo(pricePath, new BigDecimal("500.00"))).thenReturn(mock(Predicate.class));
        when(cb.and(any(Predicate[].class))).thenReturn(mock(Predicate.class));

        // minPrice-only with blank keyword
        ProductSpecification.buildPublicCatalogSpec("   ", null, new BigDecimal("100.00"), null)
                .toPredicate(root, query, cb);
        verify(cb, never()).like(any(), anyString(), anyChar());
        verify(cb).greaterThanOrEqualTo(pricePath, new BigDecimal("100.00"));
        verify(cb, never()).lessThanOrEqualTo(eq(pricePath), any(BigDecimal.class));

        // maxPrice-only
        ProductSpecification.buildPublicCatalogSpec(null, null, null, new BigDecimal("500.00"))
                .toPredicate(root, query, cb);
        verify(cb).lessThanOrEqualTo(pricePath, new BigDecimal("500.00"));
    }

    // ==================== US2: Product Detail ====================

    @Test
    @DisplayName("getById returns active in-stock product with availableQuantity")
    void getById_activeInStock_returnsProductWithStock() {
        Category cat = category(1L, "Electronics");
        Product p = product(10L, "MacBook Pro", "65000.00", cat, true);
        when(productRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(p));
        when(inventoryRepository.findByProductId(10L)).thenReturn(Optional.of(inventory(p, 14)));

        ProductResponse response = productService.getById(10L);

        assertEquals(10L, response.id());
        assertEquals("MacBook Pro", response.name());
        assertEquals(new BigDecimal("65000.00"), response.price());
        assertTrue(response.active());
        assertEquals(14, response.availableQuantity());
    }

    @Test
    @DisplayName("getById returns availableQuantity = 0 when inventory row is absent")
    void getById_missingInventory_defaultsAvailableQuantityToZero() {
        Category cat = category(1L, "Electronics");
        Product p = product(11L, "Cable", "150.00", cat, true);
        when(productRepository.findByIdAndDeletedFalse(11L)).thenReturn(Optional.of(p));
        when(inventoryRepository.findByProductId(11L)).thenReturn(Optional.empty());

        ProductResponse response = productService.getById(11L);

        assertEquals(0, response.availableQuantity());
    }

    @Test
    @DisplayName("getById keeps non-deleted inactive (active=false) product readable directly with availableQuantity")
    void getById_inactiveNonDeletedProduct_returnsResponseWithActiveFalse() {
        Category cat = category(1L, "Electronics");
        Product inactive = product(12L, "Discontinued Watch", "3000.00", cat, false);
        when(productRepository.findByIdAndDeletedFalse(12L)).thenReturn(Optional.of(inactive));
        when(inventoryRepository.findByProductId(12L)).thenReturn(Optional.of(inventory(inactive, 4)));

        ProductResponse response = productService.getById(12L);

        assertEquals(12L, response.id());
        assertFalse(response.active());
        assertEquals(4, response.availableQuantity());
    }

    @Test
    @DisplayName("getById throws ProductNotFoundException (404) for soft-deleted or missing product")
    void getById_deletedOrMissing_throwsProductNotFoundException() {
        when(productRepository.findByIdAndDeletedFalse(999L)).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class, () -> productService.getById(999L));
        verifyNoInteractions(inventoryRepository);
    }

    // ==================== US3/US4/US5: Legacy Delegations & Mutations ====================

    @Test
    @DisplayName("Legacy getByCategoryId, searchByKeyword, and getByPriceRange delegate to unified Specification query")
    @SuppressWarnings("unchecked")
    void legacyMethods_delegateToUnifiedQuery() {
        when(productRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty());

        assertTrue(productService.getByCategoryId(1L, 0, 10).isEmpty());
        assertTrue(productService.searchByKeyword("pro", 0, 10).isEmpty());
        assertTrue(productService.getByPriceRange(new BigDecimal("10"), new BigDecimal("100"), List.of(1L, 2L), 3L, 0, 10).isEmpty());

        verify(productRepository, times(3)).findAll(any(Specification.class), any(Pageable.class));

        // resolveKeyword and resolveCategoryIds precedence + 8-arg getProducts overload
        assertEquals("pro", ProductService.resolveKeyword("pro", "ignored"));
        assertEquals("fallback", ProductService.resolveKeyword("   ", "fallback"));
        assertEquals("fallback", ProductService.resolveKeyword(null, "fallback"));
        assertNull(ProductService.resolveKeyword(null, null));

        assertEquals(List.of(1L, 2L), ProductService.resolveCategoryIds(List.of(1L, 2L), 3L));
        assertEquals(List.of(3L), ProductService.resolveCategoryIds(null, 3L));
        assertEquals(List.of(3L), ProductService.resolveCategoryIds(List.of(), 3L));
        assertNull(ProductService.resolveCategoryIds(null, null));

        assertTrue(productService.getProducts(
                "pro", "ignored", List.of(1L, 3L), 99L, new BigDecimal("5000"), new BigDecimal("70000"), 0, 12).isEmpty());
        assertTrue(productService.getProducts(
                "   ", "Mac", null, 4L, null, null, 0, 12).isEmpty());
        verify(productRepository, times(5)).findAll(any(Specification.class), any(Pageable.class));

        // Legacy validation still triggers InvalidCatalogQueryException
        assertThrows(InvalidCatalogQueryException.class, () -> productService.getByCategoryId(0L, 0, 10));
        assertThrows(InvalidCatalogQueryException.class,
                () -> productService.getByPriceRange(new BigDecimal("200"), new BigDecimal("100"), null, null, 0, 10));
    }

    @Test
    @DisplayName("update defaults null currency to TRY and populates live availableQuantity")
    void update_nullCurrency_defaultsToTryAndIncludesAvailableQuantity() {
        Category cat = category(2L, "Accessories");
        Product existing = product(20L, "Old Name", "100.00", cat, true);

        when(productRepository.findByIdAndDeletedFalse(20L)).thenReturn(Optional.of(existing));
        when(categoryRepository.findByIdAndDeletedFalse(2L)).thenReturn(Optional.of(cat));
        when(productRepository.save(existing)).thenReturn(existing);
        when(inventoryRepository.findByProductId(20L)).thenReturn(Optional.of(inventory(existing, 9)));

        ProductResponse response = productService.update(
                20L,
                new ProductRequest("New Name", "New Desc", new BigDecimal("150.00"), null, "https://img", 2L, true));

        assertEquals("TRY", existing.getCurrency());
        assertEquals("TRY", response.currency());
        assertEquals("New Name", response.name());
        assertEquals(9, response.availableQuantity());
    }
}
