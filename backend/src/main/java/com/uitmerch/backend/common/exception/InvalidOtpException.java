package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

public class InvalidOtpException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidOtpException(String message) {
        super(message, HttpStatus.BAD_REQUEST, "AUTH_004");
    }
}
