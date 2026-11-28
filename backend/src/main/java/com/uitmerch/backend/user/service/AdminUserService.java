package com.uitmerch.backend.user.service;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.model.UserRole;
import com.uitmerch.backend.user.dto.UserSummaryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserRepository userRepository;

    public Page<UserSummaryResponse> listUsers(String roleFilter, Pageable pageable) {
        if (roleFilter != null) {
            UserRole role;
            try {
                role = UserRole.valueOf(roleFilter.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new ValidationException("Invalid role filter: " + roleFilter);
            }
            return userRepository.findByRole(role, pageable).map(UserSummaryResponse::from);
        }
        return userRepository.findAll(pageable).map(UserSummaryResponse::from);
    }

    @Transactional
    public UserSummaryResponse updateUserRole(UUID userId, UserRole newRole) {
        User user = userRepository.findLockedById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId.toString()));
        if (user.getRole() != newRole)
            user.setAuthVersion(user.getAuthVersion() + 1);
        user.setRole(newRole);
        return UserSummaryResponse.from(userRepository.save(user));
    }

    @Transactional
    public UserSummaryResponse setUserActive(UUID userId, boolean active) {
        User user = userRepository.findLockedById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId.toString()));
        if (user.isActive() != active)
            user.setAuthVersion(user.getAuthVersion() + 1);
        user.setActive(active);
        log.info("User {} {} by admin", userId, active ? "activated" : "deactivated");
        return UserSummaryResponse.from(userRepository.save(user));
    }
}
