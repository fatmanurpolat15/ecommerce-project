package com.fatmanur.ecommerce.cart.dto;

import java.math.BigDecimal;
import java.util.Map;

public record CartResponse(
        Map<Long, CartItemResponse> items,
        BigDecimal subtotal,
        BigDecimal totalPrice,
        String currency,
        int totalItemCount
) {}
