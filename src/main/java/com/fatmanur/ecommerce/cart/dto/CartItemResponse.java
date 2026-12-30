package com.fatmanur.ecommerce.cart.dto;

import java.math.BigDecimal;

public record CartItemResponse(
        Long productId,
        String name,
        BigDecimal price,
        int quantity,
        BigDecimal lineTotal,
        String imageUrl,
        String categoryName,
        String currency,
        int availableQuantity,
        boolean active
) {}
