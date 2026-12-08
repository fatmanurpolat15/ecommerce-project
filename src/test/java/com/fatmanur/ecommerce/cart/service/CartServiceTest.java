package com.fatmanur.ecommerce.cart.service;

import com.fatmanur.ecommerce.auth.exception.UserNotFoundException;
import com.fatmanur.ecommerce.cart.dto.AddToCartRequest;
import com.fatmanur.ecommerce.cart.dto.CartItem;
import com.fatmanur.ecommerce.cart.dto.CartResponse;
import com.fatmanur.ecommerce.cart.exception.CartQuantityLimitException;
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
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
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

    private Product activeProduct(Long id, String name, String price) {
        return Product.builder()
                .id(id)
                .name(name)
                .price(new BigDecimal(price))
                .active(true)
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

    @Test
    @DisplayName("addItem stores server-authoritative name and BigDecimal price (scale=2, HALF_UP) and refreshes TTL")
    void addItem_validActiveInStockProduct_storesAuthoritativeItemAndRefreshesTtl() {
        Product product = activeProduct(1L, "Wireless Mouse", "19.995");
        Inventory inventory = inventoryFor(product, 15);
        User user = User.builder().id(USER_ID).email("buyer@example.com").build();

        when(userRepository.findByEmailAndDeletedFalse("buyer@example.com")).thenReturn(Optional.of(user));
        when(productRepository.findByIdAndDeletedFalse(1L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(1L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "1")).thenReturn(null);

        cartService.addItem("buyer@example.com", new AddToCartRequest(1L, 2));

        ArgumentCaptor<CartItem> itemCaptor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("1"), itemCaptor.capture());
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);

        CartItem saved = itemCaptor.getValue();
        assertEquals(1L, saved.productId());
        assertEquals("Wireless Mouse", saved.name());
        assertEquals(new BigDecimal("20.00"), saved.price());
        assertEquals(2, saved.price().scale());
        assertEquals(2, saved.quantity());
    }

    @Test
    @DisplayName("addItem accumulates quantity up to availableQuantity when stock < 10")
    void addItem_sameProduct_accumulatesQuantityUpToAvailableStock() {
        Product product = activeProduct(2L, "Mechanical Keyboard", "149.9");
        Inventory inventory = inventoryFor(product, 5);
        CartItem existing = new CartItem(2L, "Old Name", new BigDecimal("99.00"), 3);

        when(productRepository.findByIdAndDeletedFalse(2L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(2L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "2")).thenReturn(existing);

        cartService.addItem(USER_ID, new AddToCartRequest(2L, 2));

        ArgumentCaptor<CartItem> itemCaptor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("2"), itemCaptor.capture());
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);

        CartItem saved = itemCaptor.getValue();
        assertEquals(5, saved.quantity());
        assertEquals("Mechanical Keyboard", saved.name());
        assertEquals(new BigDecimal("149.90"), saved.price());
        assertEquals(2, saved.price().scale());
    }

    @Test
    @DisplayName("addItem accumulates quantity up to cap of 10 when stock >= 10")
    void addItem_sameProduct_accumulatesQuantityUpToCapOfTen() {
        Product product = activeProduct(3L, "USB-C Cable", "12.50");
        Inventory inventory = inventoryFor(product, 25);
        CartItem existing = new CartItem(3L, "USB-C Cable", new BigDecimal("12.50"), 6);

        when(productRepository.findByIdAndDeletedFalse(3L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(3L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "3")).thenReturn(existing);

        cartService.addItem(USER_ID, new AddToCartRequest(3L, 4));

        ArgumentCaptor<CartItem> itemCaptor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("3"), itemCaptor.capture());
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);

        assertEquals(10, itemCaptor.getValue().quantity());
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

    @Test
    @DisplayName("getCart calculates BigDecimal totalPrice with exact scale=2 (HALF_UP) and zero floating-point drift")
    void getCart_calculatesExactBigDecimalTotalWithZeroDrift() {
        Product p1 = activeProduct(10L, "Item A", "19.99");
        Product p2 = activeProduct(11L, "Item B", "59999.99");

        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("10", new CartItem(10L, "Stale A", new BigDecimal("1.00"), 3));
        entries.put("11", new CartItem(11L, "Stale B", new BigDecimal("2.00"), 2));

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(entries);
        when(productRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(p1));
        when(productRepository.findByIdAndDeletedFalse(11L)).thenReturn(Optional.of(p2));

        CartResponse response = cartService.getCart(USER_ID);

        // 19.99 * 3 = 59.97; 59999.99 * 2 = 119999.98; sum = 120059.95
        assertEquals(new BigDecimal("120059.95"), response.totalPrice());
        assertEquals(2, response.totalPrice().scale());
        assertEquals(2, response.items().size());
        assertEquals("Item A", response.items().get(10L).name());
        assertEquals(new BigDecimal("19.99"), response.items().get(10L).price());
        assertEquals("Item B", response.items().get(11L).name());
        assertEquals(new BigDecimal("59999.99"), response.items().get(11L).price());
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);
    }

    @Test
    @DisplayName("getCart calculates single-item 19.99 * 3 = 59.97 and 59999.99 * 2 = 119999.98 accurately")
    void getCart_individualPrecisionCases_exactScaleTwo() {
        Product p1 = activeProduct(10L, "Budget Item", "19.99");
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("10", new CartItem(10L, "Budget Item", new BigDecimal("19.99"), 3)));
        when(productRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(p1));

        CartResponse first = cartService.getCart(USER_ID);
        assertEquals(new BigDecimal("59.97"), first.totalPrice());
        assertEquals(2, first.totalPrice().scale());

        Product p2 = activeProduct(11L, "Luxury Item", "59999.99");
        when(hashOperations.entries(CART_KEY)).thenReturn(Map.of("11", new CartItem(11L, "Luxury Item", new BigDecimal("59999.99"), 2)));
        when(productRepository.findByIdAndDeletedFalse(11L)).thenReturn(Optional.of(p2));

        CartResponse second = cartService.getCart(USER_ID);
        assertEquals(new BigDecimal("119999.98"), second.totalPrice());
        assertEquals(2, second.totalPrice().scale());
    }

    @Test
    @DisplayName("Unknown user throws UserNotFoundException with NO email PII in the message")
    void resolveUser_unknownUser_throwsUserNotFoundWithoutEmailPii() {
        String sensitiveEmail = "private.customer@example.com";
        when(userRepository.findByEmailAndDeletedFalse(sensitiveEmail)).thenReturn(Optional.empty());

        UserNotFoundException addEx = assertThrows(UserNotFoundException.class,
                () -> cartService.addItem(sensitiveEmail, new AddToCartRequest(1L, 1)));
        assertNotNull(addEx.getMessage());
        assertFalse(addEx.getMessage().contains(sensitiveEmail), "Exception message must not leak user email");
        assertFalse(addEx.getMessage().contains("@"), "Exception message must not contain email PII");

        UserNotFoundException getEx = assertThrows(UserNotFoundException.class,
                () -> cartService.getCart(sensitiveEmail));
        assertNotNull(getEx.getMessage());
        assertFalse(getEx.getMessage().contains(sensitiveEmail), "Exception message must not leak user email");
        assertFalse(getEx.getMessage().contains("@"), "Exception message must not contain email PII");
    }

    @Test
    @DisplayName("getCart prunes deleted or inactive products from Redis and excludes them from total")
    void getCart_prunesDeletedAndInactiveProducts() {
        Product active = activeProduct(10L, "Active Item", "25.00");
        Product inactive = Product.builder()
                .id(12L)
                .name("Disabled Item")
                .price(new BigDecimal("100.00"))
                .active(false)
                .deleted(false)
                .build();

        Map<Object, Object> entries = new LinkedHashMap<>();
        entries.put("10", new CartItem(10L, "Active Item", new BigDecimal("25.00"), 2));
        entries.put("11", new CartItem(11L, "Deleted Item", new BigDecimal("50.00"), 1));
        entries.put("12", new CartItem(12L, "Disabled Item", new BigDecimal("100.00"), 1));

        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.entries(CART_KEY)).thenReturn(entries);
        when(productRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(active));
        when(productRepository.findByIdAndDeletedFalse(11L)).thenReturn(Optional.empty());
        when(productRepository.findByIdAndDeletedFalse(12L)).thenReturn(Optional.of(inactive));

        CartResponse response = cartService.getCart(USER_ID);

        assertEquals(1, response.items().size());
        assertTrue(response.items().containsKey(10L));
        assertEquals(new BigDecimal("50.00"), response.totalPrice());
        verify(hashOperations).delete(CART_KEY, "11");
        verify(hashOperations).delete(CART_KEY, "12");
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);
    }

    @ParameterizedTest(name = "updateQuantity rejects out-of-range quantity {0} with CartQuantityLimitException")
    @ValueSource(ints = {0, -1, -5, 11, 100})
    @DisplayName("updateQuantity rejects quantity < 1 or > 10 with CartQuantityLimitException")
    void updateQuantity_outOfRange_throwsCartQuantityLimitException(int invalidQty) {
        assertThrows(CartQuantityLimitException.class,
                () -> cartService.updateQuantity(USER_ID, 1L, invalidQty));

        verifyNoInteractions(productRepository, inventoryRepository, redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity throws ProductNotFoundException when product is missing or deleted")
    void updateQuantity_missingOrDeletedProduct_throwsProductNotFoundException() {
        when(productRepository.findByIdAndDeletedFalse(999L)).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class,
                () -> cartService.updateQuantity(USER_ID, 999L, 2));

        verifyNoInteractions(inventoryRepository, redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity throws ProductNotFoundException when product is inactive")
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
    @DisplayName("updateQuantity throws InsufficientStockException when inventory is missing or zero")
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
    @DisplayName("updateQuantity throws InsufficientStockException when requested quantity exceeds stock")
    void updateQuantity_exceedsAvailableStock_throwsInsufficientStockException() {
        Product product = activeProduct(6L, "Tablet", "899.99");
        when(productRepository.findByIdAndDeletedFalse(6L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(6L)).thenReturn(Optional.of(inventoryFor(product, 4)));

        assertThrows(InsufficientStockException.class,
                () -> cartService.updateQuantity(USER_ID, 6L, 5));

        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("updateQuantity stores authoritative name and BigDecimal price (scale=2, HALF_UP) and refreshes TTL")
    void updateQuantity_validRequest_updatesAuthoritativeItemAndRefreshesTtl() {
        Product product = activeProduct(7L, "Updated Headphones", "199.995");
        Inventory inventory = inventoryFor(product, 10);
        CartItem existing = new CartItem(7L, "Stale Headphones", new BigDecimal("150.00"), 1);

        when(productRepository.findByIdAndDeletedFalse(7L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(7L)).thenReturn(Optional.of(inventory));
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CART_KEY, "7")).thenReturn(existing);

        cartService.updateQuantity(USER_ID, 7L, 4);

        ArgumentCaptor<CartItem> captor = ArgumentCaptor.forClass(CartItem.class);
        verify(hashOperations).put(eq(CART_KEY), eq("7"), captor.capture());
        verify(redisTemplate).expire(CART_KEY, EXPECTED_TTL);

        CartItem updated = captor.getValue();
        assertEquals(7L, updated.productId());
        assertEquals("Updated Headphones", updated.name());
        assertEquals(new BigDecimal("200.00"), updated.price());
        assertEquals(2, updated.price().scale());
        assertEquals(4, updated.quantity());
    }

    @Test
    @DisplayName("RedisConfig serializer deserializes both legacy @class JSON and new CartItem JSON cleanly")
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
