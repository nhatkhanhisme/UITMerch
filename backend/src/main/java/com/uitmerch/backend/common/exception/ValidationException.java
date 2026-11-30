package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

/**
 * Thrown when business logic validation fails.
 * Returns HTTP 400.
 */
public class ValidationException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;
    
    public ValidationException(String message) {
        super(message, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
    }
    
    public ValidationException(String message, String errorCode) {
        super(message, HttpStatus.BAD_REQUEST, errorCode);
    }
}
