package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

/**
 * Thrown when authentication fails (invalid credentials).
 * Returns HTTP 401 Unauthorized.
 */
public class AuthenticationException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;
    
    public AuthenticationException(String message) {
        super(message, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_FAILED");
    }
    
    public AuthenticationException(String message, String errorCode) {
        super(message, HttpStatus.UNAUTHORIZED, errorCode);
    }
}
