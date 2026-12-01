package com.uitmerch.backend.common.security;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.common.enums.UserRole;

import java.util.UUID;

/**
 * Thin cache DTO for the security hot path — contains only the fields
 * JwtAuthenticationFilter and AuthSessionService need per request.
 * Excludes passwordHash and JPA-managed state intentionally.
 */
public record UserSecurityContext(
        UUID id,
        String email,
        UserRole role,
        boolean active,
        boolean verified,
        long authVersion
) {
    public static UserSecurityContext from(User user) {
        return new UserSecurityContext(
                user.getId(),
                user.getEmail(),
                user.getRole(),
                user.isActive(),
                user.isVerified(),
                user.getAuthVersion()
        );
    }
}
