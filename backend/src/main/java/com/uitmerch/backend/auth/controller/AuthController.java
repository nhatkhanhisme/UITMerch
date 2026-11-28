package com.uitmerch.backend.auth.controller;

import com.uitmerch.backend.auth.service.AuthCookieService;
import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.auth.dto.*;
import com.uitmerch.backend.common.exception.RateLimitException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.auth.service.AuthService;
import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.common.util.IpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Auth", description = "Registration, email verification, and login")
public class AuthController {

    private final AuthService authService;
    private final AuthCookieService cookies;
    private final RateLimiterService rateLimiterService;
    private final IpUtil ipUtil;

    private static final int LOGIN_MAX_ATTEMPTS    = 10;
    private static final Duration LOGIN_WINDOW     = Duration.ofMinutes(15);
    private static final int REGISTER_MAX_ATTEMPTS = 5;
    private static final Duration REGISTER_WINDOW  = Duration.ofHours(1);

    @PostMapping("/register")
    @Operation(summary = "Register customer account")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Registration successful — OTP sent to email"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "409", description = "Email already registered"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Void>> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("register:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many registration attempts. Please try again later.");
        }
        authService.register(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(com.uitmerch.backend.common.model.ApiResponse.success("Registration successful. Please check your email for the OTP.", null));
    }

    @PostMapping("/register/organizer")
    @Operation(summary = "Register organizer account")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Organizer registration successful — OTP sent to email"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "409", description = "Email already registered"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Void>> registerOrganizer(
            @Valid @RequestBody RegisterOrganizerRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("register:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many registration attempts. Please try again later.");
        }
        authService.registerOrganizer(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(com.uitmerch.backend.common.model.ApiResponse.success("Organizer registration successful. Please check your email for the OTP.", null));
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Verify email with OTP")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Email verified successfully"),
        @ApiResponse(responseCode = "400", description = "Validation failed or OTP is invalid/expired"),
        @ApiResponse(responseCode = "404", description = "User not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Void>> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request, HttpServletRequest httpRequest
    ) {
        limitOtpSubmission(request.email(), httpRequest);
        authService.verifyEmail(request);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Email verified successfully.", null));
    }

    @GetMapping("/csrf")
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Map<String,String>>> csrf(HttpServletRequest request, HttpServletResponse response) {
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Request verification ready.", Map.of("csrfToken",cookies.issueCsrf(request,response))));
    }

    @PostMapping("/login")
    @Operation(summary = "Login and receive an access token with an HttpOnly refresh cookie")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Login successful — JWT tokens returned"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "401", description = "Invalid email or password"),
        @ApiResponse(responseCode = "403", description = "Email not yet verified"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<AuthResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest, HttpServletResponse httpResponse
    ) {
        cookies.csrf(httpRequest);
        if (!rateLimiterService.isAllowed("login:" + ipUtil.extractClientIp(httpRequest), LOGIN_MAX_ATTEMPTS, LOGIN_WINDOW)) {
            throw new ValidationException("Too many login attempts. Please try again in 15 minutes.");
        }
        AuthResponse response = authService.login(request);
        httpRequest.setAttribute(AppConstants.RequestAttr.USER_ID,response.userId().toString());
        cookies.write(httpResponse,response.refreshToken());
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Login successful.", response));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh access token", description = "Rotate the HttpOnly refresh cookie and return a new access token. Requires CSRF verification.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Tokens refreshed successfully"),
        @ApiResponse(responseCode = "400", description = "Validation failed — refresh token missing"),
        @ApiResponse(responseCode = "401", description = "Refresh token is invalid or expired"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<AuthResponse>> refresh(
            HttpServletRequest request, HttpServletResponse httpResponse
    ) {
        cookies.csrf(request);
        AuthResponse response = authService.refreshToken(cookies.refresh(request));
        request.setAttribute(AppConstants.RequestAttr.USER_ID,response.userId().toString());
        cookies.write(httpResponse,response.refreshToken());
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Tokens refreshed successfully.", response));
    }

    @PostMapping("/resend-otp")
    @Operation(summary = "Resend email verification OTP", description = "Issues a new OTP if the account is unverified and active. Always returns 200 to prevent enumeration.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "If the account is pending verification, a new OTP has been sent"),
        @ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Void>> resendOtp(
            @Valid @RequestBody ResendOtpRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("resend-otp:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many OTP requests. Please try again later.");
        }
        authService.resendOtp(request.email());
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("If your account is pending verification, a new code has been sent.", null));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password-reset OTP", description = "Sends a reset OTP to the email if the account exists and is active. Always returns 200 to prevent user enumeration.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "If the account exists, an OTP has been sent"),
        @ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        if (!rateLimiterService.isAllowed("pwd-reset:" + ipUtil.extractClientIp(httpRequest), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException("Too many password-reset attempts. Please try again later.");
        }
        authService.forgotPassword(request.email());
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("If the account exists, a reset code has been sent.", null));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset password using OTP")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Password reset successfully"),
        @ApiResponse(responseCode = "400", description = "Invalid or expired OTP, or weak password")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request, HttpServletRequest httpRequest
    ) {
        limitOtpSubmission(request.email(), httpRequest);
        authService.resetPassword(request);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Password reset successfully. You can now log in.", null));
    }

    private void limitOtpSubmission(String email, HttpServletRequest request) {
        String account = email.trim().toLowerCase(Locale.ROOT);
        if (!rateLimiterService.isAllowed("otp-submit:account:" + account, 10, LOGIN_WINDOW)
            || !rateLimiterService.isAllowed("otp-submit:ip:" + ipUtil.extractClientIp(request), 30, LOGIN_WINDOW)) {
            throw new RateLimitException("Too many OTP attempts. Please try again later.", 900);
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout and revoke the current cookie session")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Logged out successfully"),
        @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    })
    public ResponseEntity<com.uitmerch.backend.common.model.ApiResponse<Void>> logout(HttpServletRequest request, HttpServletResponse response) {
        cookies.csrf(request);
        cookies.logout(request,response);
        return ResponseEntity.ok(com.uitmerch.backend.common.model.ApiResponse.success("Logged out successfully.", null));
    }
}
