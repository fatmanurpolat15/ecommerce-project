package com.fatmanur.ecommerce.order.service;

import com.fatmanur.ecommerce.cart.dto.CartItemResponse;
import com.fatmanur.ecommerce.cart.dto.CartResponse;
import com.fatmanur.ecommerce.cart.service.CartService;
import com.fatmanur.ecommerce.order.dto.OrderResponse;
import com.fatmanur.ecommerce.order.entity.Order;
import com.fatmanur.ecommerce.order.enums.OrderStatus;
import com.fatmanur.ecommerce.order.repository.OrderRepository;
import com.fatmanur.ecommerce.product.entity.Product;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.repository.ProductRepository;
import com.fatmanur.ecommerce.stock.repository.InventoryRepository;
import com.fatmanur.ecommerce.stock.service.StockService;
import com.fatmanur.ecommerce.transaction.service.TransactionService;
import com.fatmanur.ecommerce.user.entity.User;
import com.fatmanur.ecommerce.user.entity.UserAddress;
import com.fatmanur.ecommerce.user.enums.Role;
import com.fatmanur.ecommerce.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final Long USER_ID = 42L;
    private static final String USER_EMAIL = "customer@example.com";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CartService cartService;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private StockService stockService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TransactionService transactionService;

    @Mock
    private InventoryRepository inventoryRepository;

    @InjectMocks
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(orderService, "paymentWindowMinutes", 15L);
    }

    private User customerWithDefaultAddress() {
        UserAddress defaultAddress = UserAddress.builder()
                .id(10L)
                .address("Apt 4B")
                .street("Moda Cad")
                .district("Kadikoy")
                .city("Istanbul")
                .country("Turkey")
                .zipCode("34710")
                .isDefault(true)
                .deleted(false)
                .build();

        return User.builder()
                .id(USER_ID)
                .email(USER_EMAIL)
                .name("Test Customer")
                .role(Role.CUSTOMER)
                .deleted(false)
                .addresses(List.of(defaultAddress))
                .build();
    }

    private Product product(Long id, String name, String price, boolean active) {
        return Product.builder()
                .id(id)
                .name(name)
                .price(new BigDecimal(price))
                .currency("TRY")
                .active(active)
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("checkout rejects cart containing any inactive item before reserving stock, saving order, or clearing cart (BE-FR-012, BE-SC-004)")
    void checkout_cartContainsInactiveItem_throwsProductNotFoundWithoutMutatingStockOrderOrCart() {
        User user = customerWithDefaultAddress();

        Map<Long, CartItemResponse> items = new LinkedHashMap<>();
        items.put(1L, new CartItemResponse(
                1L, "Active Laptop", new BigDecimal("59999.99"), 1, new BigDecimal("59999.99"),
                "https://cdn.example.com/1.jpg", "Bilgisayar", "TRY", 5, true
        ));
        items.put(2L, new CartItemResponse(
                2L, "Inactive Charger", new BigDecimal("499.99"), 1, new BigDecimal("499.99"),
                null, "Aksesuar", "TRY", 10, false
        ));
        CartResponse cart = new CartResponse(items, new BigDecimal("60499.98"), new BigDecimal("60499.98"), "TRY", 2);

        when(userRepository.findByIdAndDeletedFalse(USER_ID)).thenReturn(Optional.of(user));
        when(cartService.getCart(USER_ID)).thenReturn(cart);

        ProductNotFoundException ex = assertThrows(ProductNotFoundException.class,
                () -> orderService.checkout(USER_ID));

        assertEquals("Product is no longer available", ex.getMessage());
        verifyNoInteractions(stockService, orderRepository, transactionService, productRepository);
        verify(cartService, never()).clearCart(any());
    }

    @Test
    @DisplayName("checkout via email rejects single inactive item with zero downstream mutations (BE-FR-012, BE-SC-004)")
    void checkoutByEmail_onlyInactiveItem_throwsProductNotFoundWithoutSideEffects() {
        User user = customerWithDefaultAddress();
        CartItemResponse inactiveItem = new CartItemResponse(
                5L, "Deactivated Item", new BigDecimal("199.99"), 2, new BigDecimal("399.98"),
                null, "Electronics", "TRY", 3, false
        );
        CartResponse cart = new CartResponse(Map.of(5L, inactiveItem), new BigDecimal("399.98"), new BigDecimal("399.98"), "TRY", 2);

        when(userRepository.findByEmailAndDeletedFalse(USER_EMAIL)).thenReturn(Optional.of(user));
        when(userRepository.findByIdAndDeletedFalse(USER_ID)).thenReturn(Optional.of(user));
        when(cartService.getCart(USER_ID)).thenReturn(cart);

        ProductNotFoundException ex = assertThrows(ProductNotFoundException.class,
                () -> orderService.checkout(USER_EMAIL));

        assertEquals("Product is no longer available", ex.getMessage());
        verifyNoInteractions(stockService, orderRepository, transactionService, productRepository);
        verify(cartService, never()).clearCart(any());
    }

    @Test
    @DisplayName("checkout throws ProductNotFoundException when cart is empty without touching stock, orders, or cart (BE-FR-012)")
    void checkout_emptyCart_throwsProductNotFoundWithoutSideEffects() {
        User user = customerWithDefaultAddress();
        CartResponse emptyCart = new CartResponse(Map.of(), new BigDecimal("0.00"), new BigDecimal("0.00"), "TRY", 0);

        when(userRepository.findByIdAndDeletedFalse(USER_ID)).thenReturn(Optional.of(user));
        when(cartService.getCart(USER_ID)).thenReturn(emptyCart);

        ProductNotFoundException ex = assertThrows(ProductNotFoundException.class,
                () -> orderService.checkout(USER_ID));

        assertEquals("Cart is empty", ex.getMessage());
        verifyNoInteractions(stockService, orderRepository, transactionService, productRepository);
        verify(cartService, never()).clearCart(any());
    }

    @Test
    @DisplayName("checkout succeeds for active in-stock CartItemResponse items: reserves stock, persists order, and clears cart (BE-FR-012, BE-SC-004)")
    void checkout_allActiveInStockItems_reservesStockSavesOrderAndClearsCart() {
        User user = customerWithDefaultAddress();
        Product p1 = product(10L, "Wireless Mouse", "19.99", true);
        Product p2 = product(11L, "MacBook Pro 14", "59999.99", true);

        Map<Long, CartItemResponse> items = new LinkedHashMap<>();
        items.put(10L, new CartItemResponse(
                10L, "Wireless Mouse", new BigDecimal("19.99"), 3, new BigDecimal("59.97"),
                "https://cdn.example.com/10.jpg", "Aksesuar", "TRY", 10, true
        ));
        items.put(11L, new CartItemResponse(
                11L, "MacBook Pro 14", new BigDecimal("59999.99"), 2, new BigDecimal("119999.98"),
                "https://cdn.example.com/11.jpg", "Bilgisayar", "TRY", 5, true
        ));
        CartResponse cart = new CartResponse(items, new BigDecimal("120059.95"), new BigDecimal("120059.95"), "TRY", 5);

        when(userRepository.findByIdAndDeletedFalse(USER_ID)).thenReturn(Optional.of(user));
        when(cartService.getCart(USER_ID)).thenReturn(cart);
        when(productRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(p1));
        when(productRepository.findByIdAndDeletedFalse(11L)).thenReturn(Optional.of(p2));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            order.setId(500L);
            return order;
        });

        OrderResponse response = orderService.checkout(USER_ID);

        verify(stockService).reserveStock(10L, 3);
        verify(stockService).reserveStock(11L, 2);

        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(orderCaptor.capture());
        verify(cartService).clearCart(USER_ID);
        verifyNoInteractions(transactionService);

        Order savedOrder = orderCaptor.getValue();
        assertEquals(OrderStatus.CREATED, savedOrder.getStatus());
        assertEquals(new BigDecimal("120059.95"), savedOrder.getTotalPrice());
        assertEquals(2, savedOrder.getTotalPrice().scale());
        assertEquals(2, savedOrder.getOrderItems().size());
        assertEquals("Wireless Mouse", savedOrder.getOrderItems().get(0).getProductName());
        assertEquals(new BigDecimal("19.99"), savedOrder.getOrderItems().get(0).getPrice());
        assertEquals(3, savedOrder.getOrderItems().get(0).getQuantity());
        assertEquals("MacBook Pro 14", savedOrder.getOrderItems().get(1).getProductName());
        assertEquals(new BigDecimal("59999.99"), savedOrder.getOrderItems().get(1).getPrice());
        assertEquals(2, savedOrder.getOrderItems().get(1).getQuantity());

        assertNotNull(response);
        assertEquals(500L, response.id());
        assertEquals("CREATED", response.status());
        assertEquals(new BigDecimal("120059.95"), response.totalPrice());
        assertEquals(2, response.items().size());
        assertEquals("Apt 4B, Moda Cad, Kadikoy, Istanbul, Turkey", response.shippingAddress());
    }

    @Test
    @DisplayName("checkout rejects product deactivated between cart load and OrderItem persistence (BE-FR-012)")
    void checkout_productDeactivatedDuringCheckout_throwsProductNotFoundWithoutSavingOrderOrClearingCart() {
        User user = customerWithDefaultAddress();
        Product deactivatedProduct = product(10L, "Race Condition Item", "49.99", false);

        CartItemResponse cartItem = new CartItemResponse(
                10L, "Race Condition Item", new BigDecimal("49.99"), 1, new BigDecimal("49.99"),
                null, "Electronics", "TRY", 5, true
        );
        CartResponse cart = new CartResponse(Map.of(10L, cartItem), new BigDecimal("49.99"), new BigDecimal("49.99"), "TRY", 1);

        when(userRepository.findByIdAndDeletedFalse(USER_ID)).thenReturn(Optional.of(user));
        when(cartService.getCart(USER_ID)).thenReturn(cart);
        when(productRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(deactivatedProduct));

        ProductNotFoundException ex = assertThrows(ProductNotFoundException.class,
                () -> orderService.checkout(USER_ID));

        assertEquals("Product not found", ex.getMessage());
        verify(stockService).reserveStock(10L, 1);
        verifyNoInteractions(orderRepository, transactionService);
        verify(cartService, never()).clearCart(any());
    }
}
