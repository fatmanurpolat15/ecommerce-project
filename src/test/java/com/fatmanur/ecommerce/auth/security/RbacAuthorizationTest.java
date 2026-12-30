package com.fatmanur.ecommerce.auth.security;

import com.fatmanur.ecommerce.auth.controller.AuthController;
import com.fatmanur.ecommerce.auth.dto.UserResponse;
import com.fatmanur.ecommerce.auth.service.AuthService;
import com.fatmanur.ecommerce.auth.service.CookieService;
import com.fatmanur.ecommerce.cart.controller.CartController;
import com.fatmanur.ecommerce.cart.dto.CartResponse;
import com.fatmanur.ecommerce.cart.service.CartService;
import com.fatmanur.ecommerce.category.controller.CategoryController;
import com.fatmanur.ecommerce.category.dto.CategoryResponse;
import com.fatmanur.ecommerce.category.service.CategoryService;
import com.fatmanur.ecommerce.handler.GlobalExceptionHandler;
import com.fatmanur.ecommerce.order.controller.OrderController;
import com.fatmanur.ecommerce.order.dto.OrderResponse;
import com.fatmanur.ecommerce.order.dto.OrderStatusUpdateRequest;
import com.fatmanur.ecommerce.order.enums.OrderStatus;
import com.fatmanur.ecommerce.order.service.OrderService;
import com.fatmanur.ecommerce.product.controller.ProductController;
import com.fatmanur.ecommerce.product.dto.ProductResponse;
import com.fatmanur.ecommerce.product.service.ProductService;
import com.fatmanur.ecommerce.stock.controller.StockController;
import com.fatmanur.ecommerce.stock.dto.StockResponse;
import com.fatmanur.ecommerce.stock.service.StockService;
import com.fatmanur.ecommerce.transaction.controller.AdminController;
import com.fatmanur.ecommerce.transaction.service.TransactionService;
import com.fatmanur.ecommerce.user.controller.AddressController;
import com.fatmanur.ecommerce.user.enums.Role;
import com.fatmanur.ecommerce.user.service.AddressService;
import jakarta.validation.Valid;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {
        AuthController.class,
        ProductController.class,
        CategoryController.class,
        StockController.class,
        CartController.class,
        OrderController.class,
        AddressController.class,
        AdminController.class
})
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class,
        CookieService.class
})
class RbacAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private CategoryService categoryService;

    @MockitoBean
    private StockService stockService;

    @MockitoBean
    private CartService cartService;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private AddressService addressService;

    @MockitoBean
    private TransactionService transactionService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private CacheManager cacheManager;

    // ==================== Guest (Unauthenticated) ====================

    @Test
    @DisplayName("Guest receives 200 OK on public catalog GET routes")
    void guest_publicCatalogRoutes_return200() throws Exception {
        when(productService.getProducts(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(Page.empty());
        when(categoryService.getAll()).thenReturn(List.of());
        when(stockService.getByProductId(1L)).thenReturn(new StockResponse(1L, 1L, 5, 0));

        mockMvc.perform(get("/api/v1/products")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/categories")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/stocks/1")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Guest receives 401 JSON ErrorResponse on all protected customer and admin routes")
    void guest_protectedRoutes_return401JsonErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(get("/api/v1/cart")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "2"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(delete("/api/v1/cart/items/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/addresses")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/admin/payments")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/transactions/1")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(get("/api/v1/auth/admin/dashboard")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(delete("/api/v1/auth/users/2")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(patch("/api/v1/orders/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "FULFILLED" }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        mockMvc.perform(put("/api/v1/stocks/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "quantity": 10 }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    // ==================== CUSTOMER ====================

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("CUSTOMER succeeds (200 OK) on /auth/me, /cart, customer /orders, and /addresses")
    void customer_allowedRoutes_return200() throws Exception {
        when(authService.getCurrentUser("customer@example.com"))
                .thenReturn(new UserResponse(10L, "customer@example.com", "Customer", Role.CUSTOMER));
        when(cartService.getCart("customer@example.com"))
                .thenReturn(new CartResponse(Map.of(), new BigDecimal("0.00"), new BigDecimal("0.00"), "TRY", 0));
        when(orderService.getOrders("customer@example.com")).thenReturn(List.of());
        when(addressService.getAddresses("customer@example.com")).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/auth/me")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/cart")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/addresses")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("CUSTOMER receives 403 JSON ErrorResponse on all ADMIN routes (filter-level and method-level)")
    void customer_adminRoutes_return403JsonErrorResponse() throws Exception {
        // Filter-level SecurityConfig matchers (RestAccessDeniedHandler)
        mockMvc.perform(get("/api/v1/admin/payments"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(get("/api/v1/admin/orders/1/payments"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));

        mockMvc.perform(get("/api/v1/transactions/1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));

        // Method-level @PreAuthorize("hasRole('ADMIN')") (GlobalExceptionHandler)
        mockMvc.perform(get("/api/v1/auth/admin/dashboard"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));

        mockMvc.perform(delete("/api/v1/auth/users/2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(patch("/api/v1/orders/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "FULFILLED" }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/api/v1/stocks/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "quantity": 10 }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Item", "description": "Desc", "price": 100.00, "categoryId": 1 }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Books", "description": "All books" }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    // ==================== ADMIN ====================

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("ADMIN succeeds (200/204) on /auth/me, /admin/**, /auth/admin/dashboard, DELETE /auth/users/{id}, PATCH /orders/{id}/status, PUT /stocks/{id}, catalog writes")
    void admin_allowedRoutes_return200() throws Exception {
        when(authService.getCurrentUser("admin@example.com"))
                .thenReturn(new UserResponse(1L, "admin@example.com", "Admin", Role.ADMIN));
        when(transactionService.getAllTransactions()).thenReturn(List.of());
        when(orderService.updateOrderStatus(1L, OrderStatus.FULFILLED))
                .thenReturn(new OrderResponse(1L, "ORD-1", "FULFILLED", "Address", List.of(), BigDecimal.TEN, null, null, List.of()));
        when(stockService.adjust(eq(1L), any())).thenReturn(new StockResponse(1L, 1L, 20, 0));
        when(productService.create(any())).thenReturn(
                new ProductResponse(1L, "Item", "Desc", new BigDecimal("100.00"), "TRY", null, "Electronics", true, 0));
        when(categoryService.create(any())).thenReturn(new CategoryResponse(1L, "Books", "All books"));

        mockMvc.perform(get("/api/v1/auth/me")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/auth/admin/dashboard")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/payments")).andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/auth/users/2")).andExpect(status().isNoContent());
        mockMvc.perform(patch("/api/v1/orders/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "FULFILLED" }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/stocks/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "quantity": 20 }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Item", "description": "Desc", "price": 100.00, "categoryId": 1 }
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Books", "description": "All books" }
                                """))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("ADMIN receives 403 JSON ErrorResponse on all CUSTOMER-only /cart, customer /orders, and /addresses routes")
    void admin_customerOnlyRoutes_return403JsonErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": 1, "quantity": 1 }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(delete("/api/v1/cart/items/1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(post("/api/v1/orders/checkout")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(get("/api/v1/orders/1")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(patch("/api/v1/orders/1/cancel")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(post("/api/v1/orders/1/retry-payment")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(get("/api/v1/addresses")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(post("/api/v1/addresses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "address": "Apt 4B",
                                  "street": "Moda Cad",
                                  "district": "Kadikoy",
                                  "city": "Istanbul",
                                  "country": "Turkey",
                                  "zipCode": "34710"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mockMvc.perform(delete("/api/v1/addresses/1")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
    }

    // ==================== @Valid on PATCH /api/v1/orders/{id}/status ====================

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("OrderController#updateOrderStatus declares @Valid and rejects invalid OrderStatus enum JSON with 400")
    void updateOrderStatus_hasValidAnnotationAndRejectsInvalidEnum() throws Exception {
        Method method = OrderController.class.getMethod("updateOrderStatus", Long.class, OrderStatusUpdateRequest.class);
        Parameter requestParam = method.getParameters()[1];
        assertTrue(requestParam.isAnnotationPresent(Valid.class),
                "OrderController#updateOrderStatus must annotate OrderStatusUpdateRequest with @Valid");

        mockMvc.perform(patch("/api/v1/orders/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "status": "NOT_A_REAL_STATUS" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid request body"))
                .andExpect(jsonPath("$.timestamp").exists());
    }
}
