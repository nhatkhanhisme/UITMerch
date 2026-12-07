package com.uitmerch.backend.common.exception;

import org.springframework.http.HttpStatus;
import java.io.Serial;

public class UnverifiedEmailException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final java.util.UUID registrationId;

    public UnverifiedEmailException(String message) {
        this(message, null);
    }

    /** {@code registrationId}: lets the client open the verification form; only set after the password was correct. */
    public UnverifiedEmailException(String message, java.util.UUID registrationId) {
        super(message, HttpStatus.FORBIDDEN, "AUTH_005");
        this.registrationId = registrationId;
    }

    public java.util.UUID getRegistrationId() { return registrationId; }
}
