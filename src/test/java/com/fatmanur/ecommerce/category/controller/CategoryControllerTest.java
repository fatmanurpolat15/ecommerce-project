package com.fatmanur.ecommerce.category.controller;

import com.fatmanur.ecommerce.auth.security.CustomUserDetailsService;
import com.fatmanur.ecommerce.auth.security.JwtAuthenticationFilter;
import com.fatmanur.ecommerce.auth.security.JwtUtil;
import com.fatmanur.ecommerce.auth.security.RestAccessDeniedHandler;
import com.fatmanur.ecommerce.auth.security.RestAuthenticationEntryPoint;
import com.fatmanur.ecommerce.auth.security.SecurityConfig;
import com.fatmanur.ecommerce.category.dto.CategoryRequest;
import com.fatmanur.ecommerce.category.dto.CategoryResponse;
import com.fatmanur.ecommerce.category.exception.CategoryNotFoundException;
import com.fatmanur.ecommerce.category.service.CategoryService;
import com.fatmanur.ecommerce.handler.GlobalExceptionHandler;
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

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CategoryController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        GlobalExceptionHandler.class
})
class CategoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CategoryService categoryService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private CacheManager cacheManager;

    @Test
    @DisplayName("Anonymous GET /api/v1/categories returns 200 OK with CategoryResponse JSON fields")
    void getAll_anonymous_returns200WithCategories() throws Exception {
        when(categoryService.getAll()).thenReturn(List.of(
                new CategoryResponse(1L, "Electronics", "Phones & laptops"),
                new CategoryResponse(2L, "Home", "Furniture")
        ));

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].name").value("Electronics"))
                .andExpect(jsonPath("$[0].description").value("Phones & laptops"))
                .andExpect(jsonPath("$[1].id").value(2))
                .andExpect(jsonPath("$[1].name").value("Home"));

        verify(categoryService).getAll();
    }

    @Test
    @DisplayName("Anonymous GET /api/v1/categories/{id} returns 200, 404 when deleted/missing, and 400 on non-numeric ID")
    void getById_anonymous_handles200And404And400() throws Exception {
        when(categoryService.getById(1L)).thenReturn(new CategoryResponse(1L, "Electronics", "Devices"));
        when(categoryService.getById(999L)).thenThrow(new CategoryNotFoundException("Category not found"));

        mockMvc.perform(get("/api/v1/categories/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.name").value("Electronics"));

        mockMvc.perform(get("/api/v1/categories/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Category not found"));

        mockMvc.perform(get("/api/v1/categories/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid parameter: id"));
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = "ADMIN")
    @DisplayName("ADMIN can create, update, and delete categories; blank name returns 400")
    void adminMutations_succeedAndValidate() throws Exception {
        when(categoryService.create(new CategoryRequest("Books", "All books")))
                .thenReturn(new CategoryResponse(3L, "Books", "All books"));
        when(categoryService.update(3L, new CategoryRequest("Literature", "Novels")))
                .thenReturn(new CategoryResponse(3L, "Literature", "Novels"));

        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Books", "description": "All books" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3));

        mockMvc.perform(put("/api/v1/categories/3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Literature", "description": "Novels" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Literature"));

        mockMvc.perform(delete("/api/v1/categories/3"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "   ", "description": "Invalid" }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @WithMockUser(username = "customer@example.com", roles = "CUSTOMER")
    @DisplayName("CUSTOMER receives 403 Forbidden on category write endpoints")
    void customerMutations_return403() throws Exception {
        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Books", "description": "Desc" }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(categoryService);
    }
}
