package com.uitmerch.backend.user.bootstrap;

import com.uitmerch.backend.auth.entity.User;
import com.uitmerch.backend.auth.repository.UserRepository;
import com.uitmerch.backend.common.audit.AdminAuditAction;
import com.uitmerch.backend.common.audit.AdminAuditService;
import com.uitmerch.backend.common.enums.UserRole;
import com.uitmerch.backend.common.security.UserCacheService;
import com.uitmerch.backend.common.util.EmailNormalizer;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the first administrator of a fresh installation. It only ever acts while the platform has NO active
 * administrator, so leaving the configuration in place after the first start cannot re-promote anyone.
 */
@Service
@RequiredArgsConstructor
public class AdminBootstrapService {
    public enum Outcome { PROMOTED, SKIPPED_ADMIN_EXISTS, TARGET_NOT_FOUND, TARGET_NOT_ELIGIBLE }

    private final UserRepository userRepository;
    private final UserCacheService userCacheService;
    private final AdminAuditService audit;

    @Transactional
    public Outcome promoteIfNoActiveAdmin(String configuredEmail) {
        // Same lock as the admin guards (UserRepository#lockActiveAdmins), so this cannot interleave with an admin change.
        if (!userRepository.lockActiveAdmins().isEmpty()) return Outcome.SKIPPED_ADMIN_EXISTS;
        User target = userRepository.findLockedByEmail(EmailNormalizer.normalize(configuredEmail)).orElse(null);
        if (target == null) return Outcome.TARGET_NOT_FOUND;
        if (!target.isVerified() || !target.isActive()) return Outcome.TARGET_NOT_ELIGIBLE;
        // Re-check now that the target is locked: a concurrent bootstrap of the same account may have just committed.
        if (!userRepository.lockActiveAdmins().isEmpty()) return Outcome.SKIPPED_ADMIN_EXISTS;

        UserRole previous = target.getRole();
        target.setRole(UserRole.ADMIN);
        target.setAuthVersion(target.getAuthVersion() + 1);
        userRepository.save(target);
        audit.record(null, AdminAuditAction.ADMIN_BOOTSTRAPPED, "USER", target.getId(),
                Map.of("role", previous.name()), Map.of("role", UserRole.ADMIN.name()));
        userCacheService.evict(target.getId());
        return Outcome.PROMOTED;
    }
}
