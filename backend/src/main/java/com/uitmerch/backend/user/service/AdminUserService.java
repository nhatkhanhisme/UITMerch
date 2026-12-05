package com.uitmerch.backend.user.service;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.audit.AdminAuditAction;
import com.uitmerch.backend.common.audit.AdminAuditService;
import com.uitmerch.backend.common.exception.ConflictException;
import com.uitmerch.backend.common.exception.ForbiddenException;
import com.uitmerch.backend.common.exception.ResourceNotFoundException;
import com.uitmerch.backend.common.exception.ValidationException;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.organization.service.AdminOrgService;
import com.uitmerch.backend.user.dto.UserSummaryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserRepository userRepository;
    private final UserCacheService userCacheService;
    private final AdminAuditService audit;
    private final AdminOrgService adminOrgService;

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
    public UserSummaryResponse updateUserRole(UUID actorId, UUID userId, UserRole newRole) {
        List<User> activeAdmins = userRepository.lockActiveAdmins();
        User user = userRepository.findLockedById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId.toString()));
        if (actorId.equals(userId) && user.getRole() != newRole)
            throw new ForbiddenException("Administrators cannot change their own role.");
        if (user.getRole() == UserRole.ADMIN && user.isActive() && newRole != UserRole.ADMIN)
            requireAnotherActiveAdmin(activeAdmins, userId);
        UserRole previousRole = user.getRole();
        if (previousRole != newRole) {
            user.setAuthVersion(user.getAuthVersion() + 1);
            audit.record(actorId, AdminAuditAction.USER_ROLE_CHANGED, "USER", userId,
                    Map.of("role", previousRole.name()), Map.of("role", newRole.name()));
        }
        user.setRole(newRole);
        UserSummaryResponse response = UserSummaryResponse.from(userRepository.save(user));
        userCacheService.evict(userId);
        return response;
    }

    @Transactional
    public UserSummaryResponse setUserActive(UUID actorId, UUID userId, boolean active) {
        List<User> activeAdmins = userRepository.lockActiveAdmins();
        User user = userRepository.findLockedById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId.toString()));
        if (!active && actorId.equals(userId))
            throw new ForbiddenException("Administrators cannot deactivate their own account.");
        if (!active && user.getRole() == UserRole.ADMIN && user.isActive())
            requireAnotherActiveAdmin(activeAdmins, userId);
        if (user.isActive() != active) {
            user.setAuthVersion(user.getAuthVersion() + 1);
            audit.record(actorId, active ? AdminAuditAction.USER_ACTIVATED : AdminAuditAction.USER_DEACTIVATED, "USER", userId,
                    Map.of("active", user.isActive()), Map.of("active", active));
            // A banned owner's shops must not keep selling: suspend them now, in this transaction (reversible by an admin).
            if (!active) {
                String who = user.getFullName() != null && !user.getFullName().isBlank() ? user.getFullName() : user.getEmail();
                int suspended = adminOrgService.suspendOrganizationsOfDeactivatedOwner(actorId, userId, who);
                if (suspended > 0) log.info("Suspended {} organizations of deactivated owner {}", suspended, userId);
            }
        }
        user.setActive(active);
        log.info("User {} {} by admin {}", userId, active ? "activated" : "deactivated", actorId);
        UserSummaryResponse response = UserSummaryResponse.from(userRepository.save(user));
        userCacheService.evict(userId);
        return response;
    }

    /** The administrator set was locked and read after any competing change committed, so this count is exact. */
    private void requireAnotherActiveAdmin(List<User> lockedActiveAdmins, UUID leavingAdmin) {
        boolean another = lockedActiveAdmins.stream().anyMatch(admin -> !admin.getId().equals(leavingAdmin));
        if (!another)
            throw new ConflictException("Cannot remove the last active administrator.");
    }
}
