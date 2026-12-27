package com.fatmanur.ecommerce.user.controller;

import com.fatmanur.ecommerce.user.dto.AddressRequest;
import com.fatmanur.ecommerce.user.dto.AddressResponse;
import com.fatmanur.ecommerce.user.service.AddressService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("${api.base-uri}/addresses")
@PreAuthorize("hasRole('CUSTOMER')")
@RequiredArgsConstructor
public class AddressController {

    private final AddressService addressService;

    @PostMapping
    public ResponseEntity<AddressResponse> addAddress(@AuthenticationPrincipal UserDetails user,
                                                      @Valid @RequestBody AddressRequest request) {
        return ResponseEntity.ok(addressService.addAddress(user.getUsername(), request));
    }

    @GetMapping
    public ResponseEntity<List<AddressResponse>> getAddresses(@AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(addressService.getAddresses(user.getUsername()));
    }

    @GetMapping("/{addressId}")
    public ResponseEntity<AddressResponse> getAddress(@AuthenticationPrincipal UserDetails user,
                                                      @PathVariable Long addressId) {
        return ResponseEntity.ok(addressService.getAddress(user.getUsername(), addressId));
    }

    @DeleteMapping("/{addressId}")
    public ResponseEntity<Void> deleteAddress(@AuthenticationPrincipal UserDetails user,
                                              @PathVariable Long addressId) {
        addressService.deleteAddress(user.getUsername(), addressId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{addressId}/default")
    public ResponseEntity<AddressResponse> setDefault(@AuthenticationPrincipal UserDetails user,
                                                      @PathVariable Long addressId) {
        return ResponseEntity.ok(addressService.setDefault(user.getUsername(), addressId));
    }
}
