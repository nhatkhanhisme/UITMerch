package com.uitmerch.backend.user.dto;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.UserRole;

import java.time.LocalDateTime;
import java.util.UUID;

public record UserProfileResponse(
    UUID id,
    String email,
    String fullName,
    String phone,
    String address,
    String avatarUrl,
    UserRole role,
    LocalDateTime createdAt
) {
    public static UserProfileResponse from(User user) {
        return new UserProfileResponse(
            user.getId(), user.getEmail(), user.getFullName(), user.getPhone(),
            user.getAddress(), user.getAvatarUrl(), user.getRole(), user.getCreatedAt()
        );
    }
}
