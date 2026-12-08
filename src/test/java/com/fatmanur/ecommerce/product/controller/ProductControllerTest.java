package com.fatmanur.ecommerce.product.controller;

import com.fatmanur.ecommerce.auth.security.CustomUserDetailsService;
import com.fatmanur.ecommerce.auth.security.JwtAuthenticationFilter;
import com.fatmanur.ecommerce.auth.security.JwtUtil;
import com.fatmanur.ecommerce.auth.security.RestAccessDeniedHandler;
import com.fatmanur.ecommerce.auth.security.RestAuthenticationEntryPoint;
import com.fatmanur.ecommerce.auth.security.SecurityConfig;
import com.fatmanur.ecommerce.handler.GlobalExceptionHandler;
import com.fatmanur.ecommerce.product.dto.ProductResponse;
import com.fatmanur.ecommerce.product.exception.InvalidCatalogQueryException;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.service.ProductService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ProductController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
class ProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private CacheManager cacheManager;

    private ProductResponse sampleProduct(Long id, String name, String price, boolean active, int stock) {
        return new ProductResponse(
                id,
                name,
                name + " description",
                new BigDecimal(price),
                "TRY",
                "https://cdn.example.com/" + id + ".png",
                "Electronics",
                active,
                stock
        );
    }

    // ==================== US1: Public Catalog Listing & Pagination ====================

    @Test
    @DisplayName("Anonymous GET /api/v1/products returns paginated ProductResponse with availableQuantity and default page=0, size=12")
    void getAll_anonymousDefaultPagination_returns200PageWithStock() throws Exception {
        Page<ProductResponse> page = new PageImpl<>(
                List.of(
                        sampleProduct(20L, "Newest Phone", "45000.00", true, 8),
                        sampleProduct(19L, "Out of Stock Mouse", "499.90", true, 0)
                ),
                PageRequest.of(0, 12, Sort.by("id").descending()),
                2
        );
        when(productService.getProducts(null, null, null, null, null, null, 0, 12)).thenReturn(page);

        mockMvc.perform(get("/api/v1/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(20))
                .andExpect(jsonPath("$.content[0].availableQuantity").value(8))
                .andExpect(jsonPath("$.content[1].id").value(19))
                .andExpect(jsonPath("$.content[1].availableQuantity").value(0))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.number").value(0))
                .andExpect(jsonPath("$.size").value(12));

        verify(productService).getProducts(null, null, null, null, null, null, 0, 12);
    }

    @Test
    @DisplayName("Anonymous GET /api/v1/products on out-of-range page returns empty content with accurate totals")
    void getAll_outOfRangePage_returnsEmptyContentWithTotals() throws Exception {
        Page<ProductResponse> emptyPage = new PageImpl<>(
                List.of(),
                PageRequest.of(5, 12, Sort.by("id").descending()),
                2
        );
        when(productService.getProducts(null, null, null, null, null, null, 5, 12)).thenReturn(emptyPage);

        mockMvc.perform(get("/api/v1/products").param("page", "5").param("size", "12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.number").value(5));
    }

    @Test
    @DisplayName("GET /api/v1/products returns 400 ErrorResponse on invalid page/size bounds and non-numeric types")
    void getAll_invalidBoundsAndTypes_returns400() throws Exception {
        when(productService.getProducts(null, null, null, null, null, null, -1, 12))
                .thenThrow(new InvalidCatalogQueryException("Page index must not be negative"));
        when(productService.getProducts(null, null, null, null, null, null, 0, 0))
                .thenThrow(new InvalidCatalogQueryException("Page size must be between 1 and 50"));
        when(productService.getProducts(null, null, null, null, null, null, 0, 51))
                .thenThrow(new InvalidCatalogQueryException("Page size must be between 1 and 50"));

        mockMvc.perform(get("/api/v1/products").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Page index must not be negative"));

        mockMvc.perform(get("/api/v1/products").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/products").param("size", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/products").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: page"));

        mockMvc.perform(get("/api/v1/products").param("size", "xyz"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: size"));
    }

    // ==================== US3, US4, US5: Unified Query Params ====================

    @Test
    @DisplayName("GET /api/v1/products forwards raw query aliases (q, keyword, categoryIds, categoryId, minPrice, maxPrice) to ProductService")
    void getAll_unifiedFilters_delegatesRawQueryParamsToService() throws Exception {
        when(productService.getProducts(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(Page.empty());

        mockMvc.perform(get("/api/v1/products")
                        .param("q", "pro")
                        .param("keyword", "ignored")
                        .param("categoryIds", "1,3")
                        .param("categoryId", "99")
                        .param("minPrice", "5000")
                        .param("maxPrice", "70000")
                        .param("page", "0")
                        .param("size", "12"))
                .andExpect(status().isOk());

        verify(productService).getProducts(
                "pro", "ignored", List.of(1L, 3L), 99L, new BigDecimal("5000"), new BigDecimal("70000"), 0, 12);

        mockMvc.perform(get("/api/v1/products")
                        .param("keyword", "Mac")
                        .param("categoryIds", "1")
                        .param("categoryIds", "2"))
                .andExpect(status().isOk());

        verify(productService).getProducts(null, "Mac", List.of(1L, 2L), null, null, null, 0, 12);

        mockMvc.perform(get("/api/v1/products").param("categoryId", "4"))
                .andExpect(status().isOk());

        verify(productService).getProducts(null, null, null, 4L, null, null, 0, 12);
    }

    @Test
    @DisplayName("GET /api/v1/products returns 400 for non-positive/non-numeric categoryIds and invalid/non-numeric price bounds")
    void getAll_invalidCategoryOrPriceParams_returns400() throws Exception {
        when(productService.getProducts(isNull(), isNull(), eq(List.of(0L)), isNull(), isNull(), isNull(), eq(0), eq(12)))
                .thenThrow(new InvalidCatalogQueryException("Category IDs must be positive"));
        when(productService.getProducts(isNull(), isNull(), isNull(), isNull(), eq(new BigDecimal("-5")), isNull(), eq(0), eq(12)))
                .thenThrow(new InvalidCatalogQueryException("Minimum price must not be negative"));
        when(productService.getProducts(isNull(), isNull(), isNull(), isNull(), eq(new BigDecimal("500")), eq(new BigDecimal("100")), eq(0), eq(12)))
                .thenThrow(new InvalidCatalogQueryException("Minimum price cannot be greater than maximum price"));

        mockMvc.perform(get("/api/v1/products").param("categoryIds", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/products").param("categoryIds", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: categoryIds"));

        mockMvc.perform(get("/api/v1/products").param("minPrice", "-5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/products").param("minPrice", "500").param("maxPrice", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(get("/api/v1/products").param("minPrice", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: minPrice"));
    }

    // ==================== US2: GET /api/v1/products/{id} ====================

    @Test
    @DisplayName("GET /api/v1/products/{id} returns 200 for active in-stock, zero-stock, and inactive products")
    void getById_existingProducts_returns200WithAvailableQuantity() throws Exception {
        when(productService.getById(1L)).thenReturn(sampleProduct(1L, "Laptop", "50000.00", true, 5));
        when(productService.getById(2L)).thenReturn(sampleProduct(2L, "Draft Watch", "3000.00", false, 0));

        mockMvc.perform(get("/api/v1/products/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.availableQuantity").value(5));

        mockMvc.perform(get("/api/v1/products/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.availableQuantity").value(0));
    }

    @Test
    @DisplayName("GET /api/v1/products/{id} returns 404 when deleted/missing and 400 on /products/abc")
    void getById_missingOrInvalidId_returns404And400() throws Exception {
        when(productService.getById(999L)).thenThrow(new ProductNotFoundException("Product not found"));

        mockMvc.perform(get("/api/v1/products/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found"));

        mockMvc.perform(get("/api/v1/products/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: id"));
    }

    // ==================== Backward-Compatible Legacy Endpoints ====================

    @Test
    @DisplayName("Legacy /search, /category/{id}, and /price work and enforce required params with 400")
    void legacyEndpoints_validAndMissingParams_return200And400() throws Exception {
        when(productService.searchByKeyword("pro", 0, 10)).thenReturn(Page.empty());
        when(productService.getByCategoryId(1L, 0, 10)).thenReturn(Page.empty());
        when(productService.getByPriceRange(new BigDecimal("10"), new BigDecimal("100"), null, null, 0, 10))
                .thenReturn(Page.empty());

        mockMvc.perform(get("/api/v1/products/search").param("keyword", "pro"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/products/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required parameter: keyword"));

        mockMvc.perform(get("/api/v1/products/category/1"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/products/category/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: categoryId"));

        mockMvc.perform(get("/api/v1/products/price").param("minPrice", "10").param("maxPrice", "100"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/products/price").param("minPrice", "10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Missing required parameter: maxPrice"));
        mockMvc.perform(get("/api/v1/products/price").param("minPrice", "abc").param("maxPrice", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: minPrice"));
    }

    // ==================== Admin DELETE /api/v1/products/{id} ====================

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("DELETE /api/v1/products/{id} returns 204 No Content with empty body for ADMIN")
    void delete_admin_returns204NoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/products/1"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(productService).delete(1L);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("DELETE /api/v1/products/{id} returns 404 when product is missing or already deleted")
    void delete_missingProduct_returns404() throws Exception {
        doThrow(new ProductNotFoundException("Product not found")).when(productService).delete(999L);

        mockMvc.perform(delete("/api/v1/products/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product not found"));
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    @DisplayName("DELETE /api/v1/products/{id} returns 403 Forbidden for CUSTOMER")
    void delete_customer_returns403() throws Exception {
        mockMvc.perform(delete("/api/v1/products/1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verify(productService, never()).delete(anyLong());
    }

    @Test
    @DisplayName("DELETE /api/v1/products/{id} returns 401 Unauthorized for anonymous guest")
    void delete_guest_returns401() throws Exception {
        mockMvc.perform(delete("/api/v1/products/1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        verify(productService, never()).delete(anyLong());
    }
}
