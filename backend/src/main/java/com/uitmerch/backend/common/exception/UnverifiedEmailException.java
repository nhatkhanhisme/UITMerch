package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

public class UnverifiedEmailException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public UnverifiedEmailException(String message) {
        super(message, HttpStatus.FORBIDDEN, "AUTH_005");
    }
}
