package com.uitmerch.backend.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Email verification using OTP")
public record VerifyEmailRequest(
    @NotBlank(message = "Email is required")
    @Email(message = "Email must be valid")
    @Schema(example = "student@uit.edu.vn")
    String email,

    @NotBlank(message = "OTP code is required")
    @Schema(example = "482910", description = "6-digit OTP sent to registered email")
    String otpCode,

    @Schema(description = "Id returned by registration or by the 403 of login; required once legacy verification is switched off")
    java.util.UUID registrationId
) {}
