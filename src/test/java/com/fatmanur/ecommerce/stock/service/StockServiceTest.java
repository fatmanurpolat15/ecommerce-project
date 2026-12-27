package com.fatmanur.ecommerce.stock.service;

import com.fatmanur.ecommerce.product.entity.Product;
import com.fatmanur.ecommerce.product.exception.ProductNotFoundException;
import com.fatmanur.ecommerce.product.repository.ProductRepository;
import com.fatmanur.ecommerce.stock.dto.StockRequest;
import com.fatmanur.ecommerce.stock.dto.StockResponse;
import com.fatmanur.ecommerce.stock.entity.Inventory;
import com.fatmanur.ecommerce.stock.exception.InsufficientStockException;
import com.fatmanur.ecommerce.stock.exception.StockNotFoundException;
import com.fatmanur.ecommerce.stock.repository.InventoryRepository;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private StockService stockService;

    private Product activeProduct(Long id) {
        return Product.builder()
                .id(id)
                .name("Product " + id)
                .price(new BigDecimal("250.00"))
                .active(true)
                .deleted(false)
                .build();
    }

    private Inventory inventory(Long invId, Product product, int available, int reserved) {
        return Inventory.builder()
                .id(invId)
                .product(product)
                .availableQuantity(available)
                .reservedQuantity(reserved)
                .build();
    }

    // ==================== getByProductId ====================

    @Test
    @DisplayName("getByProductId returns StockResponse when active product and Inventory row exist")
    void getByProductId_inventoryExists_returnsStockResponse() {
        Product product = activeProduct(10L);
        Inventory inv = inventory(55L, product, 12, 3);

        when(productRepository.existsByIdAndDeletedFalse(10L)).thenReturn(true);
        when(inventoryRepository.findByProductId(10L)).thenReturn(Optional.of(inv));

        StockResponse response = stockService.getByProductId(10L);

        assertEquals(new StockResponse(55L, 10L, 12, 3), response);
        verify(productRepository).existsByIdAndDeletedFalse(10L);
        verify(inventoryRepository).findByProductId(10L);
    }

    @Test
    @DisplayName("getByProductId returns StockResponse(null, productId, 0, 0) when Inventory absent and product exists")
    void getByProductId_inventoryAbsentAndProductExists_returnsZeroStockFallback() {
        when(productRepository.existsByIdAndDeletedFalse(20L)).thenReturn(true);
        when(inventoryRepository.findByProductId(20L)).thenReturn(Optional.empty());

        StockResponse response = stockService.getByProductId(20L);

        assertEquals(new StockResponse(null, 20L, 0, 0), response);
        verify(productRepository).existsByIdAndDeletedFalse(20L);
        verify(inventoryRepository).findByProductId(20L);
    }

    @Test
    @DisplayName("getByProductId throws StockNotFoundException when product is missing or soft-deleted even if Inventory exists")
    void getByProductId_softDeletedOrMissingProduct_throwsStockNotFoundException() {
        when(productRepository.existsByIdAndDeletedFalse(999L)).thenReturn(false);

        assertThrows(StockNotFoundException.class, () -> stockService.getByProductId(999L));
        verify(productRepository).existsByIdAndDeletedFalse(999L);
        verifyNoInteractions(inventoryRepository);
    }

    // ==================== adjust ====================

    @Test
    @DisplayName("adjust updates existing inventory availableQuantity for active product")
    void adjust_existingInventory_updatesAvailableQuantity() {
        Product product = activeProduct(10L);
        Inventory existing = inventory(55L, product, 5, 2);
        when(productRepository.findByIdAndDeletedFalse(10L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(10L)).thenReturn(Optional.of(existing));

        StockResponse response = stockService.adjust(10L, new StockRequest(30));

        assertEquals(new StockResponse(55L, 10L, 30, 2), response);
        assertEquals(30, existing.getAvailableQuantity());
        verify(inventoryRepository).save(existing);
    }

    @Test
    @DisplayName("adjust creates new Inventory row when product exists without inventory")
    void adjust_missingInventory_createsNewInventoryRow() {
        Product product = activeProduct(11L);
        when(productRepository.findByIdAndDeletedFalse(11L)).thenReturn(Optional.of(product));
        when(inventoryRepository.findByProductId(11L)).thenReturn(Optional.empty());

        StockResponse response = stockService.adjust(11L, new StockRequest(25));

        ArgumentCaptor<Inventory> captor = ArgumentCaptor.forClass(Inventory.class);
        verify(inventoryRepository).save(captor.capture());
        assertSame(product, captor.getValue().getProduct());
        assertEquals(25, captor.getValue().getAvailableQuantity());
        assertEquals(0, captor.getValue().getReservedQuantity());
        assertEquals(25, response.availableQuantity());
        assertEquals(11L, response.productId());
    }

    @Test
    @DisplayName("adjust throws ProductNotFoundException when product is soft-deleted or missing")
    void adjust_softDeletedProduct_throwsProductNotFoundException() {
        when(productRepository.findByIdAndDeletedFalse(77L)).thenReturn(Optional.empty());

        assertThrows(ProductNotFoundException.class, () -> stockService.adjust(77L, new StockRequest(15)));
        verify(productRepository).findByIdAndDeletedFalse(77L);
        verifyNoInteractions(inventoryRepository);
    }

    // ==================== reserveStock, consumeStock, releaseStock, reverseConsumeStock ====================

    @Test
    @DisplayName("reserveStock decrements available and increments reserved; throws on missing or insufficient stock")
    void reserveStock_happyPathAndErrors() {
        Product product = activeProduct(1L);
        Inventory inv = inventory(10L, product, 10, 2);
        when(inventoryRepository.findByProductId(1L)).thenReturn(Optional.of(inv));

        stockService.reserveStock(1L, 4);
        assertEquals(6, inv.getAvailableQuantity());
        assertEquals(6, inv.getReservedQuantity());
        verify(inventoryRepository).save(inv);

        assertThrows(InsufficientStockException.class, () -> stockService.reserveStock(1L, 7));

        when(inventoryRepository.findByProductId(99L)).thenReturn(Optional.empty());
        assertThrows(StockNotFoundException.class, () -> stockService.reserveStock(99L, 1));
    }

    @Test
    @DisplayName("consumeStock decrements reserved; skips save when reserved < quantity; throws when missing")
    void consumeStock_happyPathAndErrors() {
        Product product = activeProduct(2L);
        Inventory inv = inventory(11L, product, 5, 4);
        when(inventoryRepository.findByProductId(2L)).thenReturn(Optional.of(inv));

        stockService.consumeStock(2L, 3);
        assertEquals(1, inv.getReservedQuantity());
        verify(inventoryRepository, times(1)).save(inv);

        // Insufficient reserved logs warning and returns without saving
        stockService.consumeStock(2L, 5);
        assertEquals(1, inv.getReservedQuantity());
        verify(inventoryRepository, times(1)).save(inv);

        when(inventoryRepository.findByProductId(99L)).thenReturn(Optional.empty());
        assertThrows(StockNotFoundException.class, () -> stockService.consumeStock(99L, 1));
    }

    @Test
    @DisplayName("releaseStock moves quantity from reserved back to available; throws on insufficient or missing")
    void releaseStock_happyPathAndErrors() {
        Product product = activeProduct(3L);
        Inventory inv = inventory(12L, product, 5, 4);
        when(inventoryRepository.findByProductId(3L)).thenReturn(Optional.of(inv));

        stockService.releaseStock(3L, 3);
        assertEquals(8, inv.getAvailableQuantity());
        assertEquals(1, inv.getReservedQuantity());
        verify(inventoryRepository).save(inv);

        assertThrows(InsufficientStockException.class, () -> stockService.releaseStock(3L, 2));

        when(inventoryRepository.findByProductId(99L)).thenReturn(Optional.empty());
        assertThrows(StockNotFoundException.class, () -> stockService.releaseStock(99L, 1));
    }

    @Test
    @DisplayName("reverseConsumeStock restores availableQuantity; throws StockNotFoundException when missing")
    void reverseConsumeStock_happyPathAndMissing() {
        Product product = activeProduct(4L);
        Inventory inv = inventory(13L, product, 5, 0);
        when(inventoryRepository.findByProductId(4L)).thenReturn(Optional.of(inv));

        stockService.reverseConsumeStock(4L, 3);
        assertEquals(8, inv.getAvailableQuantity());
        verify(inventoryRepository).save(inv);

        when(inventoryRepository.findByProductId(99L)).thenReturn(Optional.empty());
        assertThrows(StockNotFoundException.class, () -> stockService.reverseConsumeStock(99L, 1));
    }

    // ==================== Dual Cache Eviction & Transactional Metadata ====================

    @Test
    @DisplayName("All stock mutation methods declare @Transactional and dual @Caching @CacheEvict for 'stocks' and 'products'")
    void mutationMethods_declareTransactionalAndDualCacheEvict() throws Exception {
        List<Method> mutationMethods = List.of(
                StockService.class.getMethod("adjust", Long.class, StockRequest.class),
                StockService.class.getMethod("reserveStock", Long.class, int.class),
                StockService.class.getMethod("consumeStock", Long.class, int.class),
                StockService.class.getMethod("releaseStock", Long.class, int.class),
                StockService.class.getMethod("reverseConsumeStock", Long.class, int.class)
        );

        for (Method method : mutationMethods) {
            assertTrue(method.isAnnotationPresent(Transactional.class),
                    method.getName() + " must be annotated with @Transactional");

            Caching caching = method.getAnnotation(Caching.class);
            assertNotNull(caching, method.getName() + " must be annotated with @Caching");

            CacheEvict[] evicts = caching.evict();
            assertEquals(2, evicts.length, method.getName() + " must evict 2 caches");

            Set<String> cacheNames = Arrays.stream(evicts)
                    .flatMap(e -> Arrays.stream(e.value()))
                    .collect(Collectors.toSet());
            assertEquals(Set.of("stocks", "products"), cacheNames,
                    method.getName() + " must evict both 'stocks' and 'products' caches");

            for (CacheEvict evict : evicts) {
                assertEquals("#productId", evict.key(),
                        method.getName() + " must evict by key '#productId'");
            }
        }
    }
}
