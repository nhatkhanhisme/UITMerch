package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

/**
 * Thrown when user lacks permission to access resource.
 * Returns HTTP 403 Forbidden.
 */
public class ForbiddenException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;
    
    public ForbiddenException(String message) {
        super(message, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
    }
    
    public ForbiddenException(String message, String errorCode) {
        super(message, HttpStatus.FORBIDDEN, errorCode);
    }
}
