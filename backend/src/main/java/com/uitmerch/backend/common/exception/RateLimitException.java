package com.uitmerch.backend.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class RateLimitException extends AppException {

    @java.io.Serial
    private static final long serialVersionUID = 1L;
    private final long retryAfterSeconds;
    public RateLimitException(String message, long retryAfterSeconds) {
        super(message, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED");
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
