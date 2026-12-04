package com.fatmanur.ecommerce.cart.dto;

import java.math.BigDecimal;

public record CartItem(
        Long productId,
        String name,
        BigDecimal price,
        int quantity
) {}
