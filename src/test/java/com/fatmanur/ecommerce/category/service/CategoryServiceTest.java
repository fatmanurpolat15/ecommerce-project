package com.fatmanur.ecommerce.category.service;

import com.fatmanur.ecommerce.category.dto.CategoryRequest;
import com.fatmanur.ecommerce.category.dto.CategoryResponse;
import com.fatmanur.ecommerce.category.entity.Category;
import com.fatmanur.ecommerce.category.exception.CategoryAlreadyExistsException;
import com.fatmanur.ecommerce.category.exception.CategoryNotFoundException;
import com.fatmanur.ecommerce.category.repository.CategoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;

    @InjectMocks
    private CategoryService categoryService;

    @Test
    @DisplayName("getAll returns non-deleted categories via findByDeletedFalse mapped to CategoryResponse")
    void getAll_returnsNonDeletedCategories() {
        Category c1 = Category.builder().id(1L).name("Electronics").description("Tech").deleted(false).build();
        Category c2 = Category.builder().id(2L).name("Books").description("Reading").deleted(false).build();
        when(categoryRepository.findByDeletedFalse()).thenReturn(List.of(c1, c2));

        List<CategoryResponse> result = categoryService.getAll();

        assertEquals(List.of(
                new CategoryResponse(1L, "Electronics", "Tech"),
                new CategoryResponse(2L, "Books", "Reading")
        ), result);
        verify(categoryRepository).findByDeletedFalse();
    }

    @Test
    @DisplayName("getById returns CategoryResponse when active and throws CategoryNotFoundException when missing/deleted")
    void getById_existingAndMissing() {
        Category c = Category.builder().id(1L).name("Electronics").description("Tech").deleted(false).build();
        when(categoryRepository.findByIdAndDeletedFalse(1L)).thenReturn(Optional.of(c));
        when(categoryRepository.findByIdAndDeletedFalse(999L)).thenReturn(Optional.empty());

        assertEquals(new CategoryResponse(1L, "Electronics", "Tech"), categoryService.getById(1L));
        assertThrows(CategoryNotFoundException.class, () -> categoryService.getById(999L));
    }

    @Test
    @DisplayName("create persists unique category and throws CategoryAlreadyExistsException on duplicate name")
    void create_uniqueAndDuplicate() {
        when(categoryRepository.existsByName("Electronics")).thenReturn(false);
        when(categoryRepository.save(any(Category.class))).thenAnswer(inv -> {
            Category c = inv.getArgument(0);
            c.setId(10L);
            return c;
        });

        CategoryResponse created = categoryService.create(new CategoryRequest("Electronics", "Devices"));
        assertEquals(new CategoryResponse(10L, "Electronics", "Devices"), created);

        when(categoryRepository.existsByName("Electronics")).thenReturn(true);
        assertThrows(CategoryAlreadyExistsException.class,
                () -> categoryService.create(new CategoryRequest("Electronics", "Duplicate")));
    }

    @Test
    @DisplayName("update modifies active category and throws CategoryNotFoundException when missing/deleted")
    void update_existingAndMissing() {
        Category existing = Category.builder().id(5L).name("Old").description("Old desc").deleted(false).build();
        when(categoryRepository.findByIdAndDeletedFalse(5L)).thenReturn(Optional.of(existing));
        when(categoryRepository.save(existing)).thenReturn(existing);

        CategoryResponse updated = categoryService.update(5L, new CategoryRequest("New", "New desc"));
        assertEquals(new CategoryResponse(5L, "New", "New desc"), updated);

        when(categoryRepository.findByIdAndDeletedFalse(404L)).thenReturn(Optional.empty());
        assertThrows(CategoryNotFoundException.class,
                () -> categoryService.update(404L, new CategoryRequest("X", "Y")));
    }

    @Test
    @DisplayName("delete soft-deletes active category and throws CategoryNotFoundException when missing/deleted")
    void delete_existingAndMissing() {
        Category existing = Category.builder().id(5L).name("To Delete").deleted(false).build();
        when(categoryRepository.findByIdAndDeletedFalse(5L)).thenReturn(Optional.of(existing));

        categoryService.delete(5L);

        assertTrue(existing.isDeleted());
        verify(categoryRepository).save(existing);

        when(categoryRepository.findByIdAndDeletedFalse(404L)).thenReturn(Optional.empty());
        assertThrows(CategoryNotFoundException.class, () -> categoryService.delete(404L));
    }

    @Test
    @DisplayName("CategoryService declares @Cacheable on reads and @CacheEvict(allEntries = true) on create/update/delete")
    void cachingAnnotations_areConfiguredCorrectly() throws Exception {
        Method getAll = CategoryService.class.getMethod("getAll");
        Cacheable getAllCache = getAll.getAnnotation(Cacheable.class);
        assertNotNull(getAllCache);
        assertArrayEquals(new String[]{"categories"}, getAllCache.value());

        for (Method m : List.of(
                CategoryService.class.getMethod("create", CategoryRequest.class),
                CategoryService.class.getMethod("update", Long.class, CategoryRequest.class),
                CategoryService.class.getMethod("delete", Long.class)
        )) {
            CacheEvict evict = m.getAnnotation(CacheEvict.class);
            assertNotNull(evict, m.getName() + " must declare @CacheEvict");
            assertArrayEquals(new String[]{"categories"}, evict.value());
            assertTrue(evict.allEntries(), m.getName() + " must evict allEntries=true");
        }
    }
}
