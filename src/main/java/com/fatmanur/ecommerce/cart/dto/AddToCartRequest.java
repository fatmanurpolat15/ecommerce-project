package com.fatmanur.ecommerce.cart.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AddToCartRequest(
        @NotNull(message = "Product ID is required")
        @Positive(message = "Product ID must be positive")
        Long productId,

        @Min(value = 1, message = "Quantity must be at least 1")
        @Max(value = 10, message = "Quantity must not exceed 10")
        int quantity
) {}
