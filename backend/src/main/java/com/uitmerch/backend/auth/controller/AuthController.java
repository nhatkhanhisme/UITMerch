package com.uitmerch.backend.auth.controller;
import com.uitmerch.backend.common.constant.AppConstants;

import com.uitmerch.backend.auth.dto.*;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.model.ApiResponse;
import com.uitmerch.backend.auth.service.AuthService;
import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.common.util.IpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "Registration, email verification, and login")
public class AuthController {

    private final AuthService authService;
    private final com.uitmerch.backend.auth.service.AuthCookieService cookies;
    private final RateLimiterService rateLimiterService;
    private final IpUtil ipUtil;

    private static final int LOGIN_MAX_ATTEMPTS    = 10;
    private static final Duration LOGIN_WINDOW     = Duration.ofMinutes(15);
    private static final int REGISTER_MAX_ATTEMPTS = 5;
    private static final Duration REGISTER_WINDOW  = Duration.ofHours(1);

    @PostMapping("/register")
    @Operation(summary = "Register customer account")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Registration successful — OTP sent to email"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Email already registered"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<ApiResponse<Void>> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("register:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many registration attempts. Please try again later.");
        }
        authService.register(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success("Registration successful. Please check your email for the OTP.", null));
    }

    @PostMapping("/register/organizer")
    @Operation(summary = "Register organizer account")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Organizer registration successful — OTP sent to email"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Email already registered"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<ApiResponse<Void>> registerOrganizer(
            @Valid @RequestBody RegisterOrganizerRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("register:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many registration attempts. Please try again later.");
        }
        authService.registerOrganizer(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success("Organizer registration successful. Please check your email for the OTP.", null));
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Verify email with OTP")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Email verified successfully"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed or OTP is invalid/expired"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "User not found"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<ApiResponse<Void>> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request, HttpServletRequest httpRequest
    ) {
        limitOtpSubmission(request.email(), httpRequest);
        authService.verifyEmail(request);
        return ResponseEntity.ok(ApiResponse.success("Email verified successfully.", null));
    }

    @GetMapping("/csrf")
    public ResponseEntity<ApiResponse<java.util.Map<String,String>>> csrf(HttpServletRequest request, jakarta.servlet.http.HttpServletResponse response) {
        return ResponseEntity.ok(ApiResponse.success("Request verification ready.", java.util.Map.of("csrfToken",cookies.issueCsrf(request,response))));
    }

    @PostMapping("/login")
    @Operation(summary = "Login and receive an access token with an HttpOnly refresh cookie")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Login successful — JWT tokens returned"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Invalid email or password"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Email not yet verified"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<ApiResponse<AuthResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest, jakarta.servlet.http.HttpServletResponse httpResponse
    ) {
        cookies.csrf(httpRequest);
        if (!rateLimiterService.isAllowed("login:" + ipUtil.extractClientIp(httpRequest), LOGIN_MAX_ATTEMPTS, LOGIN_WINDOW)) {
            throw new ValidationException("Too many login attempts. Please try again in 15 minutes.");
        }
        AuthResponse response = authService.login(request);
        httpRequest.setAttribute(AppConstants.RequestAttr.USER_ID,response.userId().toString());
        cookies.write(httpResponse,response.refreshToken());
        return ResponseEntity.ok(ApiResponse.success("Login successful.", response));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh access token", description = "Rotate the HttpOnly refresh cookie and return a new access token. Requires CSRF verification.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Tokens refreshed successfully"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed — refresh token missing"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Refresh token is invalid or expired"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(
            HttpServletRequest request, jakarta.servlet.http.HttpServletResponse httpResponse
    ) {
        cookies.csrf(request);
        AuthResponse response = authService.refreshToken(cookies.refresh(request));
        request.setAttribute(AppConstants.RequestAttr.USER_ID,response.userId().toString());
        cookies.write(httpResponse,response.refreshToken());
        return ResponseEntity.ok(ApiResponse.success("Tokens refreshed successfully.", response));
    }

    @PostMapping("/resend-otp")
    @Operation(summary = "Resend email verification OTP", description = "Issues a new OTP if the account is unverified and active. Always returns 200 to prevent enumeration.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "If the account is pending verification, a new OTP has been sent"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public ResponseEntity<ApiResponse<Void>> resendOtp(
            @Valid @RequestBody ResendOtpRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("resend-otp:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many OTP requests. Please try again later.");
        }
        authService.resendOtp(request.email());
        return ResponseEntity.ok(ApiResponse.success("If your account is pending verification, a new code has been sent.", null));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password-reset OTP", description = "Sends a reset OTP to the email if the account exists and is active. Always returns 200 to prevent user enumeration.")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "If the account exists, an OTP has been sent"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("pwd-reset:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many password-reset attempts. Please try again later.");
        }
        authService.forgotPassword(request.email());
        return ResponseEntity.ok(ApiResponse.success("If the account exists, a reset code has been sent.", null));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset password using OTP")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Password reset successfully"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid or expired OTP, or weak password")
    })
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request, HttpServletRequest httpRequest
    ) {
        limitOtpSubmission(request.email(), httpRequest);
        authService.resetPassword(request);
        return ResponseEntity.ok(ApiResponse.success("Password reset successfully. You can now log in.", null));
    }

    private void limitOtpSubmission(String email, HttpServletRequest request) {
        String account = email.trim().toLowerCase(java.util.Locale.ROOT);
        if (!rateLimiterService.isAllowed("otp-submit:account:" + account, 10, LOGIN_WINDOW)
            || !rateLimiterService.isAllowed("otp-submit:ip:" + ipUtil.extractClientIp(request), 30, LOGIN_WINDOW)) {
            throw new com.uitmerch.backend.common.exception.RateLimitException("Too many OTP attempts. Please try again later.", 900);
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout and revoke the current cookie session")
    @ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Logged out successfully"),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Missing or invalid token")
    })
    public ResponseEntity<ApiResponse<Void>> logout(HttpServletRequest request, jakarta.servlet.http.HttpServletResponse response) {
        cookies.csrf(request);
        cookies.logout(request,response);
        return ResponseEntity.ok(ApiResponse.success("Logged out successfully.", null));
    }
}
