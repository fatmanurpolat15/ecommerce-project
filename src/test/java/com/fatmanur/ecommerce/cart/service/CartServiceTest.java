package com.fatmanur.ecommerce.cart.service;

import com.fatmanur.ecommerce.auth.exception.UserNotFoundException;
import com.fatmanur.ecommerce.cart.dto.AddToCartRequest;
import com.fatmanur.ecommerce.cart.dto.CartItem;
import com.fatmanur.ecommerce.cart.dto.CartItemResponse;
import com.fatmanur.ecommerce.cart.dto.CartResponse;
import com.fatmanur.ecommerce.cart.exception.CartQuantityLimitException;
import com.fatmanur.ecommerce.category.entity.Category;
import com.fatmanur.ecommerce.config.RedisConfig;
import com.fatmanur.ecommerce.product.entity.Product;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.repository.ProductRepository;
import com.fatmanur.ecommerce.stock.entity.Inventory;
import com.fatmanur.ecommerce.stock.exception.InsufficientStockException;
import com.fatmanur.ecommerce.stock.repository.InventoryRepository;
import com.fatmanur.ecommerce.user.entity.User;
import com.fatmanur.ecommerce.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    private static final Long USER_ID = 42L;
    private static final String CART_KEY = "cart:" + USER_ID;
    private static final Duration EXPECTED_TTL = Duration.ofDays(7);

    @Mock
    private RedisTemplate<String, CartItem> redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CartService cartService;

    private Category category(Long id, String name) {
        return Category.builder()
                .id(id)
                .name(name)
                .deleted(false)
                .build();
    }

    private Product activeProduct(Long id, String name, String price) {
        return Product.builder()
                .id(id)
                .name(name)
                .price(new BigDecimal(price))
                .currency("TRY")
                .imageUrl("https://cdn.example.com/product-" + id + ".jpg")
                .category(category(10L, "Electronics"))
                .active(true)
                .deleted(false)
                .build();
    }

    private Product product(Long id,
                            String name,
                            String price,
                            String currency,
                            String imageUrl,
                            Category category,
                            boolean active) {
        return Product.builder()
                .id(id)
                .name(name)
                .price(new BigDecimal(price))
                .currency(currency)
                .imageUrl(imageUrl)
                .category(category)
                .active(active)
                .deleted(false)
                .build();
    }

    private Inventory inventoryFor(Product product, int available) {
        return Inventory.builder()
                .id(100L + product.getId())
                .product(product)
                .availableQuantity(available)
                .reservedQuantity(0)
                .build();
    }

    // ==================== getCart: Empty & Batch Queries ====================

    @Test
    @DisplayName("getCart short-circuits on empty or null Redis cart with 0 DB queries (BE-FR-007, BE-SC-001)")
    void getCart_emptyOrNullRedisHash_returnsEmptyCartWithZeroDbQueries() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of());

        CartResponse emptyResponse = cartService.getCart(USER_ID);

        assertTrue(emptyResponse.items().isEmpty());
        assertEquals(new BigDecimal("0.00"), emptyResponse.subtotal());
        assertEquals(2, emptyResponse.subtotal().scale());
        assertEquals(new BigDecimal("0.00"), emptyResponse.totalPrice());
        assertEquals(2, emptyResponse.totalPrice().scale());
        assertEquals("TRY", emptyResponse.currency());
        assertEquals(0, emptyResponse.totalItemCount());
        verifyNoInteractions(productRepository, inventoryRepository);
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));

        when(hashOperations.entries(CART_KEY)).thenReturn(null);
        CartResponse nullResponse = cartService.getCart(USER_ID);
        assertTrue(nullResponse.items().isEmpty());
        assertEquals(new BigDecimal("0.00"), nullResponse.subtotal());
        assertEquals(new BigDecimal("0.00"), nullResponse.totalPrice());
        assertEquals("TRY", nullResponse.currency());
        assertEquals(0, nullResponse.totalItemCount());
        verifyNoInteractions(productRepository, inventoryRepository);
    }

    @Test
    @DisplayName("getCart batch-loads products and inventories in exactly 1 query each (BE-FR-002, BE-SC-001)")
    void getCart_multipleProducts_invokesBatchRepositoriesExactlyOnce() {
        Category laptops = category(1L, "Bilgisayar");
        Category audio = category(2L, "Ses");
        Category accessories = category(3L, "Aksesuar");

        Product p1 = product(10L, "MacBook Pro 14", "59999.99", "TRY", "https://cdn.example.com/mbp.jpg", laptops, true);
        Product p2 = product(11L, "Studio Headphones", "2499.50", "TRY", "https://cdn.example.com/hp.jpg", audio, true);
        Product p3 = product(12L, "USB-C Hub", "799.00", "TRY", null, accessories, true);

        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("10", new CartItem(10L, "Stale MBP", new BigDecimal("1.00"), 1));
        entries.put("11", new CartItem(11L, "Stale HP", new BigDecimal("1.00"), 2));
        entries.put("12", new CartItem(12L, "Stale Hub", new BigDecimal("1.00"), 3));

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(entries);
        when(productRepository.findByIdInAndDeletedFalse(List.of(10L, 11L, 12L))).thenReturn(List.of(p1, p2, p3));
        when(inventoryRepository.findByProductIdIn(Set.of(10L, 11L, 12L)))
                .thenReturn(List.of(inventoryFor(p1, 5), inventoryFor(p2, 8), inventoryFor(p3, 12)));

        CartResponse response = cartService.getCart(USER_ID);

        verify(productRepository, times(1)).findByIdInAndDeletedFalse(List.of(10L, 11L, 12L));
        verify(inventoryRepository, times(1)).findByProductIdIn(Set.of(10L, 11L, 12L));
        verify(productRepository, never()).findByIdAndDeletedFalse(any());
        verify(inventoryRepository, never()).findByProductId(any());
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);

        assertEquals(3, response.items().size());
        assertEquals(6, response.totalItemCount());
        assertEquals("TRY", response.currency());
        // 59999.99 + 4999.00 + 2397.00 = 67395.99
        assertEquals(new BigDecimal("67395.99"), response.subtotal());
        assertEquals(new BigDecimal("67395.99"), response.totalPrice());

        CartItemResponse item10 = response.items().get(10L);
        assertNotNull(item10);
        assertEquals(10L, item10.productId());
        assertEquals("MacBook Pro 14", item10.name());
        assertEquals(new BigDecimal("59999.99"), item10.price());
        assertEquals(1, item10.quantity());
        assertEquals(new BigDecimal("59999.99"), item10.lineTotal());
        assertEquals("https://cdn.example.com/mbp.jpg", item10.imageUrl());
        assertEquals("Bilgisayar", item10.categoryName());
        assertEquals("TRY", item10.currency());
        assertEquals(5, item10.availableQuantity());
        assertTrue(item10.active());

        CartItemResponse item12 = response.items().get(12L);
        assertNotNull(item12);
        assertNull(item12.imageUrl());
        assertEquals("Aksesuar", item12.categoryName());
        assertEquals(new BigDecimal("2397.00"), item12.lineTotal());
    }

    // ==================== getCart: Pruning vs Retention ====================

    @Test
    @DisplayName("getCart prunes missing and soft-deleted products from Redis and omits them from response (BE-FR-003)")
    void getCart_missingAndSoftDeletedProducts_prunedFromRedisAndOmitted() {
        Product active = activeProduct(10L, "Active Item", "25.00");

        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("10", new CartItem(10L, "Active Item", new BigDecimal("25.00"), 2));
        entries.put("11", new CartItem(11L, "Missing Item", new BigDecimal("50.00"), 1));
        entries.put("12", new CartItem(12L, "Soft Deleted Item", new BigDecimal("100.00"), 3));

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(entries);
        // findByIdInAndDeletedFalse excludes both missing (11) and soft-deleted (12)
        when(productRepository.findByIdInAndDeletedFalse(List.of(10L, 11L, 12L))).thenReturn(List.of(active));
        // findByProductIdIn must only query retained product IDs (Set.of(10L)), not pruned IDs
        when(inventoryRepository.findByProductIdIn(Set.of(10L))).thenReturn(List.of(inventoryFor(active, 10)));

        CartResponse response = cartService.getCart(USER_ID);

        assertEquals(1, response.items().size());
        assertTrue(response.items().containsKey(10L));
        assertFalse(response.items().containsKey(11L));
        assertFalse(response.items().containsKey(12L));
        assertEquals(new BigDecimal("50.00"), response.subtotal());
        assertEquals(new BigDecimal("50.00"), response.totalPrice());
        assertEquals(2, response.totalItemCount());

        verify(inventoryRepository, times(1)).findByProductIdIn(Set.of(10L));
        verify(hashOperations).delete(CART_KEY, "11");
        verify(hashOperations).delete(CART_KEY, "12");
        verify(hashOperations, never()).delete(CART_KEY, "10");
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);
    }

    @Test
    @DisplayName("getCart skips inventory query and TTL refresh when all cart entries are pruned (BE-FR-002, BE-FR-003, BE-FR-006)")
    void getCart_allEntriesPruned_returnsZeroTotalsAndSkipsInventoryQuery() {
        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("99", new CartItem(99L, "Deleted Item", new BigDecimal("40.00"), 1));

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(entries);
        when(productRepository.findByIdInAndDeletedFalse(List.of(99L))).thenReturn(List.of());

        CartResponse response = cartService.getCart(USER_ID);

        assertTrue(response.items().isEmpty());
        assertEquals(new BigDecimal("0.00"), response.subtotal());
        assertEquals(new BigDecimal("0.00"), response.totalPrice());
        assertEquals("TRY", response.currency());
        assertEquals(0, response.totalItemCount());
        verifyNoInteractions(inventoryRepository);
        verify(hashOperations).delete(CART_KEY, "99");
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("getCart retains inactive, out-of-stock, missing-inventory, and insufficient-stock items with live flags (BE-FR-004, BE-FR-005)")
    void getCart_inactiveOosMissingInventoryAndInsufficientStock_retainedInRedisAndResponse() {
        Category cat = category(5L, "Tech");
        Product inactive = product(10L, "Deactivated Lamp", "100.00", "TRY", "https://cdn.example.com/10.jpg", cat, false);
        Product outOfStock = product(11L, "Zero Stock Mouse", "50.00", "TRY", "https://cdn.example.com/11.jpg", cat, true);
        Product missingInventory = product(12L, "No Inventory Row", "30.00", "   ", null, cat, true);
        Product insufficientStock = product(13L, "Low Stock Keyboard", "200.00", "TRY", "https://cdn.example.com/13.jpg", cat, true);

        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("10", new CartItem(10L, "Deactivated Lamp", new BigDecimal("100.00"), 2));
        entries.put("11", new CartItem(11L, "Zero Stock Mouse", new BigDecimal("50.00"), 1));
        entries.put("12", new CartItem(12L, "No Inventory Row", new BigDecimal("30.00"), 2));
        entries.put("13", new CartItem(13L, "Low Stock Keyboard", new BigDecimal("200.00"), 5));

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(entries);
        when(productRepository.findByIdInAndDeletedFalse(List.of(10L, 11L, 12L, 13L)))
                .thenReturn(List.of(inactive, outOfStock, missingInventory, insufficientStock));
        // Inventory omitted for product 12 (missing row -> defaults to availableQuantity = 0)
        when(inventoryRepository.findByProductIdIn(Set.of(10L, 11L, 12L, 13L)))
                .thenReturn(List.of(
                        inventoryFor(inactive, 7),
                        inventoryFor(outOfStock, 0),
                        inventoryFor(insufficientStock, 2)
                ));

        CartResponse response = cartService.getCart(USER_ID);

        verify(hashOperations, never()).delete(any(), any());
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);

        assertEquals(4, response.items().size());
        assertEquals(10, response.totalItemCount());
        // 200.00 + 50.00 + 60.00 + 1000.00 = 1310.00
        assertEquals(new BigDecimal("1310.00"), response.subtotal());
        assertEquals(new BigDecimal("1310.00"), response.totalPrice());

        CartItemResponse inactiveResp = response.items().get(10L);
        assertFalse(inactiveResp.active());
        assertEquals(7, inactiveResp.availableQuantity());
        assertEquals(new BigDecimal("200.00"), inactiveResp.lineTotal());

        CartItemResponse oosResp = response.items().get(11L);
        assertTrue(oosResp.active());
        assertEquals(0, oosResp.availableQuantity());
        assertEquals(new BigDecimal("50.00"), oosResp.lineTotal());

        CartItemResponse missingInvResp = response.items().get(12L);
        assertTrue(missingInvResp.active());
        assertEquals(0, missingInvResp.availableQuantity());
        assertNull(missingInvResp.imageUrl());
        assertEquals("TRY", missingInvResp.currency());
        assertEquals(new BigDecimal("60.00"), missingInvResp.lineTotal());

        CartItemResponse insuffResp = response.items().get(13L);
        assertTrue(insuffResp.active());
        assertEquals(2, insuffResp.availableQuantity());
        assertEquals(5, insuffResp.quantity());
        assertEquals(new BigDecimal("1000.00"), insuffResp.lineTotal());
    }

    // ==================== getCart: BigDecimal Precision ====================

    @Test
    @DisplayName("getCart calculates BigDecimal price/lineTotal/subtotal/totalPrice with scale=2 (HALF_UP) and zero drift (BE-FR-005, BE-FR-006, BE-SC-002)")
    void getCart_calculatesExactBigDecimalTotalWithZeroDrift() {
        Product p1 = activeProduct(10L, "Item A", "19.99");
        Product p2 = activeProduct(11L, "Item B", "59999.99");
        Product p3 = activeProduct(12L, "Half Up Item", "19.995");

        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("10", new CartItem(10L, "Stale A", new BigDecimal("1.00"), 3));
        entries.put("11", new CartItem(11L, "Stale B", new BigDecimal("2.00"), 2));
        entries.put("12", new CartItem(12L, "Stale C", new BigDecimal("3.00"), 1));

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(entries);
        when(productRepository.findByIdInAndDeletedFalse(List.of(10L, 11L, 12L))).thenReturn(List.of(p1, p2, p3));
        when(inventoryRepository.findByProductIdIn(Set.of(10L, 11L, 12L)))
                .thenReturn(List.of(inventoryFor(p1, 10), inventoryFor(p2, 10), inventoryFor(p3, 10)));

        CartResponse response = cartService.getCart(USER_ID);

        // 19.99 * 3 = 59.97; 59999.99 * 2 = 119999.98; 19.995 -> 20.00 * 1 = 20.00; sum = 120079.95
        assertEquals(new BigDecimal("120079.95"), response.subtotal());
        assertEquals(new BigDecimal("120079.95"), response.totalPrice());
        assertEquals(response.subtotal(), response.totalPrice());
        assertEquals(2, response.subtotal().scale());
        assertEquals(2, response.totalPrice().scale());
        assertEquals(6, response.totalItemCount());
        assertEquals(3, response.items().size());

        CartItemResponse item10 = response.items().get(10L);
        assertEquals("Item A", item10.name());
        assertEquals(new BigDecimal("19.99"), item10.price());
        assertEquals(new BigDecimal("59.97"), item10.lineTotal());
        assertEquals(2, item10.lineTotal().scale());

        CartItemResponse item11 = response.items().get(11L);
        assertEquals("Item B", item11.name());
        assertEquals(new BigDecimal("59999.99"), item11.price());
        assertEquals(new BigDecimal("119999.98"), item11.lineTotal());
        assertEquals(2, item11.lineTotal().scale());

        CartItemResponse item12 = response.items().get(12L);
        assertEquals(new BigDecimal("20.00"), item12.price());
        assertEquals(2, item12.price().scale());
        assertEquals(new BigDecimal("20.00"), item12.lineTotal());
        assertEquals(2, item12.lineTotal().scale());

        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);
    }

    @Test
    @DisplayName("getCart calculates individual edge precision cases (19.99*3, 59999.99*2, 19.995->20.00) accurately (BE-SC-002)")
    void getCart_individualPrecisionCases_exactScaleTwo() {
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);

        Product p1 = activeProduct(10L, "Budget Item", "19.99");
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("10", new CartItem(10L, "Budget Item", new BigDecimal("19.99"), 3)));
        when(productRepository.findByIdInAndDeletedFalse(List.of(10L))).thenReturn(List.of(p1));
        when(inventoryRepository.findByProductIdIn(Set.of(10L))).thenReturn(List.of(inventoryFor(p1, 10)));

        CartResponse first = cartService.getCart(USER_ID);
        assertEquals(new BigDecimal("59.97"), first.subtotal());
        assertEquals(new BigDecimal("59.97"), first.totalPrice());
        assertEquals(new BigDecimal("59.97"), first.items().get(10L).lineTotal());
        assertEquals(2, first.totalPrice().scale());

        Product p2 = activeProduct(11L, "Luxury Item", "59999.99");
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("11", new CartItem(11L, "Luxury Item", new BigDecimal("59999.99"), 2)));
        when(productRepository.findByIdInAndDeletedFalse(List.of(11L))).thenReturn(List.of(p2));
        when(inventoryRepository.findByProductIdIn(Set.of(11L))).thenReturn(List.of(inventoryFor(p2, 10)));

        CartResponse second = cartService.getCart(USER_ID);
        assertEquals(new BigDecimal("119999.98"), second.subtotal());
        assertEquals(new BigDecimal("119999.98"), second.totalPrice());
        assertEquals(new BigDecimal("119999.98"), second.items().get(11L).lineTotal());
        assertEquals(2, second.totalPrice().scale());

        Product p3 = activeProduct(12L, "Rounding Item", "19.995");
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("12", new CartItem(12L, "Rounding Item", new BigDecimal("19.995"), 1)));
        when(productRepository.findByIdInAndDeletedFalse(List.of(12L))).thenReturn(List.of(p3));
        when(inventoryRepository.findByProductIdIn(Set.of(12L))).thenReturn(List.of(inventoryFor(p3, 10)));

        CartResponse third = cartService.getCart(USER_ID);
        assertEquals(new BigDecimal("20.00"), third.items().get(12L).price());
        assertEquals(new BigDecimal("20.00"), third.subtotal());
        assertEquals(new BigDecimal("20.00"), third.totalPrice());
        assertEquals(2, third.totalPrice().scale());
    }

    // ==================== addItem ====================

    @Test
    @DisplayName("addItem persists lean authoritative CartItem, refreshes TTL, and returns enriched CartResponse (BE-FR-001, BE-FR-008)")
    void addItem_validActiveInStockProduct_storesAuthoritativeItemAndReturnsEnrichedCart() {
        Product product = activeProduct(1L, "Wireless Mouse", "19.995");
        Inventory inventory = inventoryFor(product, 15);
        User user = User.builder().id(USER_ID).email("buyer@example.com").build();
        CartItem persisted = new CartItem(1L, "Wireless Mouse", new BigDecimal("20.00"), 2);

        when(userRepository.findByEmailAndDeletedFalse("buyer@example.com")).thenReturn(Optional.of(user));
        when(productRepository.findByIdAndDeletedFalse(1L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(1L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "1")).thenReturn(null);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("1", persisted));
        when(productRepository.findByIdInAndDeletedFalse(List.of(1L))).thenReturn(List.of(product));
        when(inventoryRepository.findByProductIdIn(Set.of(1L))).thenReturn(List.of(inventory));

        CartResponse response = cartService.addItem("buyer@example.com", new AddToCartRequest(1L, 2));

        ArgumentCaptor<CartItem> itemCaptor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("1"), itemCaptor.capture());
        verify(redisTemplate, atLeastOnce()).expire(CART_KEY, EXPECTED_TTL);

        CartItem saved = itemCaptor.getValue();
        assertEquals(1L, saved.productId());
        assertEquals("Wireless Mouse", saved.name());
        assertEquals(new BigDecimal("20.00"), saved.price());
        assertEquals(2, saved.price().scale());
        assertEquals(2, saved.quantity());

        assertNotNull(response);
        assertEquals(1, response.items().size());
        assertEquals(new BigDecimal("40.00"), response.subtotal());
        assertEquals(new BigDecimal("40.00"), response.totalPrice());
        assertEquals("TRY", response.currency());
        assertEquals(2, response.totalItemCount());
        CartItemResponse itemResp = response.items().get(1L);
        assertEquals("Wireless Mouse", itemResp.name());
        assertEquals(new BigDecimal("20.00"), itemResp.price());
        assertEquals(new BigDecimal("40.00"), itemResp.lineTotal());
        assertEquals("Electronics", itemResp.categoryName());
        assertEquals("https://cdn.example.com/product-1.jpg", itemResp.imageUrl());
        assertEquals(15, itemResp.availableQuantity());
        assertTrue(itemResp.active());
    }

    @Test
    @DisplayName("addItem accumulates quantity up to availableQuantity when stock < 10 and returns enriched CartResponse (BE-FR-008)")
    void addItem_sameProduct_accumulatesQuantityUpToAvailableStock() {
        Product product = activeProduct(2L, "Mechanical Keyboard", "149.9");
        Inventory inventory = inventoryFor(product, 5);
        CartItem existing = new CartItem(2L, "Old Name", new BigDecimal("99.00"), 3);
        CartItem updated = new CartItem(2L, "Mechanical Keyboard", new BigDecimal("149.90"), 5);

        when(productRepository.findByIdAndDeletedFalse(2L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(2L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "2")).thenReturn(existing);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("2", updated));
        when(productRepository.findByIdInAndDeletedFalse(List.of(2L))).thenReturn(List.of(product));
        when(inventoryRepository.findByProductIdIn(Set.of(2L))).thenReturn(List.of(inventory));

        CartResponse response = cartService.addItem(USER_ID, new AddToCartRequest(2L, 2));

        ArgumentCaptor<CartItem> itemCaptor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("2"), itemCaptor.capture());
        verify(redisTemplate, atLeastOnce()).expire(CART_KEY, EXPECTED_TTL);

        CartItem saved = itemCaptor.getValue();
        assertEquals(5, saved.quantity());
        assertEquals("Mechanical Keyboard", saved.name());
        assertEquals(new BigDecimal("149.90"), saved.price());
        assertEquals(2, saved.price().scale());

        assertEquals(5, response.totalItemCount());
        assertEquals(new BigDecimal("749.50"), response.totalPrice());
    }

    @Test
    @DisplayName("addItem accumulates quantity up to cap of 10 when stock >= 10 (BE-FR-008)")
    void addItem_sameProduct_accumulatesQuantityUpToCapOfTen() {
        Product product = activeProduct(3L, "USB-C Cable", "12.50");
        Inventory inventory = inventoryFor(product, 25);
        CartItem existing = new CartItem(3L, "USB-C Cable", new BigDecimal("12.50"), 6);
        CartItem updated = new CartItem(3L, "USB-C Cable", new BigDecimal("12.50"), 10);

        when(productRepository.findByIdAndDeletedFalse(3L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(3L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "3")).thenReturn(existing);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("3", updated));
        when(productRepository.findByIdInAndDeletedFalse(List.of(3L))).thenReturn(List.of(product));
        when(inventoryRepository.findByProductIdIn(Set.of(3L))).thenReturn(List.of(inventory));

        CartResponse response = cartService.addItem(USER_ID, new AddToCartRequest(3L, 4));

        ArgumentCaptor<CartItem> itemCaptor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("3"), itemCaptor.capture());
        verify(redisTemplate, atLeastOnce()).expire(CART_KEY, EXPECTED_TTL);

        assertEquals(10, itemCaptor.getValue().quantity());
        assertEquals(10, response.totalItemCount());
        assertEquals(new BigDecimal("125.00"), response.totalPrice());
    }

    @Test
    @DisplayName("addItem throws ProductNotFoundException when product is missing or soft-deleted")
    void addItem_missingOrDeletedProduct_throwsProductNotFoundException() {
        when(productRepository.findByIdAndDeletedFalse(999L)).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class,
                () -> cartService.addItem(USER_ID, new AddToCartRequest(999L, 1)));

        verifyNoInteractions(inventoryRepository, redisTemplate);
    }

    @Test
    @DisplayName("addItem throws ProductNotFoundException when product is inactive")
    void addItem_inactiveProduct_throwsProductNotFoundException() {
        Product inactive = Product.builder()
                .id(4L)
                .name("Draft Item")
                .price(new BigDecimal("50.00"))
                .active(false)
                .deleted(false)
                .build();

        when(productRepository.findByIdAndDeletedFalse(4L)).thenReturn(Optional.of(inactive));

        assertThrows(ProductNotFoundException.class,
                () -> cartService.addItem(USER_ID, new AddToCartRequest(4L, 1)));

        verifyNoInteractions(inventoryRepository, redisTemplate);
    }

    @Test
    @DisplayName("addItem throws InsufficientStockException when Inventory row is missing")
    void addItem_missingInventoryRow_throwsInsufficientStockException() {
        Product product = activeProduct(5L, "Headphones", "89.99");

        when(productRepository.findByIdAndDeletedFalse(5L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(5L)).thenReturn(Optional.empty());

        assertThrows(InsufficientStockException.class,
                () -> cartService.addItem(USER_ID, new AddToCartRequest(5L, 1)));

        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("addItem throws InsufficientStockException when availableQuantity is 0")
    void addItem_zeroAvailableStock_throwsInsufficientStockException() {
        Product product = activeProduct(6L, "Monitor", "399.99");
        Inventory zeroStock = inventoryFor(product, 0);

        when(productRepository.findByIdAndDeletedFalse(6L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(6L)).thenReturn(Optional.of(zeroStock));

        assertThrows(InsufficientStockException.class,
                () -> cartService.addItem(USER_ID, new AddToCartRequest(6L, 1)));

        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("addItem throws InsufficientStockException when cumulative quantity exceeds availableQuantity")
    void addItem_cumulativeExceedsAvailableStock_throwsInsufficientStockException() {
        Product product = activeProduct(7L, "Webcam", "79.99");
        Inventory inventory = inventoryFor(product, 5);
        CartItem existing = new CartItem(7L, "Webcam", new BigDecimal("79.99"), 3);

        when(productRepository.findByIdAndDeletedFalse(7L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(7L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "7")).thenReturn(existing);

        assertThrows(InsufficientStockException.class,
                () -> cartService.addItem(USER_ID, new AddToCartRequest(7L, 3)));

        verify(hashOperations, never()).put(any(), any(), any());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("addItem throws CartQuantityLimitException when cumulative quantity exceeds 10")
    void addItem_cumulativeExceedsTen_throwsCartQuantityLimitException() {
        Product product = activeProduct(8L, "Notebook", "9.99");
        Inventory inventory = inventoryFor(product, 20);
        CartItem existing = new CartItem(8L, "Notebook", new BigDecimal("9.99"), 7);

        when(productRepository.findByIdAndDeletedFalse(8L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(8L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "8")).thenReturn(existing);

        assertThrows(CartQuantityLimitException.class,
                () -> cartService.addItem(USER_ID, new AddToCartRequest(8L, 4)));

        verify(hashOperations, never()).put(any(), any(), any());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    // ==================== updateQuantity ====================

    @ParameterizedTest(name = "updateQuantity rejects out-of-range quantity {0} with CartQuantityLimitException")
    @ValueSource(ints = {0, -1, -5, 11, 100})
    @DisplayName("updateQuantity rejects quantity < 1 or > 10 with CartQuantityLimitException (BE-FR-009)")
    void updateQuantity_outOfRange_throwsCartQuantityLimitException(int invalidQty) {
        assertThrows(CartQuantityLimitException.class,
                () -> cartService.updateQuantity(USER_ID, 1L, invalidQty));

        verifyNoInteractions(productRepository, inventoryRepository, redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity throws ProductNotFoundException when product is missing or deleted (BE-FR-009)")
    void updateQuantity_missingOrDeletedProduct_throwsProductNotFoundException() {
        when(productRepository.findByIdAndDeletedFalse(999L)).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class,
                () -> cartService.updateQuantity(USER_ID, 999L, 2));

        verifyNoInteractions(inventoryRepository, redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity throws ProductNotFoundException when product is inactive (BE-FR-009)")
    void updateQuantity_inactiveProduct_throwsProductNotFoundException() {
        Product inactive = Product.builder()
                .id(4L)
                .name("Inactive Product")
                .price(new BigDecimal("20.00"))
                .active(false)
                .deleted(false)
                .build();
        when(productRepository.findByIdAndDeletedFalse(4L)).thenReturn(Optional.of(inactive));

        assertThrows(ProductNotFoundException.class,
                () -> cartService.updateQuantity(USER_ID, 4L, 2));

        verifyNoInteractions(inventoryRepository, redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity throws InsufficientStockException when inventory is missing or zero (BE-FR-009)")
    void updateQuantity_missingOrZeroInventory_throwsInsufficientStockException() {
        Product product = activeProduct(5L, "Speaker", "120.00");
        when(productRepository.findByIdAndDeletedFalse(5L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(5L)).thenReturn(Optional.empty());

        assertThrows(InsufficientStockException.class,
                () -> cartService.updateQuantity(USER_ID, 5L, 2));

        when(inventoryRepository.findByProductId(5L)).thenReturn(Optional.of(inventoryFor(product, 0)));
        assertThrows(InsufficientStockException.class,
                () -> cartService.updateQuantity(USER_ID, 5L, 2));

        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity throws InsufficientStockException when requested quantity exceeds stock (BE-FR-009)")
    void updateQuantity_exceedsAvailableStock_throwsInsufficientStockException() {
        Product product = activeProduct(6L, "Tablet", "899.99");
        when(productRepository.findByIdAndDeletedFalse(6L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(6L)).thenReturn(Optional.of(inventoryFor(product, 4)));

        assertThrows(InsufficientStockException.class,
                () -> cartService.updateQuantity(USER_ID, 6L, 5));

        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity throws ProductNotFoundException('Product not found in cart') when item is absent from Redis (BE-FR-010)")
    void updateQuantity_productAbsentFromCart_throwsProductNotFoundInCart() {
        Product product = activeProduct(7L, "Headphones", "199.99");
        Inventory inventory = inventoryFor(product, 10);

        when(productRepository.findByIdAndDeletedFalse(7L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(7L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "7")).thenReturn(null);

        ProductNotFoundException ex = assertThrows(ProductNotFoundException.class,
                () -> cartService.updateQuantity(USER_ID, 7L, 2));

        assertEquals("Product not found in cart", ex.getMessage());
        verify(hashOperations, never()).put(any(), any(), any());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
        verify(productRepository, never()).findByIdInAndDeletedFalse(anyCollection());
    }

    @Test
    @DisplayName("updateQuantity persists authoritative CartItem, refreshes TTL, and returns enriched CartResponse (BE-FR-009)")
    void updateQuantity_validRequest_updatesAuthoritativeItemAndReturnsEnrichedCart() {
        Product product = activeProduct(7L, "Updated Headphones", "199.995");
        Inventory inventory = inventoryFor(product, 10);
        User user = User.builder().id(USER_ID).email("buyer@example.com").build();
        CartItem existing = new CartItem(7L, "Stale Headphones", new BigDecimal("150.00"), 1);
        CartItem persisted = new CartItem(7L, "Updated Headphones", new BigDecimal("200.00"), 4);

        when(userRepository.findByEmailAndDeletedFalse("buyer@example.com")).thenReturn(Optional.of(user));
        when(productRepository.findByIdAndDeletedFalse(7L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(7L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "7")).thenReturn(existing);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("7", persisted));
        when(productRepository.findByIdInAndDeletedFalse(List.of(7L))).thenReturn(List.of(product));
        when(inventoryRepository.findByProductIdIn(Set.of(7L))).thenReturn(List.of(inventory));

        CartResponse response = cartService.updateQuantity("buyer@example.com", 7L, 4);

        ArgumentCaptor<CartItem> captor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("7"), captor.capture());
        verify(redisTemplate, atLeastOnce()).expire(CART_KEY, EXPECTED_TTL);

        CartItem updated = captor.getValue();
        assertEquals(7L, updated.productId());
        assertEquals("Updated Headphones", updated.name());
        assertEquals(new BigDecimal("200.00"), updated.price());
        assertEquals(2, updated.price().scale());
        assertEquals(4, updated.quantity());

        assertNotNull(response);
        assertEquals(4, response.totalItemCount());
        assertEquals(new BigDecimal("800.00"), response.subtotal());
        assertEquals(new BigDecimal("800.00"), response.totalPrice());
        CartItemResponse itemResp = response.items().get(7L);
        assertNotNull(itemResp);
        assertEquals(new BigDecimal("800.00"), itemResp.lineTotal());
        assertEquals(10, itemResp.availableQuantity());
        assertTrue(itemResp.active());
    }

    @Test
    @DisplayName("updateQuantity succeeds when clamping quantity down from insufficient stock to availableQuantity (BE-FR-009)")
    void updateQuantity_clampingDownToAvailableStock_succeeds() {
        Product product = activeProduct(8L, "Limited Mouse", "100.00");
        Inventory inventory = inventoryFor(product, 3);
        CartItem existing = new CartItem(8L, "Limited Mouse", new BigDecimal("100.00"), 5);
        CartItem updated = new CartItem(8L, "Limited Mouse", new BigDecimal("100.00"), 3);

        when(productRepository.findByIdAndDeletedFalse(8L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(8L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "8")).thenReturn(existing);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("8", updated));
        when(productRepository.findByIdInAndDeletedFalse(List.of(8L))).thenReturn(List.of(product));
        when(inventoryRepository.findByProductIdIn(Set.of(8L))).thenReturn(List.of(inventory));

        CartResponse response = cartService.updateQuantity(USER_ID, 8L, 3);

        assertEquals(3, response.items().get(8L).quantity());
        assertEquals(new BigDecimal("300.00"), response.totalPrice());
    }

    // ==================== removeItem & PII Safety ====================

    @Test
    @DisplayName("removeItem deletes item from Redis and refreshes TTL idempotently even if absent (BE-FR-011)")
    void removeItem_existingOrAbsent_deletesAndRefreshesTtlIdempotently() {
        User user = User.builder().id(USER_ID).email("buyer@example.com").build();
        when(userRepository.findByEmailAndDeletedFalse("buyer@example.com")).thenReturn(Optional.of(user));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.delete(CART_KEY, "7")).thenReturn(1L, 0L);

        assertDoesNotThrow(() -> cartService.removeItem("buyer@example.com", 7L));
        assertDoesNotThrow(() -> cartService.removeItem(USER_ID, 7L));

        verify(hashOperations, times(2)).delete(CART_KEY, "7");
        verify(redisTemplate, times(2)).expire(CART_KEY, EXPECTED_TTL);
    }

    @Test
    @DisplayName("Unknown user throws UserNotFoundException with NO email PII in the message (BE-FR-013)")
    void resolveUser_unknownUser_throwsUserNotFoundWithoutEmailPii() {
        String sensitiveEmail = "private.customer@example.com";
        when(userRepository.findByEmailAndDeletedFalse(sensitiveEmail)).thenReturn(Optional.empty());

        UserNotFoundException addEx = assertThrows(UserNotFoundException.class,
                () -> cartService.addItem(sensitiveEmail, new AddToCartRequest(1L, 1)));
        assertEquals("User not found", addEx.getMessage());
        assertFalse(addEx.getMessage().contains(sensitiveEmail));
        assertFalse(addEx.getMessage().contains("@"));

        UserNotFoundException getEx = assertThrows(UserNotFoundException.class,
                () -> cartService.getCart(sensitiveEmail));
        assertEquals("User not found", getEx.getMessage());
        assertFalse(getEx.getMessage().contains(sensitiveEmail));

        UserNotFoundException updateEx = assertThrows(UserNotFoundException.class,
                () -> cartService.updateQuantity(sensitiveEmail, 1L, 2));
        assertEquals("User not found", updateEx.getMessage());
        assertFalse(updateEx.getMessage().contains(sensitiveEmail));

        UserNotFoundException removeEx = assertThrows(UserNotFoundException.class,
                () -> cartService.removeItem(sensitiveEmail, 1L));
        assertEquals("User not found", removeEx.getMessage());
        assertFalse(removeEx.getMessage().contains(sensitiveEmail));
    }

    @Test
    @DisplayName("resolveUserId normalizes email with trim and lowercase before UserRepository lookup")
    void resolveUser_mixedCaseAndWhitespaceEmail_normalizesBeforeLookup() {
        User user = User.builder().id(USER_ID).email("buyer@example.com").build();
        when(userRepository.findByEmailAndDeletedFalse("buyer@example.com")).thenReturn(Optional.of(user));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of());

        CartResponse response = cartService.getCart("  Buyer@Example.COM  ");

        assertTrue(response.items().isEmpty());
        verify(userRepository).findByEmailAndDeletedFalse("buyer@example.com");
    }

    // ==================== Redis Deserialization & Legacy Fallback ====================

    @Test
    @DisplayName("getCart deserializes legacy Redis Map entries cleanly via toCartItem fallback (BE-FR-001)")
    void getCart_legacyMapEntryInRedis_deserializesViaToCartItemFallback() {
        Product product = activeProduct(15L, "Legacy Map Product", "49.99");
        Map<String, Object> rawLegacyMap = Map.of(
                "productId", 15,
                "name", "Stale Map Name",
                "price", "10.00",
                "quantity", 2
        );

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("15", rawLegacyMap));
        when(productRepository.findByIdInAndDeletedFalse(List.of(15L))).thenReturn(List.of(product));
        when(inventoryRepository.findByProductIdIn(Set.of(15L))).thenReturn(List.of(inventoryFor(product, 6)));

        CartResponse response = cartService.getCart(USER_ID);

        assertEquals(1, response.items().size());
        CartItemResponse item = response.items().get(15L);
        assertNotNull(item);
        assertEquals(15L, item.productId());
        assertEquals("Legacy Map Product", item.name());
        assertEquals(new BigDecimal("49.99"), item.price());
        assertEquals(2, item.quantity());
        assertEquals(new BigDecimal("99.98"), item.lineTotal());
        assertEquals(new BigDecimal("99.98"), response.totalPrice());
        assertEquals(2, response.totalItemCount());
    }

    @Test
    @DisplayName("RedisConfig serializer deserializes both legacy @class JSON and new CartItem JSON cleanly (BE-FR-001)")
    @SuppressWarnings("unchecked")
    void redisConfig_deserializesLegacyAndNewCartItemPayloads() {
        RedisConfig config = new RedisConfig();
        RedisTemplate<String, CartItem> template = config.redisTemplate(mock(RedisConnectionFactory.class));
        RedisSerializer<CartItem> hashValueSerializer = (RedisSerializer<CartItem>) template.getHashValueSerializer();
        assertNotNull(hashValueSerializer);

        String legacyJson = """
                {"@class":"com.fatmanur.ecommerce.cart.dto.CartItem","productId":1,"name":"Legacy Item","price":19.99,"quantity":2}
                """;
        CartItem fromLegacy = hashValueSerializer.deserialize(legacyJson.getBytes(StandardCharsets.UTF_8));
        assertNotNull(fromLegacy);
        assertEquals(1L, fromLegacy.productId());
        assertEquals("Legacy Item", fromLegacy.name());
        assertEquals(0, new BigDecimal("19.99").compareTo(fromLegacy.price()));
        assertEquals(2, fromLegacy.quantity());

        CartItem fresh = new CartItem(2L, "New Item", new BigDecimal("59999.99"), 3);
        byte[] serialized = hashValueSerializer.serialize(fresh);
        CartItem roundTripped = hashValueSerializer.deserialize(serialized);
        assertEquals(fresh, roundTripped);
    }
}
