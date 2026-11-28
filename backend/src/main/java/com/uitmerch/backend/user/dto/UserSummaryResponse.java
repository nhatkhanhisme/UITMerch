package com.uitmerch.backend.user.dto;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.model.UserRole;

import java.time.LocalDateTime;
import java.util.UUID;

public record UserSummaryResponse(
        UUID id,
        String email,
        String fullName,
        String phone,
        UserRole role,
        boolean isVerified,
        boolean isActive,
        LocalDateTime createdAt) {
    public static UserSummaryResponse from(User user) {
        return new UserSummaryResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getPhone(),
                user.getRole(),
                user.isVerified(),
                user.isActive(),
                user.getCreatedAt());
    }
}
