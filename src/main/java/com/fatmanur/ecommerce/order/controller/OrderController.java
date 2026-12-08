package com.fatmanur.ecommerce.order.controller;

import com.fatmanur.ecommerce.order.dto.OrderResponse;
import com.fatmanur.ecommerce.order.dto.OrderStatusUpdateRequest;
import com.fatmanur.ecommerce.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("${api.base-uri}/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping("/checkout")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<OrderResponse> checkout(@AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(orderService.checkout(user.getUsername()));
    }

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<List<OrderResponse>> getOrders(@AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(orderService.getOrders(user.getUsername()));
    }

    @GetMapping("/{orderId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<OrderResponse> getOrder(@AuthenticationPrincipal UserDetails user,
                                                   @PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.getOrder(user.getUsername(), orderId));
    }

    @PatchMapping("/{orderId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<OrderResponse> updateOrderStatus(@PathVariable Long orderId,
                                                           @Valid @RequestBody OrderStatusUpdateRequest request) {
        return ResponseEntity.ok(orderService.updateOrderStatus(orderId, request.status()));
    }

    @PatchMapping("/{orderId}/cancel")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<OrderResponse> cancelOrder(@AuthenticationPrincipal UserDetails user,
                                                     @PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.cancelOrder(user.getUsername(), orderId));
    }

    @PostMapping("/{orderId}/retry-payment")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<OrderResponse> retryPayment(@AuthenticationPrincipal UserDetails user,
                                                      @PathVariable Long orderId) {
        return ResponseEntity.ok(orderService.retryPayment(user.getUsername(), orderId));
    }
}