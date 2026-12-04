package com.fatmanur.ecommerce.stock.service;

import com.fatmanur.ecommerce.product.entity.Product;
import com.fatmanur.ecommerce.product.repository.ProductRepository;
import com.fatmanur.ecommerce.stock.dto.StockResponse;
import com.fatmanur.ecommerce.stock.entity.Inventory;
import com.fatmanur.ecommerce.stock.exception.StockNotFoundException;
import com.fatmanur.ecommerce.stock.repository.InventoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private StockService stockService;

    @Test
    @DisplayName("getByProductId returns StockResponse when Inventory row exists")
    void getByProductId_inventoryExists_returnsStockResponse() {
        Product product = Product.builder()
                .id(10L)
                .name("Laptop")
                .price(new BigDecimal("25000.00"))
                .active(true)
                .deleted(false)
                .build();

        Inventory inventory = Inventory.builder()
                .id(55L)
                .product(product)
                .availableQuantity(12)
                .reservedQuantity(3)
                .build();

        when(inventoryRepository.findByProductId(10L)).thenReturn(Optional.of(inventory));

        StockResponse response = stockService.getByProductId(10L);

        assertEquals(new StockResponse(55L, 10L, 12, 3), response);
        verifyNoInteractions(productRepository);
    }

    @Test
    @DisplayName("getByProductId returns StockResponse(null, productId, 0, 0) when Inventory absent and product exists")
    void getByProductId_inventoryAbsentAndProductExists_returnsZeroStockFallback() {
        when(inventoryRepository.findByProductId(20L)).thenReturn(Optional.empty());
        when(productRepository.existsByIdAndDeletedFalse(20L)).thenReturn(true);

        StockResponse response = stockService.getByProductId(20L);

        assertEquals(new StockResponse(null, 20L, 0, 0), response);
        verify(productRepository).existsByIdAndDeletedFalse(20L);
    }

    @Test
    @DisplayName("getByProductId throws StockNotFoundException when Inventory absent and product missing or deleted")
    void getByProductId_inventoryAbsentAndProductMissingOrDeleted_throwsStockNotFoundException() {
        when(inventoryRepository.findByProductId(999L)).thenReturn(Optional.empty());
        when(productRepository.existsByIdAndDeletedFalse(999L)).thenReturn(false);

        assertThrows(StockNotFoundException.class, () -> stockService.getByProductId(999L));
        verify(productRepository).existsByIdAndDeletedFalse(999L);
    }
}
