package com.fatmanur.ecommerce.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

public record RegisterRequest(

        @NotBlank
        @Email
        @Size(max = 255)
        String email,

        @NotBlank
        @Size(min = 6, max = 72)
        @Pattern(
                regexp = "^(?=.*\\p{Lu})(?=.*\\p{Nd})(?=.*[^\\p{L}\\p{N}\\s]).{6,72}$",
                message = "Password must be 6-72 characters and include at least one uppercase letter, one digit, and one special character"
        )
        String password,

        @NotBlank
        @Size(max = 255)
        String name

) {
    public RegisterRequest {
        email = email == null ? null : email.trim().toLowerCase(Locale.ROOT);
        name = name == null ? null : name.trim();
    }
}