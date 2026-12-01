package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

public class UserAlreadyExistsException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public UserAlreadyExistsException(String message) {
        super(message, HttpStatus.CONFLICT, "AUTH_001");
    }
}
