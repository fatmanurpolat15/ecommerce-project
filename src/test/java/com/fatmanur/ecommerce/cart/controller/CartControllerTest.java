package com.fatmanur.ecommerce.cart.controller;

import com.fatmanur.ecommerce.auth.security.CustomUserDetailsService;
import com.fatmanur.ecommerce.auth.security.JwtAuthenticationFilter;
import com.fatmanur.ecommerce.auth.security.JwtUtil;
import com.fatmanur.ecommerce.auth.security.RestAccessDeniedHandler;
import com.fatmanur.ecommerce.auth.security.RestAuthenticationEntryPoint;
import com.fatmanur.ecommerce.auth.security.SecurityConfig;
import com.fatmanur.ecommerce.cart.dto.AddToCartRequest;
import com.fatmanur.ecommerce.cart.dto.CartItemResponse;
import com.fatmanur.ecommerce.cart.dto.CartResponse;
import com.fatmanur.ecommerce.cart.exception.CartQuantityLimitException;
import com.fatmanur.ecommerce.cart.service.CartService;
import com.fatmanur.ecommerce.handler.GlobalExceptionHandler;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.stock.exception.InsufficientStockException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CartController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
class CartControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CartService cartService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private CacheManager cacheManager;

    private CartResponse sampleEnrichedCart() {
        Map<Long, CartItemResponse> items = new LinkedHashMap<>();
        items.put(1L, new CartItemResponse(
                1L,
                "MacBook Pro 14",
                new BigDecimal("59999.99"),
                2,
                new BigDecimal("119999.98"),
                "https://cdn.example.com/macbook-pro-14.jpg",
                "Bilgisayar",
                "TRY",
                5,
                true
        ));
        items.put(2L, new CartItemResponse(
                2L,
                "Discontinued Stand",
                new BigDecimal("499.99"),
                1,
                new BigDecimal("499.99"),
                null,
                "Aksesuar",
                "TRY",
                0,
                false
        ));
        return new CartResponse(
                items,
                new BigDecimal("120499.97"),
                new BigDecimal("120499.97"),
                "TRY",
                3
        );
    }

    // ==================== GET /api/v1/cart ====================

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("GET /api/v1/cart returns empty CartResponse schema for CUSTOMER (BE-FR-006, BE-FR-007, BE-SC-003)")
    void getCart_emptyCart_returns200WithEmptySchema() throws Exception {
        when(cartService.getCart("customer@example.com"))
                .thenReturn(new CartResponse(Map.of(), new BigDecimal("0.00"), new BigDecimal("0.00"), "TRY", 0));

        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items").isMap())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.subtotal").value(0.00))
                .andExpect(jsonPath("$.totalPrice").value(0.00))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.totalItemCount").value(0));

        verify(cartService).getCart("customer@example.com");
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("GET /api/v1/cart returns full enriched CartItemResponse and CartResponse JSON fields (BE-FR-005, BE-FR-006, BE-SC-003)")
    void getCart_enrichedCart_returnsFullSchema() throws Exception {
        when(cartService.getCart("customer@example.com")).thenReturn(sampleEnrichedCart());

        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items['1'].productId").value(1))
                .andExpect(jsonPath("$.items['1'].name").value("MacBook Pro 14"))
                .andExpect(jsonPath("$.items['1'].price").value(59999.99))
                .andExpect(jsonPath("$.items['1'].quantity").value(2))
                .andExpect(jsonPath("$.items['1'].lineTotal").value(119999.98))
                .andExpect(jsonPath("$.items['1'].imageUrl").value("https://cdn.example.com/macbook-pro-14.jpg"))
                .andExpect(jsonPath("$.items['1'].categoryName").value("Bilgisayar"))
                .andExpect(jsonPath("$.items['1'].currency").value("TRY"))
                .andExpect(jsonPath("$.items['1'].availableQuantity").value(5))
                .andExpect(jsonPath("$.items['1'].active").value(true))
                .andExpect(jsonPath("$.items['2'].productId").value(2))
                .andExpect(jsonPath("$.items['2'].imageUrl").value(nullValue()))
                .andExpect(jsonPath("$.items['2'].availableQuantity").value(0))
                .andExpect(jsonPath("$.items['2'].active").value(false))
                .andExpect(jsonPath("$.subtotal").value(120499.97))
                .andExpect(jsonPath("$.totalPrice").value(120499.97))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.totalItemCount").value(3));

        verify(cartService).getCart("customer@example.com");
    }

    // ==================== POST /api/v1/cart/items ====================

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("POST /api/v1/cart/items returns 200 OK with updated enriched CartResponse for CUSTOMER (BE-FR-008, BE-SC-003)")
    void addItem_validPayload_returns200WithEnrichedCartResponse() throws Exception {
        CartItemResponse item = new CartItemResponse(
                1L, "MacBook Pro 14", new BigDecimal("59999.99"), 2, new BigDecimal("119999.98"),
                "https://cdn.example.com/macbook-pro-14.jpg", "Bilgisayar", "TRY", 5, true
        );
        CartResponse updatedCart = new CartResponse(
                Map.of(1L, item), new BigDecimal("119999.98"), new BigDecimal("119999.98"), "TRY", 2
        );
        when(cartService.addItem("customer@example.com", new AddToCartRequest(1L, 2))).thenReturn(updatedCart);

        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": 1, "quantity": 2 }
                                """))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items['1'].productId").value(1))
                .andExpect(jsonPath("$.items['1'].name").value("MacBook Pro 14"))
                .andExpect(jsonPath("$.items['1'].price").value(59999.99))
                .andExpect(jsonPath("$.items['1'].quantity").value(2))
                .andExpect(jsonPath("$.items['1'].lineTotal").value(119999.98))
                .andExpect(jsonPath("$.items['1'].imageUrl").value("https://cdn.example.com/macbook-pro-14.jpg"))
                .andExpect(jsonPath("$.items['1'].categoryName").value("Bilgisayar"))
                .andExpect(jsonPath("$.items['1'].currency").value("TRY"))
                .andExpect(jsonPath("$.items['1'].availableQuantity").value(5))
                .andExpect(jsonPath("$.items['1'].active").value(true))
                .andExpect(jsonPath("$.subtotal").value(119999.98))
                .andExpect(jsonPath("$.totalPrice").value(119999.98))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.totalItemCount").value(2));

        verify(cartService).addItem("customer@example.com", new AddToCartRequest(1L, 2));
    }

    @ParameterizedTest(name = "Invalid payload rejected with 400: {0}")
    @ValueSource(strings = {
            """
            { "productId": 1, "quantity": 0 }
            """,
            """
            { "productId": 1, "quantity": 11 }
            """,
            """
            { "productId": null, "quantity": 2 }
            """,
            """
            { "productId": -1, "quantity": 2 }
            """,
            """
            { "productId": 0, "quantity": 2 }
            """
    })
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("POST /api/v1/cart/items rejects invalid quantity/productId with 400 ErrorResponse")
    void addItem_invalidPayload_returns400ErrorResponse(String invalidJson) throws Exception {
        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(cartService);
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("POST /api/v1/cart/items with malformed JSON returns 400 ErrorResponse")
    void addItem_malformedJson_returns400ErrorResponse() throws Exception {
        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"productId\": 1, \"quantity\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid request body"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(cartService);
    }

    // ==================== PUT /api/v1/cart/items/{productId} ====================

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("PUT /api/v1/cart/items/{productId}?quantity={q} returns 200 OK with updated enriched CartResponse (BE-FR-009, BE-SC-003)")
    void updateQuantity_validRequest_returns200WithEnrichedCartResponse() throws Exception {
        CartItemResponse item = new CartItemResponse(
                1L, "Wireless Mouse", new BigDecimal("19.99"), 3, new BigDecimal("59.97"),
                "https://cdn.example.com/mouse.jpg", "Aksesuar", "TRY", 10, true
        );
        CartResponse updatedCart = new CartResponse(
                Map.of(1L, item), new BigDecimal("59.97"), new BigDecimal("59.97"), "TRY", 3
        );
        when(cartService.updateQuantity("customer@example.com", 1L, 3)).thenReturn(updatedCart);

        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "3"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items['1'].productId").value(1))
                .andExpect(jsonPath("$.items['1'].name").value("Wireless Mouse"))
                .andExpect(jsonPath("$.items['1'].price").value(19.99))
                .andExpect(jsonPath("$.items['1'].quantity").value(3))
                .andExpect(jsonPath("$.items['1'].lineTotal").value(59.97))
                .andExpect(jsonPath("$.items['1'].imageUrl").value("https://cdn.example.com/mouse.jpg"))
                .andExpect(jsonPath("$.items['1'].categoryName").value("Aksesuar"))
                .andExpect(jsonPath("$.items['1'].currency").value("TRY"))
                .andExpect(jsonPath("$.items['1'].availableQuantity").value(10))
                .andExpect(jsonPath("$.items['1'].active").value(true))
                .andExpect(jsonPath("$.subtotal").value(59.97))
                .andExpect(jsonPath("$.totalPrice").value(59.97))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.totalItemCount").value(3));

        verify(cartService).updateQuantity("customer@example.com", 1L, 3);
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("PUT /api/v1/cart/items/{productId} rejects missing or invalid quantity/productId with 400 ErrorResponse (BE-FR-009)")
    void updateQuantity_missingOrMalformedParams_returns400ErrorResponse() throws Exception {
        mockMvc.perform(put("/api/v1/cart/items/1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required parameter: quantity"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: quantity"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(put("/api/v1/cart/items/abc").param("quantity", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: productId"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(cartService);
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("PUT /api/v1/cart/items/{productId} maps limit and insufficient-stock errors to 400 ErrorResponse (BE-FR-009)")
    void updateQuantity_limitAndStockErrors_return400ErrorResponse() throws Exception {
        when(cartService.updateQuantity("customer@example.com", 1L, 11))
                .thenThrow(new CartQuantityLimitException("Quantity must be between 1 and 10"));

        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "11"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Quantity must be between 1 and 10"))
                .andExpect(jsonPath("$.timestamp").exists());

        when(cartService.updateQuantity("customer@example.com", 1L, 5))
                .thenThrow(new InsufficientStockException("Insufficient stock for requested quantity"));

        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Insufficient stock for requested quantity"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("PUT /api/v1/cart/items/{productId} maps missing cart item and missing product to 404 ErrorResponse (BE-FR-010)")
    void updateQuantity_notInCartOrMissingProduct_returns404ErrorResponse() throws Exception {
        when(cartService.updateQuantity("customer@example.com", 42L, 2))
                .thenThrow(new ProductNotFoundException("Product not found in cart"));

        mockMvc.perform(put("/api/v1/cart/items/42").param("quantity", "2"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found in cart"))
                .andExpect(jsonPath("$.timestamp").exists());

        when(cartService.updateQuantity("customer@example.com", 999L, 2))
                .thenThrow(new ProductNotFoundException("Product not found"));

        mockMvc.perform(put("/api/v1/cart/items/999").param("quantity", "2"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    // ==================== DELETE /api/v1/cart/items/{productId} ====================

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("DELETE /api/v1/cart/items/{productId} returns 204 No Content with empty body for CUSTOMER (BE-FR-011, BE-SC-003)")
    void removeItem_customerRole_returns204NoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/cart/items/1"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(cartService).removeItem("customer@example.com", 1L);
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("DELETE /api/v1/cart/items/{productId} with invalid productId type returns 400 ErrorResponse")
    void removeItem_invalidProductId_returns400ErrorResponse() throws Exception {
        mockMvc.perform(delete("/api/v1/cart/items/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: productId"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(cartService);
    }

    // ==================== RBAC Enforcement (401 / 403) ====================

    @Test
    @DisplayName("Unauthenticated requests to all /api/v1/cart endpoints are rejected with 401 JSON ErrorResponse (BE-FR-013, BE-SC-003)")
    void allCartEndpoints_unauthenticated_return401ErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": 1, "quantity": 2 }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "2"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(delete("/api/v1/cart/items/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Authentication required"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(cartService);
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("ADMIN receives 403 Forbidden on all /api/v1/cart endpoints (@PreAuthorize CUSTOMER) (BE-FR-013, BE-SC-003)")
    void allCartEndpoints_adminRole_return403ErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/cart"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": 1, "quantity": 2 }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(put("/api/v1/cart/items/1").param("quantity", "2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(delete("/api/v1/cart/items/1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.timestamp").exists());

        verifyNoInteractions(cartService);
    }
}
