package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;

public class UnverifiedEmailException extends AppException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;

    public UnverifiedEmailException(String message) {
        super(message, HttpStatus.FORBIDDEN, "AUTH_005");
    }
}
