package com.uitmerch.backend.common.exception;

import com.uitmerch.backend.common.dto.BaseResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<BaseResponse<Void>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(BaseResponse.error("Access denied"));
    }

    @ExceptionHandler({TypeMismatchException.class,
        HttpMessageNotReadableException.class})
    public ResponseEntity<BaseResponse<Void>> handleMalformedRequest(Exception ex) {
        return ResponseEntity.badRequest().body(BaseResponse.error("Invalid request format."));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<BaseResponse<Map<String, String>>> handleValidation(
        MethodArgumentNotValidException ex,
        WebRequest request
    ) {
        log.warn("Request validation failed for {} field(s)", ex.getBindingResult().getErrorCount());

        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
            .forEach(e -> fieldErrors.putIfAbsent(e.getField(), e.getDefaultMessage()));

        return ResponseEntity
            .badRequest()
            .body(BaseResponse.error("Validation failed", fieldErrors));
    }

    @ExceptionHandler(UnverifiedEmailException.class)
    public ResponseEntity<BaseResponse<Map<String, UUID>>> handleUnverifiedEmail(UnverifiedEmailException ex) {
        log.warn("Application exception [{}]: {}", ex.getErrorCode(), ex.getMessage());
        Map<String, UUID> data = ex.getRegistrationId() == null ? null : Map.of("registrationId", ex.getRegistrationId());
        return ResponseEntity.status(ex.getHttpStatus()).body(BaseResponse.error(ex.getMessage(), data));
    }

    @ExceptionHandler(AppException.class)
    public ResponseEntity<BaseResponse<Void>> handleAppException(
        AppException ex,
        WebRequest request
    ) {
        log.warn("Application exception [{}]: {}", ex.getErrorCode(), ex.getMessage());
        var response = ResponseEntity.status(ex.getHttpStatus());
        if (ex instanceof RateLimitException rateLimit) {
            response.header("Retry-After", Long.toString(rateLimit.getRetryAfterSeconds()));
        }
        return response.body(BaseResponse.error(ex.getMessage()));
    }

    /**
     * A concurrent writer won: the row this request loaded was changed (its {@code @Version} moved) before the
     * request could save. Not a server fault and not retryable as-is: the client must reload and decide again.
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<BaseResponse<Void>> handleOptimisticLock(
        OptimisticLockingFailureException ex,
        WebRequest request
    ) {
        log.warn("Optimistic lock conflict: {}", ex.getMessage());
        return ResponseEntity
            .status(HttpStatus.CONFLICT)
            .body(BaseResponse.error("The record was changed by someone else. Please reload and try again."));
    }

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<BaseResponse<Void>> handleNoHandlerFound(
        NoHandlerFoundException ex,
        WebRequest request
    ) {
        log.warn("Endpoint not found: {} {}", ex.getHttpMethod(), ex.getRequestURL());
        return ResponseEntity
            .status(HttpStatus.NOT_FOUND)
            .body(BaseResponse.error("Endpoint not found: " + ex.getRequestURL()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<BaseResponse<Void>> handleNoResourceFound(
        NoResourceFoundException ex,
        WebRequest request
    ) {
        log.warn("Endpoint not found: {} {}", ex.getHttpMethod(), ex.getResourcePath());
        return ResponseEntity
            .status(HttpStatus.NOT_FOUND)
            .body(BaseResponse.error("Endpoint not found: " + ex.getResourcePath()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<BaseResponse<Void>> handleGenericException(
        Exception ex,
        WebRequest request
    ) {
        log.error("Unhandled exception: {}", ex.getMessage(), ex);
        return ResponseEntity
            .status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(BaseResponse.error("An unexpected error occurred"));
    }
}
