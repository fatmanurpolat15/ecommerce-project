package com.fatmanur.ecommerce.product.service;

import com.fatmanur.ecommerce.category.exception.CategoryNotFoundException;
import com.fatmanur.ecommerce.category.repository.CategoryRepository;
import com.fatmanur.ecommerce.product.dto.ProductRequest;
import com.fatmanur.ecommerce.product.dto.ProductResponse;
import com.fatmanur.ecommerce.product.entity.Product;
import com.fatmanur.ecommerce.product.exception.InvalidCatalogQueryException;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.repository.ProductRepository;
import com.fatmanur.ecommerce.product.specification.ProductSpecification;
import com.fatmanur.ecommerce.stock.entity.Inventory;
import com.fatmanur.ecommerce.stock.repository.InventoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final int MAX_PAGE_SIZE = 50;

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final InventoryRepository inventoryRepository;

    public ProductResponse create(ProductRequest request) {
        var category = categoryRepository.findByIdAndDeletedFalse(request.categoryId())
                .orElseThrow(() -> new CategoryNotFoundException("Category not found"));

        Product product = Product.builder()
                .name(request.name())
                .description(request.description())
                .price(request.price())
                .currency(request.currency() != null ? request.currency() : "TRY")
                .imageUrl(request.imageUrl())
                .category(category)
                .build();
        Product saved = productRepository.save(product);
        return toResponse(saved, 0);
    }

    @Cacheable(value = "products", key = "#id")
    public ProductResponse getById(Long id) {
        Product product = productRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found"));
        return toResponse(product, resolveAvailableQuantity(product.getId()));
    }

    public Page<ProductResponse> getProducts(
            String q,
            String keyword,
            List<Long> categoryIds,
            Long categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            int page,
            int size) {
        String effectiveKeyword = resolveKeyword(q, keyword);
        List<Long> effectiveCategoryIds = resolveCategoryIds(categoryIds, categoryId);
        return getProducts(effectiveKeyword, effectiveCategoryIds, minPrice, maxPrice, page, size);
    }

    public Page<ProductResponse> getProducts(
            String keyword,
            List<Long> categoryIds,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            int page,
            int size) {
        validateCatalogQuery(categoryIds, minPrice, maxPrice, page, size);
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").descending());
        Specification<Product> spec = ProductSpecification.buildPublicCatalogSpec(
                keyword, categoryIds, minPrice, maxPrice);
        Page<Product> products = productRepository.findAll(spec, pageable);
        return mapPageWithStock(products);
    }

    public Page<ProductResponse> getByCategoryId(Long categoryId, int page, int size) {
        List<Long> targetCategoryIds = Collections.singletonList(categoryId);
        return getProducts(null, targetCategoryIds, null, null, page, size);
    }

    public Page<ProductResponse> searchByKeyword(String keyword, int page, int size) {
        return getProducts(keyword, null, null, null, page, size);
    }

    public Page<ProductResponse> getByPriceRange(
            BigDecimal minPrice,
            BigDecimal maxPrice,
            List<Long> categoryIds,
            Long categoryId,
            int page,
            int size) {
        List<Long> targetCategoryIds = resolveCategoryIds(categoryIds, categoryId);
        return getProducts(null, targetCategoryIds, minPrice, maxPrice, page, size);
    }

    public static String resolveKeyword(String q, String keyword) {
        return (q != null && !q.isBlank()) ? q : keyword;
    }

    public static List<Long> resolveCategoryIds(List<Long> categoryIds, Long categoryId) {
        if (categoryIds != null && !categoryIds.isEmpty()) {
            return categoryIds;
        }
        if (categoryId != null) {
            return List.of(categoryId);
        }
        return null;
    }

    @CacheEvict(value = "products", key = "#id")
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = productRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found"));

        var category = categoryRepository.findByIdAndDeletedFalse(request.categoryId())
                .orElseThrow(() -> new CategoryNotFoundException("Category not found"));

        product.setName(request.name());
        product.setDescription(request.description());
        product.setPrice(request.price());
        product.setCurrency(request.currency() != null ? request.currency() : "TRY");
        product.setImageUrl(request.imageUrl());
        product.setCategory(category);

        Product saved = productRepository.save(product);
        return toResponse(saved, resolveAvailableQuantity(saved.getId()));
    }

    @CacheEvict(value = "products", key = "#id")
    public void delete(Long id) {
        Product product = productRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found"));
        product.setDeleted(true);
        productRepository.save(product);
    }

    @CacheEvict(value = "products", key = "#id")
    public ProductResponse toggleActive(Long id) {
        Product product = productRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new ProductNotFoundException("Product not found"));
        product.setActive(!product.isActive());
        productRepository.save(product);
        return toResponse(product, resolveAvailableQuantity(product.getId()));
    }

    private void validateCatalogQuery(
            List<Long> categoryIds,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            int page,
            int size) {
        if (page < 0) {
            throw new InvalidCatalogQueryException("Page index must not be negative");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidCatalogQueryException("Page size must be between 1 and 50");
        }
        if (minPrice != null && minPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new InvalidCatalogQueryException("Minimum price must not be negative");
        }
        if (maxPrice != null && maxPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new InvalidCatalogQueryException("Maximum price must not be negative");
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new InvalidCatalogQueryException("Minimum price cannot be greater than maximum price");
        }
        if (categoryIds != null) {
            for (Long id : categoryIds) {
                if (id == null || id <= 0) {
                    throw new InvalidCatalogQueryException("Category IDs must be positive");
                }
            }
        }
    }

    private Page<ProductResponse> mapPageWithStock(Page<Product> page) {
        if (page.isEmpty()) {
            return page.map(product -> toResponse(product, 0));
        }

        List<Long> productIds = page.getContent().stream()
                .map(Product::getId)
                .toList();

        Map<Long, Integer> stockByProductId = inventoryRepository.findByProductIdIn(productIds).stream()
                .collect(Collectors.toMap(
                        inventory -> inventory.getProduct().getId(),
                        Inventory::getAvailableQuantity,
                        (existing, replacement) -> replacement
                ));

        return page.map(product -> toResponse(product, stockByProductId.getOrDefault(product.getId(), 0)));
    }

    private int resolveAvailableQuantity(Long productId) {
        return inventoryRepository.findByProductId(productId)
                .map(Inventory::getAvailableQuantity)
                .orElse(0);
    }

    private ProductResponse toResponse(Product product, int availableQuantity) {
        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getDescription(),
                product.getPrice(),
                product.getCurrency(),
                product.getImageUrl(),
                product.getCategory().getName(),
                product.isActive(),
                availableQuantity);
    }
}
