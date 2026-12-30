package com.fatmanur.ecommerce.handler;

import com.fatmanur.ecommerce.auth.controller.AuthController;
import com.fatmanur.ecommerce.auth.dto.ErrorResponse;
import com.fatmanur.ecommerce.auth.exception.AdminDeactivationNotAllowedException;
import com.fatmanur.ecommerce.auth.security.CustomUserDetailsService;
import com.fatmanur.ecommerce.auth.security.JwtAuthenticationFilter;
import com.fatmanur.ecommerce.auth.security.JwtUtil;
import com.fatmanur.ecommerce.auth.security.RestAccessDeniedHandler;
import com.fatmanur.ecommerce.auth.security.RestAuthenticationEntryPoint;
import com.fatmanur.ecommerce.auth.security.SecurityConfig;
import com.fatmanur.ecommerce.auth.service.AuthService;
import com.fatmanur.ecommerce.auth.service.CookieService;
import com.fatmanur.ecommerce.cart.controller.CartController;
import com.fatmanur.ecommerce.cart.dto.AddToCartRequest;
import com.fatmanur.ecommerce.cart.exception.CartQuantityLimitException;
import com.fatmanur.ecommerce.cart.service.CartService;
import com.fatmanur.ecommerce.product.controller.ProductController;
import com.fatmanur.ecommerce.product.exception.InvalidCatalogQueryException;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.service.ProductService;
import com.fatmanur.ecommerce.stock.exception.InsufficientStockException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {ProductController.class, CartController.class, AuthController.class})
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private CartService cartService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private CookieService cookieService;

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
        when(cartService.addItem(anyString(), any(AddToCartRequest.class)))
                .thenThrow(new InsufficientStockException("Product is out of stock"));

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
        when(cartService.addItem(anyString(), any(AddToCartRequest.class)))
                .thenThrow(new CartQuantityLimitException("Maximum 10 items per product allowed in cart"));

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
    @DisplayName("CartService.updateQuantity exceptions map to standardized 404/400 ErrorResponse")
    void updateCartQuantity_exceptionsMapToErrorResponse() throws Exception {
        when(cartService.updateQuantity(anyString(), any(Long.class), anyInt()))
                .thenThrow(new ProductNotFoundException("Product not found in cart"));

        mockMvc.perform(put("/api/v1/cart/items/99").param("quantity", "2"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found in cart"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(put("/api/v1/cart/items/99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required parameter: quantity"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("Generic IllegalArgumentException falls through to sanitized 500 without leaking raw message")
    void illegalArgument_fallsThroughToSanitized500() throws Exception {
        String sensitiveInternalDetail = "internal-secret-sql-param-leak";
        when(cartService.addItem(anyString(), any(AddToCartRequest.class)))
                .thenThrow(new IllegalArgumentException(sensitiveInternalDetail));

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

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("AdminDeactivationNotAllowedException returns 409 Conflict ErrorResponse")
    void adminDeactivationNotAllowed_returns409ErrorResponse() throws Exception {
        doThrow(new AdminDeactivationNotAllowedException("Cannot deactivate the last active administrator"))
                .when(authService).deleteUser(1L, "admin@example.com");

        mockMvc.perform(delete("/api/v1/auth/users/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Cannot deactivate the last active administrator"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("InvalidCatalogQueryException returns 400 Bad Request ErrorResponse")
    void invalidCatalogQuery_returns400ErrorResponse() throws Exception {
        when(productService.getProducts(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new InvalidCatalogQueryException("Minimum price cannot be greater than maximum price"));

        mockMvc.perform(get("/api/v1/products")
                        .param("minPrice", "500")
                        .param("maxPrice", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Minimum price cannot be greater than maximum price"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("MissingServletRequestParameterException on /products/search and /products/price returns 400 ErrorResponse")
    void missingRequestParam_returns400ErrorResponse() throws Exception {
        mockMvc.perform(get("/api/v1/products/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required parameter: keyword"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(get("/api/v1/products/price").param("minPrice", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required parameter: maxPrice"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("HandlerMethodValidationException maps to standardized 400 Bad Request ErrorResponse")
    void handlerMethodValidation_returns400ErrorResponse() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        HandlerMethodValidationException ex = mock(HandlerMethodValidationException.class);

        ResponseEntity<ErrorResponse> response = handler.handleMethodValidation(ex);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(400, response.getBody().status());
        assertEquals("Invalid request parameters", response.getBody().message());
        assertNotNull(response.getBody().timestamp());
    }
}
