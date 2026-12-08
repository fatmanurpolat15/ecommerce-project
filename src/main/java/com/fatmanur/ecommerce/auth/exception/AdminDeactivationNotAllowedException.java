package com.fatmanur.ecommerce.auth.exception;

public class AdminDeactivationNotAllowedException extends RuntimeException {
    public AdminDeactivationNotAllowedException(String message) {
        super(message);
    }
}
