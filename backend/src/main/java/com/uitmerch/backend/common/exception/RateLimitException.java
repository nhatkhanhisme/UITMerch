package com.uitmerch.backend.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;
import java.io.Serial;

@Getter
public class RateLimitException extends AppException {

    @Serial
    private static final long serialVersionUID = 1L;
    private final long retryAfterSeconds;
    public RateLimitException(String message, long retryAfterSeconds) {
        super(message, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED");
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
