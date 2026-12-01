package com.uitmerch.backend.user.dto;

import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.URL;

public record UpdateProfileRequest(
    @Size(max = 100, message = "Full name must not exceed 100 characters")
    String fullName,

    @Size(max = 20, message = "Phone must not exceed 20 characters")
    String phone,

    @Size(max = 255, message = "Address must not exceed 255 characters")
    String address,

    @URL(message = "Avatar URL must be a valid URL")
    @Size(max = 500, message = "Avatar URL must not exceed 500 characters")
    String avatarUrl
) {}
