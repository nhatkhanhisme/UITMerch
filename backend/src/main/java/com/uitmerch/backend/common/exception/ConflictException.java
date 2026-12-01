package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

/**
 * Thrown when a resource already exists (e.g., duplicate email).
 * Returns HTTP 409 Conflict.
 */
public class ConflictException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;
    
    public ConflictException(String message) {
        super(message, HttpStatus.CONFLICT, "CONFLICT");
    }
    
    public ConflictException(String message, String errorCode) {
        super(message, HttpStatus.CONFLICT, errorCode);
    }
}
