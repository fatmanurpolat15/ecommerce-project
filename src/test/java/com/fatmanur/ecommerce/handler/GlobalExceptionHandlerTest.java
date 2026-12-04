package com.fatmanur.ecommerce.handler;

import com.fatmanur.ecommerce.auth.security.CustomUserDetailsService;
import com.fatmanur.ecommerce.auth.security.JwtAuthenticationFilter;
import com.fatmanur.ecommerce.auth.security.JwtUtil;
import com.fatmanur.ecommerce.auth.security.SecurityConfig;
import com.fatmanur.ecommerce.cart.controller.CartController;
import com.fatmanur.ecommerce.cart.dto.AddToCartRequest;
import com.fatmanur.ecommerce.cart.exception.CartQuantityLimitException;
import com.fatmanur.ecommerce.cart.service.CartService;
import com.fatmanur.ecommerce.product.controller.ProductController;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.service.ProductService;
import com.fatmanur.ecommerce.stock.exception.InsufficientStockException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {ProductController.class, CartController.class})
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, GlobalExceptionHandler.class})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private CartService cartService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private CacheManager cacheManager;

    @Test
    @DisplayName("MethodArgumentTypeMismatchException on /api/v1/products/abc returns 400 ErrorResponse without raw input or stack trace")
    void typeMismatch_invalidPathVariable_returns400WithoutRawInputOrStackTrace() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/products/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: id"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains("abc"), "Response must not reflect raw invalid input");
        assertFalse(body.contains("Exception"), "Response must not leak exception class names");
        assertFalse(body.contains("java.lang"), "Response must not leak Java types/stack traces");
    }

    @Test
    @DisplayName("ProductNotFoundException returns 404 Not Found ErrorResponse")
    void productNotFound_returns404ErrorResponse() throws Exception {
        when(productService.getById(999L))
                .thenThrow(new ProductNotFoundException("Product not found"));

        mockMvc.perform(get("/api/v1/products/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("InsufficientStockException returns 400 Bad Request ErrorResponse")
    void insufficientStock_returns400ErrorResponse() throws Exception {
        doThrow(new InsufficientStockException("Product is out of stock"))
                .when(cartService).addItem(anyString(), any(AddToCartRequest.class));

        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": 1, "quantity": 2 }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Product is out of stock"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("CartQuantityLimitException returns 400 Bad Request ErrorResponse")
    void cartQuantityLimit_returns400ErrorResponse() throws Exception {
        doThrow(new CartQuantityLimitException("Maximum 10 items per product allowed in cart"))
                .when(cartService).addItem(anyString(), any(AddToCartRequest.class));

        mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": 1, "quantity": 5 }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Maximum 10 items per product allowed in cart"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("Generic IllegalArgumentException falls through to sanitized 500 without leaking raw message")
    void illegalArgument_fallsThroughToSanitized500() throws Exception {
        String sensitiveInternalDetail = "internal-secret-sql-param-leak";
        doThrow(new IllegalArgumentException(sensitiveInternalDetail))
                .when(cartService).addItem(anyString(), any(AddToCartRequest.class));

        MvcResult result = mockMvc.perform(post("/api/v1/cart/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "productId": 1, "quantity": 5 }
                                """))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertFalse(body.contains(sensitiveInternalDetail), "500 response must not leak raw IllegalArgumentException message");
    }
}
