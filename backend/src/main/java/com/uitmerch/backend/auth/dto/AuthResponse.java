package com.uitmerch.backend.auth.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.uitmerch.backend.common.enums.UserRole;

import java.util.UUID;

public record AuthResponse(
    String token,
    String tokenType,
    @JsonIgnore String refreshToken,
    UUID userId,
    String email,
    String fullName,
    UserRole role,
    boolean isVerified
) {
    @Override
    public String toString() {
        return "AuthResponse[userId=" + userId + ", email=" + email
            + ", role=" + role + ", isVerified=" + isVerified
            + ", token=[REDACTED], refreshToken=[REDACTED]]";
    }
}
