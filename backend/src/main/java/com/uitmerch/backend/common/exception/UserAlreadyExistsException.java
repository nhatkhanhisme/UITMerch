package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;

public class UserAlreadyExistsException extends AppException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    public UserAlreadyExistsException(String message) {
        super(message, HttpStatus.CONFLICT, "AUTH_001");
    }
}
