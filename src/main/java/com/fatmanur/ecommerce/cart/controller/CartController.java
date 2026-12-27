package com.fatmanur.ecommerce.cart.controller;

import com.fatmanur.ecommerce.cart.dto.AddToCartRequest;
import com.fatmanur.ecommerce.cart.dto.CartResponse;
import com.fatmanur.ecommerce.cart.service.CartService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("${api.base-uri}/cart")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;

    @GetMapping
    public ResponseEntity<CartResponse> getCart(@AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(cartService.getCart(user.getUsername()));
    }

    @PostMapping("/items")
    public ResponseEntity<Void> addItem(@AuthenticationPrincipal UserDetails user,
                                        @Valid @RequestBody AddToCartRequest request) {
        cartService.addItem(user.getUsername(), request);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/items/{productId}")
    public ResponseEntity<Void> updateQuantity(@AuthenticationPrincipal UserDetails user,
                                               @PathVariable Long productId,
                                               @RequestParam int quantity) {
        cartService.updateQuantity(user.getUsername(), productId, quantity);
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/items/{productId}")
    public ResponseEntity<Void> removeItem(@AuthenticationPrincipal UserDetails user,
                                           @PathVariable Long productId) {
        cartService.removeItem(user.getUsername(), productId);
        return ResponseEntity.noContent().build();
    }
}
