package com.uitmerch.backend.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import com.uitmerch.backend.common.validation.StrongPassword;

@Schema(description = "Organizer registration request")
public record RegisterOrganizerRequest(
    @NotBlank(message = "Email is required")
    @Email(message = "Email must be valid")
    @Schema(example = "club@uit.edu.vn")
    String email,

    @NotBlank(message = "Password is required")
    @StrongPassword
    @Schema(example = "Password1", description = "Min 8 chars, must include uppercase, lowercase, and digit")
    String password,

    @NotBlank(message = "Full name is required")
    @Size(max = 100, message = "Full name must not exceed 100 characters")
    @Schema(example = "Tran Thi B")
    String fullName,

    @Size(max = 20, message = "Phone number must not exceed 20 characters")
    @Schema(example = "0907654321")
    String phone,

    @Size(max = 255, message = "Address must not exceed 255 characters")
    @Schema(example = "UIT Campus, Thu Duc, TP.HCM")
    String address
) {}
