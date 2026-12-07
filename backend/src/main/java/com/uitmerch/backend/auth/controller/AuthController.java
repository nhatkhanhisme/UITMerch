package com.uitmerch.backend.auth.controller;

import com.uitmerch.backend.auth.service.AuthCookieService;
import com.uitmerch.backend.common.enums.UserRole;
import io.micrometer.core.instrument.MeterRegistry;
import com.uitmerch.backend.common.constant.AppConstants;
import com.uitmerch.backend.auth.dto.*;
import com.uitmerch.backend.common.dto.BaseResponse;
import com.uitmerch.backend.common.exception.RateLimitException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.auth.service.AuthService;
import com.uitmerch.backend.common.service.RateLimiterService;
import com.uitmerch.backend.common.util.IpUtil;
import com.uitmerch.backend.common.util.EmailNormalizer;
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
    private final MeterRegistry metrics;

    private static final int LOGIN_MAX_ATTEMPTS    = 10;
    private static final Duration LOGIN_WINDOW     = Duration.ofMinutes(15);
    private static final int REGISTER_MAX_ATTEMPTS = 5;
    private static final Duration REGISTER_WINDOW  = Duration.ofHours(1);

    static final String REGISTERED = "If this email can be used, a verification code has been sent.";

    @PostMapping("/register")
    @Operation(summary = "Register an account",
        description = "Always answers 202 with the same message and shape, whether the email is new, pending verification or already verified. "
            + "Keep the returned registrationId and send it with verify-email and resend-otp. A pending registration of the same email is overwritten.")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Accepted; a code is sent when the email can be used"),
        @ApiResponse(responseCode = "400", description = "Validation failed or too many attempts"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<RegistrationResponse>> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        limitPerIpAndEmail("register", request.email(), httpRequest, "Too many registration attempts. Please try again later.");
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(BaseResponse.success(REGISTERED, authService.register(request, UserRole.CUSTOMER)));
    }

    /** @deprecated same as {@code /register} but creates an ORGANIZER; the organizer role goes away in P4. */
    @Deprecated
    @PostMapping("/register/organizer")
    @Operation(summary = "Register an organizer account (deprecated)", deprecated = true,
        description = "Same contract as /register; the account gets the ORGANIZER role. Sends a Deprecation header.")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Accepted; a code is sent when the email can be used"),
        @ApiResponse(responseCode = "400", description = "Validation failed or too many attempts"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<RegistrationResponse>> registerOrganizer(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        limitPerIpAndEmail("register", request.email(), httpRequest, "Too many registration attempts. Please try again later.");
        metrics.counter("uitmerch.deprecated.endpoint", "endpoint", "POST /auth/register/organizer").increment();
        return ResponseEntity.status(HttpStatus.ACCEPTED).header("Deprecation", "true")
                .body(BaseResponse.success(REGISTERED, authService.register(request, UserRole.ORGANIZER)));
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Verify email with OTP")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Email verified successfully"),
        @ApiResponse(responseCode = "400", description = "Validation failed or OTP is invalid/expired"),
        @ApiResponse(responseCode = "404", description = "User not found"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<Void>> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request, HttpServletRequest httpRequest
    ) {
        limitOtpSubmission(request.email(), httpRequest);
        authService.verifyEmail(request);
        return ResponseEntity.ok(BaseResponse.success("Email verified successfully.", null));
    }

    @GetMapping("/csrf")
    public ResponseEntity<BaseResponse<Map<String,String>>> csrf(HttpServletRequest request, HttpServletResponse response) {
        return ResponseEntity.ok(BaseResponse.success("Request verification ready.", Map.of("csrfToken",cookies.issueCsrf(request,response))));
    }

    @PostMapping("/login")
    @Operation(summary = "Login and receive an access token with an HttpOnly refresh cookie")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Login successful — JWT tokens returned"),
        @ApiResponse(responseCode = "400", description = "Validation failed — see data for field errors"),
        @ApiResponse(responseCode = "401", description = "Invalid email or password"),
        @ApiResponse(responseCode = "403", description = "Email not yet verified; data.registrationId (only for the right password) opens the verification form"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<AuthResponse>> login(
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
        return ResponseEntity.ok(BaseResponse.success("Login successful.", response));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh access token", description = "Rotate the HttpOnly refresh cookie and return a new access token. Requires CSRF verification.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Tokens refreshed successfully"),
        @ApiResponse(responseCode = "400", description = "Validation failed — refresh token missing"),
        @ApiResponse(responseCode = "401", description = "Refresh token is invalid or expired"),
        @ApiResponse(responseCode = "500", description = "Unexpected server error")
    })
    public ResponseEntity<BaseResponse<AuthResponse>> refresh(
            HttpServletRequest request, HttpServletResponse httpResponse
    ) {
        cookies.csrf(request);
        AuthResponse response = authService.refreshToken(cookies.refresh(request));
        request.setAttribute(AppConstants.RequestAttr.USER_ID,response.userId().toString());
        cookies.write(httpResponse,response.refreshToken());
        return ResponseEntity.ok(BaseResponse.success("Tokens refreshed successfully.", response));
    }

    @PostMapping("/resend-otp")
    @Operation(summary = "Resend email verification OTP", description = "Issues a new OTP if the account is unverified and active. Always returns 200 to prevent enumeration.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "If the account is pending verification, a new OTP has been sent"),
        @ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public ResponseEntity<BaseResponse<Void>> resendOtp(
            @Valid @RequestBody ResendOtpRequest request,
            HttpServletRequest httpRequest
    ) {
        limitPerIpAndEmail("otp-resend", request.email(), httpRequest, "Too many OTP requests. Please try again later.");
        authService.resendOtp(request.email(), request.registrationId());
        return ResponseEntity.ok(BaseResponse.success("If your account is pending verification, a new code has been sent.", null));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password-reset OTP", description = "Sends a reset OTP to the email if the account exists and is active. Always returns 200 to prevent user enumeration.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "If the account exists, an OTP has been sent"),
        @ApiResponse(responseCode = "400", description = "Validation failed")
    })
    public ResponseEntity<BaseResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        limitPerIpAndEmail("forgot-password", request.email(), httpRequest, "Too many password-reset attempts. Please try again later.");
        authService.forgotPassword(request.email());
        return ResponseEntity.ok(BaseResponse.success("If the account exists, a reset code has been sent.", null));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset password using OTP")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Password reset successfully"),
        @ApiResponse(responseCode = "400", description = "Invalid or expired OTP, or weak password")
    })
    public ResponseEntity<BaseResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request, HttpServletRequest httpRequest
    ) {
        limitOtpSubmission(request.email(), httpRequest);
        authService.resetPassword(request);
        return ResponseEntity.ok(BaseResponse.success("Password reset successfully. You can now log in.", null));
    }

    /**
     * Unauthenticated flows that send mail or create accounts are limited twice: per client IP (one source
     * spraying many addresses) and per canonical email (many sources hitting one mailbox). The IP bucket is
     * checked first so a blocked source cannot also burn a victim's per-email allowance.
     */
    private void limitPerIpAndEmail(String action, String email, HttpServletRequest request, String message) {
        if (!rateLimiterService.isAllowed(action + ":ip:" + ipUtil.extractClientIp(request), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)
                || !rateLimiterService.isAllowed(action + ":email:" + EmailNormalizer.rateLimitKey(email), REGISTER_MAX_ATTEMPTS, REGISTER_WINDOW)) {
            throw new ValidationException(message);
        }
    }

    private void limitOtpSubmission(String email, HttpServletRequest request) {
        String account = EmailNormalizer.rateLimitKey(email);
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
    public ResponseEntity<BaseResponse<Void>> logout(HttpServletRequest request, HttpServletResponse response) {
        cookies.csrf(request);
        cookies.logout(request,response);
        return ResponseEntity.ok(BaseResponse.success("Logged out successfully.", null));
    }
}
