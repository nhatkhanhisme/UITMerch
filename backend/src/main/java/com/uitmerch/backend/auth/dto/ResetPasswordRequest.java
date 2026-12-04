package com.uitmerch.backend.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import com.uitmerch.backend.common.validation.StrongPassword;

public record ResetPasswordRequest(
    @NotBlank(message = "Email is required")
    @Email(message = "Email must be valid")
    String email,

    @NotBlank(message = "OTP code is required")
    String otpCode,

    @NotBlank(message = "New password is required")
    @StrongPassword
    String newPassword
) {}
